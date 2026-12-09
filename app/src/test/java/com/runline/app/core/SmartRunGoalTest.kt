package com.runline.app.core

import org.junit.Assert.*
import org.junit.Test

class SmartRunGoalTest {
    private val plan = IntervalPlan(warmupSeconds = 600, repeats = 6, workSeconds = 120, recoverySeconds = 90, cooldownSeconds = 600)

    private fun distance(target: Double = 5.0) =
        SmartRunSuggestion(
            SmartRunGoalType.DISTANCE,
            targetDistanceKm = target,
            minDistanceKm = target,
            maxDistanceKm = target,
            rationale = "Choose a useful progression using recent training and effort.",
        )

    @Test fun validGoalsAreNotClampedToAPreviousDistanceOrPercentage() {
        for (km in listOf(3.0, 5.0, 10.0, 21.1, 50.0)) {
            val suggestion = distance(km)
            assertTrue(SmartRunGoal.validate(suggestion))
            assertEquals(km, SmartRunGoal.toCoachConfig(suggestion, CoachConfig()).distanceKm, 0.0)
        }
    }

    @Test fun onlyExistingManualInputSupportLimitsAreEnforced() {
        for (km in listOf(CoachConfig.DISTANCE_KM_RANGE.start, CoachConfig.DISTANCE_KM_RANGE.endInclusive)) {
            assertTrue(SmartRunGoal.validate(distance(km)))
        }
        for (km in listOf(0.0, -1.0, 0.01, 500.1, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFalse(SmartRunGoal.validate(distance(km)))
        }
    }

    @Test fun distanceRangeMustBeCompleteFiniteOrderedAndContainItsTarget() {
        val valid = distance().copy(minDistanceKm = 4.0, maxDistanceKm = 6.0)
        assertTrue(SmartRunGoal.validate(valid))
        for (invalid in listOf(
            valid.copy(minDistanceKm = null),
            valid.copy(maxDistanceKm = Double.NaN),
            valid.copy(minDistanceKm = 6.0),
            valid.copy(maxDistanceKm = 4.0),
            valid.copy(targetDistanceKm = 7.0),
        )) {
            assertFalse(SmartRunGoal.validate(invalid))
        }
    }

    @Test fun timeGoalsHaveNoDistanceAndUseTheManualDurationRange() {
        val time = SmartRunSuggestion(SmartRunGoalType.TIME, durationMinutes = 45.0, rationale = "Build endurance at a comfortable effort.")
        assertTrue(SmartRunGoal.validate(time))
        assertFalse(SmartRunGoal.validate(time.copy(targetDistanceKm = 5.0)))
        for (minutes in listOf(0.0, -5.0, 1441.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFalse(SmartRunGoal.validate(time.copy(durationMinutes = minutes)))
        }
        assertFalse(SmartRunGoal.validate(distance().copy(durationMinutes = 30.0)))
    }

    @Test fun paceBandsAreOptionalPairedOrderedAndRepresentable() {
        val valid = distance().copy(paceMinSecondsPerKm = 330, paceMaxSecondsPerKm = 390)
        assertTrue(SmartRunGoal.validate(valid))
        for (invalid in listOf(
            valid.copy(paceMinSecondsPerKm = null),
            valid.copy(paceMaxSecondsPerKm = null),
            valid.copy(paceMinSecondsPerKm = 59),
            valid.copy(paceMaxSecondsPerKm = 3601),
            valid.copy(paceMaxSecondsPerKm = 300),
        )) {
            assertFalse(SmartRunGoal.validate(invalid))
        }
    }

    @Test fun distanceWithinTimeMustHaveOneCoherentRepresentablePace() {
        val mixed = distance().copy(goalType = SmartRunGoalType.DISTANCE_TIME, durationMinutes = 30.0)
        assertTrue(SmartRunGoal.validate(mixed))
        assertFalse(SmartRunGoal.validate(mixed.copy(durationMinutes = null)))
        assertFalse(SmartRunGoal.validate(mixed.copy(durationMinutes = 1.0)))
        assertFalse(SmartRunGoal.validate(mixed.copy(durationMinutes = 1440.0)))
        assertFalse(SmartRunGoal.validate(mixed.copy(paceMinSecondsPerKm = 330, paceMaxSecondsPerKm = 390)))
    }

    @Test fun restCannotSmuggleExecutableTargetsOrSteadyEffort() {
        val rest = SmartRunSuggestion(SmartRunGoalType.REST, rationale = "Recent reported effort favours rest.")
        assertTrue(SmartRunGoal.validate(rest))
        assertFalse(SmartRunGoal.validate(rest.copy(targetDistanceKm = 5.0)))
        assertFalse(SmartRunGoal.validate(rest.copy(durationMinutes = 30.0)))
        assertFalse(SmartRunGoal.validate(rest.copy(paceMinSecondsPerKm = 330, paceMaxSecondsPerKm = 390)))
        assertFalse(SmartRunGoal.validate(rest.copy(effort = SmartRunEffort.STEADY)))
        assertFalse(SmartRunGoal.validate(rest.copy(rationale = "")))
        assertFalse(SmartRunGoal.validate(rest.copy(rationale = "x".repeat(241))))
    }

    @Test fun mappingPreservesChosenGoalAndTogglesWithoutEnablingItImplicitly() {
        val base = CoachConfig(enabled = false, kilometreAnnouncements = false, encouragement = false)
        val config =
            SmartRunGoal.toCoachConfig(
                distance().copy(
                    effort = SmartRunEffort.STEADY,
                    paceMinSecondsPerKm = 330,
                    paceMaxSecondsPerKm = 390,
                ),
                base,
            )
        assertEquals(CoachGoal.DISTANCE, config.goal)
        assertEquals(5.0, config.distanceKm, 0.0)
        assertEquals(SmartRunEffort.STEADY, config.effortIntent)
        assertFalse(config.enabled)
        assertFalse(config.kilometreAnnouncements)
        assertFalse(config.encouragement)
        assertEquals(330, config.paceMinSecondsPerKm)
        val rest = SmartRunGoal.toCoachConfig(SmartRunSuggestion(SmartRunGoalType.REST, rationale = "Rest today."), config)
        assertEquals(CoachGoal.NONE, rest.goal)
        assertNull(rest.paceMinSecondsPerKm)
        assertNull(rest.effortIntent)
    }

    @Test fun everyAcceptedGoalCanBeAppliedWithoutClampingItsNumbers() {
        val examples =
            listOf(
                distance(5.0),
                distance(21.1).copy(effort = SmartRunEffort.STEADY),
                SmartRunSuggestion(SmartRunGoalType.TIME, durationMinutes = 60.0, rationale = "Comfortable endurance."),
                distance().copy(goalType = SmartRunGoalType.DISTANCE_TIME, durationMinutes = 30.0),
                SmartRunSuggestion(SmartRunGoalType.REST, rationale = "Recovery day."),
            )
        for (example in examples) {
            assertTrue(SmartRunGoal.validate(example))
            assertTrue(SmartRunGoal.toCoachConfig(example, CoachConfig()).isValid())
        }
    }

    private fun series() =
        SmartRunSuggestion(
            SmartRunGoalType.TIME,
            SmartRunEffort.STEADY,
            paceMinSecondsPerKm = 285,
            paceMaxSecondsPerKm = 300,
            durationMinutes = plan.totalMinutes,
            rationale = "Recent runs were all comfortable and similar.",
            kind = SmartRunKind.INTERVALS,
            intervals = plan,
        )

    private fun tempo() =
        SmartRunSuggestion(
            SmartRunGoalType.TIME,
            SmartRunEffort.STEADY,
            durationMinutes = 30.0,
            rationale = "Steady.",
            kind = SmartRunKind.TEMPO,
        )

    private fun resting() = SmartRunSuggestion(SmartRunGoalType.REST, rationale = "Rest today.", kind = SmartRunKind.REST)

    private fun menu(topPick: SmartRunKind = SmartRunKind.EASY) =
        SmartRunChoices(
            listOf(
                distance().copy(kind = SmartRunKind.EASY),
                distance(12.0).copy(kind = SmartRunKind.LONG),
                tempo(),
                series(),
            ) + listOfNotNull(resting().takeIf { topPick == SmartRunKind.REST }),
            topPick,
        )

    @Test fun seriesSuggestionNeedsItsKindAValidStructureAndTheDerivedDuration() {
        assertTrue(SmartRunGoal.validate(series()))
        assertTrue(SmartRunGoal.validate(series().copy(paceMinSecondsPerKm = null, paceMaxSecondsPerKm = null)))
        for (invalid in listOf(
            series().copy(kind = SmartRunKind.TEMPO),
            series().copy(kind = null),
            series().copy(intervals = null),
            series().copy(goalType = SmartRunGoalType.DISTANCE_TIME),
            series().copy(durationMinutes = 40.0),
            series().copy(intervals = plan.copy(repeats = 1)),
            series().copy(intervals = plan.copy(paceMinSecondsPerKm = 285, paceMaxSecondsPerKm = 300)),
            series().copy(paceMinSecondsPerKm = 300, paceMaxSecondsPerKm = 285),
            distance().copy(kind = SmartRunKind.REST),
            SmartRunSuggestion(SmartRunGoalType.REST, rationale = "Rest today.", kind = SmartRunKind.EASY),
        )) {
            assertFalse(invalid.toString(), SmartRunGoal.validate(invalid))
        }
    }

    @Test fun seriesBecomesAGoalFreeSessionThatCarriesItsStructureAndFastPaceBand() {
        val distance = CoachConfig(enabled = false, goal = CoachGoal.DISTANCE, distanceKm = 9.0)
        val base = distance.copy(paceMinSecondsPerKm = 330, paceMaxSecondsPerKm = 360, effortIntent = SmartRunEffort.EASY)
        val config = SmartRunGoal.toCoachConfig(series(), base)
        assertEquals(CoachGoal.NONE, config.goal)
        assertFalse(config.enabled)
        assertNull(config.paceMinSecondsPerKm)
        assertNull(config.paceMaxSecondsPerKm)
        assertNull(config.effortIntent)
        assertEquals(plan.copy(paceMinSecondsPerKm = 285, paceMaxSecondsPerKm = 300), config.intervals)
        assertTrue(config.isValid())
        assertNull(SmartRunGoal.toCoachConfig(distance().copy(kind = SmartRunKind.EASY), config).intervals)
    }

    @Test fun menuHoldsExactlyOneOptionOfEachRunnableKind() {
        assertTrue(SmartRunGoal.validate(menu()))
        for (pick in SmartRunGoal.RUNNABLE_KINDS) assertTrue(SmartRunGoal.validate(menu(pick)))
        val options = menu().options
        for (invalid in listOf(
            menu().copy(options = options.dropLast(1)),
            menu().copy(options = options + options.first()),
            menu().copy(options = options.dropLast(1) + options.first()),
            menu().copy(options = options.map { if (it.kind == SmartRunKind.LONG) it.copy(kind = null) else it }),
            menu().copy(options = options.map { if (it.kind == SmartRunKind.EASY) it.copy(rationale = "") else it }),
        )) {
            assertFalse(SmartRunGoal.validate(invalid))
        }
    }

    @Test fun restIsOfferedOnlyAsTheTopPick() {
        val resting = menu(SmartRunKind.REST)
        assertTrue(SmartRunGoal.validate(resting))
        assertEquals(5, resting.options.size)
        assertFalse(SmartRunGoal.validate(resting.copy(topPick = SmartRunKind.EASY)))
        assertFalse(SmartRunGoal.validate(menu().copy(topPick = SmartRunKind.REST)))
    }

    @Test fun topPickLeadsTheMenuAndTheRestKeepTheirFixedOrder() {
        assertEquals(
            listOf(SmartRunKind.INTERVALS, SmartRunKind.EASY, SmartRunKind.LONG, SmartRunKind.TEMPO),
            menu(SmartRunKind.INTERVALS).copy(options = menu().options.reversed()).ordered.map { it.kind },
        )
        assertEquals(SmartRunKind.REST, menu(SmartRunKind.REST).ordered.first().kind)
        assertEquals(series(), menu().option(SmartRunKind.INTERVALS))
        assertNull(menu().option(SmartRunKind.REST))
    }
}
