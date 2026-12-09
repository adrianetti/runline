package com.runline.app.core

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SessionIntentTest {
    @Test fun durableGoalIsIndependentOfSpeechPreferencesAndKeepsPaceBand() {
        val target = CoachConfig(goal = CoachGoal.DISTANCE, distanceKm = 7.0, paceMinSecondsPerKm = 330, paceMaxSecondsPerKm = 360, effortIntent = SmartRunEffort.EASY)
        val saved = SessionIntent.parse(SessionIntent(target, "smart", "daily-123").json().toString())
        for (voice in listOf(false, true)) {
            val actual = saved.applyTo(CoachConfig(enabled = voice, goal = CoachGoal.TIME, targetMinutes = 80.0))
            assertEquals(voice, actual.enabled)
            assertEquals(CoachGoal.DISTANCE, actual.goal)
            assertEquals(7.0, actual.distanceKm, 0.0)
            assertEquals(330, actual.paceMinSecondsPerKm)
            assertEquals(360, actual.paceMaxSecondsPerKm)
            assertEquals(SmartRunEffort.EASY, actual.effortIntent)
        }
        assertEquals("smart", saved.source)
        assertEquals("daily-123", saved.suggestionId)
    }

    @Test fun freeRunClearsPreviouslySavedGlobalGoal() {
        val result =
            SessionIntent.parse(SessionIntent.free().json().toString()).applyTo(CoachConfig(enabled = true, goal = CoachGoal.DISTANCE, distanceKm = 10.0, paceMinSecondsPerKm = 330, paceMaxSecondsPerKm = 360))
        assertEquals(CoachGoal.NONE, result.goal)
        assertTrue(result.enabled)
        assertNull(result.paceMinSecondsPerKm)
        assertNull(result.paceMaxSecondsPerKm)
    }

    @Test fun timeAndCombinedManualGoalsRoundTrip() {
        for (goal in listOf(CoachGoal.TIME, CoachGoal.DISTANCE_TIME, CoachGoal.PACE)) {
            val intent = SessionIntent(CoachConfig(goal = goal, distanceKm = 5.0, targetMinutes = 35.0, paceSecondsPerKm = 330), "manual")
            assertEquals(intent, SessionIntent.parse(intent.json().toString()))
        }
    }

    @Test fun invalidIntentCannotBecomeARecordingTarget() {
        for (json in listOf(
            SessionIntent.free().json().put("version", 2),
            SessionIntent.free().json().put("source", "unknown"),
            SessionIntent
                .free()
                .json()
                .put("goal", "DISTANCE")
                .put("distance_km", -5),
            SessionIntent.free().json().put("suggestion_id", "x".repeat(101)),
        )) {
            try {
                SessionIntent.parse(json.toString())
                fail()
            } catch (_: Exception) {
            }
        }
    }

    @Test fun seriesSessionRoundTripsWithItsKindStructureAndFastPaceBand() {
        val plan = IntervalPlan(600, 6, 120, 90, 600, paceMinSecondsPerKm = 285, paceMaxSecondsPerKm = 300)
        val intent = SessionIntent(CoachConfig(intervals = plan), "smart", "daily-123", kind = SmartRunKind.INTERVALS)
        val saved = SessionIntent.parse(intent.json().toString())
        assertEquals(intent, saved)
        assertEquals(SmartRunKind.INTERVALS, saved.kind)
        for (voice in listOf(false, true)) {
            val paced = CoachConfig(enabled = voice, paceMinSecondsPerKm = 330, paceMaxSecondsPerKm = 360)
            val preferences = paced.copy(goal = CoachGoal.DISTANCE, distanceKm = 10.0)
            val applied = saved.applyTo(preferences)
            assertEquals(voice, applied.enabled)
            assertEquals(CoachGoal.NONE, applied.goal)
            assertEquals(plan, applied.intervals)
            assertNull(applied.paceMinSecondsPerKm)
            assertTrue(applied.isValid())
        }
    }

    @Test fun ordinarySessionsCarryTheirKindAndNoSeriesStructure() {
        val tempo = SessionIntent(CoachConfig(goal = CoachGoal.TIME, targetMinutes = 30.0), "smart", "daily-123", kind = SmartRunKind.TEMPO)
        val saved = SessionIntent.parse(tempo.json().toString())
        assertEquals(SmartRunKind.TEMPO, saved.kind)
        assertNull(saved.goal.intervals)
        assertNull(saved.applyTo(CoachConfig(intervals = IntervalPlan(0, 2, 60, 60, 0))).intervals)
        assertNull(SessionIntent.parse(SessionIntent.free().json().toString()).kind)
    }

    @Test fun intentSavedBeforeSeriesExistedStillLoads() {
        val old = SessionIntent(CoachConfig(goal = CoachGoal.DISTANCE, distanceKm = 7.0), "smart", "daily-123").json()
        old.remove("kind")
        old.remove("intervals")
        val saved = SessionIntent.parse(old.toString())
        assertNull(saved.kind)
        assertNull(saved.goal.intervals)
        assertEquals(7.0, saved.goal.distanceKm, 0.0)
    }

    @Test fun seriesCannotCombineWithAnotherGoalOrAnUnrepresentableStructure() {
        val plan = IntervalPlan(600, 6, 120, 90, 600)
        assertTrue(CoachConfig(intervals = plan).isValid())
        assertFalse(CoachConfig(goal = CoachGoal.DISTANCE, distanceKm = 5.0, intervals = plan).isValid())
        assertFalse(CoachConfig(intervals = plan.copy(repeats = 1)).isValid())
        val valid = SessionIntent(CoachConfig(intervals = plan), "smart", "daily-123", kind = SmartRunKind.INTERVALS).json()
        for (json in listOf(
            JSONObject(valid.toString()).put("goal", "TIME"),
            JSONObject(valid.toString()).put("intervals", plan.json().put("repeats", 400)),
            JSONObject(valid.toString()).put("intervals", "six by two"),
            JSONObject(valid.toString()).put("kind", "SPRINT"),
        )) {
            try {
                SessionIntent.parse(json.toString())
                fail(json.toString())
            } catch (_: Exception) {
            }
        }
    }
}
