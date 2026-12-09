package com.runline.app.ai

import com.runline.app.core.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DailySuggestionTest {
    private val today = LocalDate.of(2026, 11, 5)
    private val now = 1_800_000_000_000L
    private val easy =
        MenuFixture
            .distance(7.0, 5.0, 9.0)
            .put("pace_min_seconds_per_km", 360)
            .put("pace_max_seconds_per_km", 400)
    private val answer = MenuFixture.choices(replaced = mapOf("EASY" to easy))
    private var disk: DailySuggestion? = null
    private var calls = 0

    private data class Hooks(
        val current: () -> Boolean = { true },
        val before: () -> Unit = {},
        val request: (() -> SmartRunChoices)? = null,
    )

    private fun execute(
        attempt: DailySuggestionWork.Attempt,
        hooks: Hooks,
    ): SmartRunAiState =
        DailySuggestionWork.execute(
            attempt,
            disk,
            DailySuggestionWork.Ports(
                { disk = DailySuggestion.parse(it.json().toString()) },
                hooks.before,
                {
                    calls++
                    hooks.request?.invoke() ?: answer
                },
                hooks.current,
            ),
        )

    private fun attempt(
        day: LocalDate = today,
        time: Long = now,
        zone: String = "Europe/Madrid",
        key: String = "history-v1",
        hooks: Hooks = Hooks(),
    ) = execute(DailySuggestionWork.Attempt(day, time, zone, key, false), hooks)

    private fun retry(
        time: Long,
        key: String = "history-v1",
        hooks: Hooks = Hooks(),
    ) = execute(DailySuggestionWork.Attempt(today, time, "Europe/Madrid", key, true), hooks)

    @Test fun reopeningAndSerializedDuplicateCallsReuseDurableResultAndIdentity() {
        val first = attempt()
        repeat(20) { assertEquals(first, attempt()) }
        assertEquals(1, calls)
        assertNotNull(first.id)
        assertEquals(answer, disk!!.choices)
        assertEquals(400, first.choices!!.option(SmartRunKind.EASY)!!.paceMaxSecondsPerKm)
        assertEquals(SmartRunKind.EASY, first.choices!!.topPick)
        assertEquals(now, first.preparedAtMs)
        assertEquals(now, attempt(time = now + 3_600_000).preparedAtMs)
        assertEquals(1, calls)
    }

    @Test fun killedOrFailedProviderLeavesReservationAndNeedsExplicitRetry() {
        try {
            attempt(hooks = Hooks(request = { throw AiFailure(AiFailure.Reason.NETWORK) }))
            fail()
        } catch (_: AiFailure) {
        }
        assertNull(disk!!.choices)
        assertEquals(today.toString(), disk!!.day)
        assertEquals(AiFailure.Reason.RESPONSE, attempt().failure)
        assertEquals(1, calls)
        assertNotNull(retry(time = now + 60_001).choices)
        assertEquals(2, calls)
    }

    @Test fun offlineBeforeProviderDoesNotCreatePaidReservation() {
        try {
            attempt(hooks = Hooks(before = { throw AiFailure(AiFailure.Reason.NETWORK) }))
            fail()
        } catch (_: AiFailure) {
        }
        assertNull(disk)
        assertEquals(0, calls)
        assertNotNull(attempt().choices)
    }

    @Test fun materialHistoryAndConsentChangesInvalidateWithoutAutomaticSecondRequest() {
        attempt()
        val stale = attempt(key = "edited-history-or-consent-v2")
        assertTrue(stale.changed)
        assertNull(stale.choices)
        assertEquals(1, calls)
        assertNotNull(retry(time = now + 61_000, key = "edited-history-or-consent-v2").choices)
        assertEquals(2, calls)
    }

    @Test fun staleProviderCompletionCannotBeSavedOrApplied() {
        var active = true
        try {
            attempt(
                hooks =
                    Hooks(current = { active }, request = {
                        active = false
                        answer
                    }),
            )
            fail()
        } catch (e: AiFailure) {
            assertEquals(AiFailure.Reason.DISABLED, e.reason)
        }
        assertNull(disk!!.choices)
        assertNull(attempt().choices)
        assertEquals(1, calls)
    }

    @Test fun cannotCallProviderWithoutDurableReservation() {
        try {
            DailySuggestionWork.execute(
                DailySuggestionWork.Attempt(today, now, "UTC", "key", false),
                null,
                DailySuggestionWork.Ports(
                    { throw java.io.IOException("disk full") },
                    {},
                    {
                        calls++
                        answer
                    },
                    { true },
                ),
            )
            fail()
        } catch (_: java.io.IOException) {
        }
        assertEquals(0, calls)
    }

    @Test fun failedResultWriteStillKeepsReservationAndDoesNotSilentlyRetry() {
        var writes = 0
        try {
            DailySuggestionWork.execute(
                DailySuggestionWork.Attempt(today, now, "Europe/Madrid", "history-v1", false),
                null,
                DailySuggestionWork.Ports(
                    { if (++writes == 2) throw java.io.IOException("disk full") else disk = it },
                    {},
                    {
                        calls++
                        answer
                    },
                    { true },
                ),
            )
            fail()
        } catch (_: java.io.IOException) {
        }
        assertNull(disk!!.choices)
        assertNull(attempt().choices)
        assertEquals(1, calls)
    }

    @Test fun nextLocalDayMayGenerateButBackwardClocksCannotReuseOrMultiplyCalls() {
        attempt()
        assertNull(attempt(time = now - 1).choices)
        assertNull(attempt(day = today.minusDays(1)).choices)
        assertNotNull(attempt(day = today.plusDays(1), time = now + 86_400_000).choices)
        assertEquals(2, calls)
        assertNull(attempt(time = now + 87_000_000).choices)
        assertEquals(2, calls)
    }

    @Test fun timezoneChangeCannotCreateAnImmediateNewPaidDay() {
        attempt()
        assertNull(attempt(day = today.plusDays(1), time = now + 60_000, zone = "Pacific/Auckland").choices)
        assertEquals(1, calls)
        assertNotNull(attempt(day = today.plusDays(1), time = now + 21 * 3_600_000L, zone = "Pacific/Auckland").choices)
        assertEquals(2, calls)
    }

    @Test fun explicitRetriesHaveCooldownAndAreStillCancelable() {
        attempt()
        try {
            retry(time = now + 59_999)
            fail()
        } catch (e: AiFailure) {
            assertEquals(AiFailure.Reason.RATE_LIMIT, e.reason)
        }
        try {
            retry(time = now + 61_000, hooks = Hooks(current = { false }))
            fail()
        } catch (e: AiFailure) {
            assertEquals(AiFailure.Reason.DISABLED, e.reason)
        }
        assertEquals(1, calls)
    }

    @Test fun restAndPaceFreeTimeGoalsPersistWithoutInventedTargets() {
        val rest = MenuFixture.choices("REST")
        assertEquals(rest, attempt(hooks = Hooks(request = { rest })).choices)
        assertEquals(SmartRunGoalType.REST, disk!!.choices!!.option(SmartRunKind.REST)!!.goalType)
        val outing = MenuFixture.blank().put("goal_type", "TIME").put("duration_minutes", 40)
        val timed = MenuFixture.choices(replaced = mapOf("EASY" to outing))
        assertEquals(timed, attempt(day = today.plusDays(1), time = now + 86_400_000, hooks = Hooks(request = { timed })).choices)
        val saved = disk!!.choices!!.option(SmartRunKind.EASY)!!
        assertEquals(40.0, saved.durationMinutes!!, 0.0)
        assertNull(saved.paceMinSecondsPerKm)
        assertNull(saved.targetDistanceKm)
    }

    @Test fun invalidOrFutureSchemaCacheFailsClosed() {
        attempt()
        for (broken in listOf(disk!!.json().put("version", 3).toString(), disk!!.json().put("day", "invalid").toString(), "x".repeat(16001))) {
            try {
                DailySuggestion.parse(broken)
                fail()
            } catch (_: Exception) {
            }
        }
    }

    @Test fun seriesSessionSurvivesTheSavedMenuWithItsStructureAndFastPaceBand() {
        attempt()
        val series = disk!!.choices!!.option(SmartRunKind.INTERVALS)!!
        assertEquals(IntervalPlan(600, 6, 120, 90, 600), series.intervals)
        assertEquals(39.5, series.durationMinutes!!, 0.0)
        assertEquals(285, series.paceMinSecondsPerKm)
        assertEquals(300, series.paceMaxSecondsPerKm)
        assertEquals(disk, DailySuggestion.parse(disk!!.json().toString()))
    }

    @Test fun singleSuggestionRecordFromAnOlderVersionKeepsItsReservationButShowsNoMenu() {
        attempt()
        val legacy =
            disk!!
                .json()
                .put("version", 1)
                .put("result", MenuFixture.distance(7.0, 5.0, 9.0))
        val parsed = DailySuggestion.parse(legacy.toString())
        assertNull(parsed.choices)
        assertEquals(disk!!.token, parsed.token)
        disk = parsed
        val reopened = attempt()
        assertNull(reopened.choices)
        assertEquals(AiFailure.Reason.RESPONSE, reopened.failure)
        assertEquals(1, calls)
        assertNotNull(retry(time = now + 61_000).choices)
        assertEquals(2, calls)
    }
}
