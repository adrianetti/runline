package com.runline.app.ai

import com.runline.app.core.ActivityDetails
import com.runline.app.core.RunPoint
import com.runline.app.core.RunSession
import com.runline.app.core.SmartRunGoal
import com.runline.app.core.SmartRunKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

class SmartRunMenuProviderCheck {
    private val today = LocalDate.of(2026, 12, 9)
    private val key get() = System.getenv("ANTHROPIC_API_KEY")

    private fun run(
        daysAgo: Long,
        kilometres: Double,
        secondsPerKm: Int,
    ): RunSession {
        val start =
            today
                .minusDays(daysAgo)
                .atTime(8, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        val duration = (kilometres * secondsPerKm * 1_000).toLong()
        val fixes = (kilometres * 100).toInt()
        val points =
            (0..fixes).map { fix ->
                RunPoint(40.0 + fix * 10.0 / 111_195.0802, -3.0, start + duration * fix / fixes, 3f, 100.0)
            }
        return RunSession("synthetic-$daysAgo", start, start + duration, duration, points)
    }

    @Test fun realProviderAnswersTheMenuSchemaInBothLanguages() {
        assumeTrue(System.getenv("RUNLINE_MENU_CHECK") == "1" && !key.isNullOrBlank())
        val runs = listOf(run(2, 6.0, 365), run(4, 5.0, 372), run(7, 8.0, 380), run(9, 5.0, 368), run(12, 6.0, 375), run(15, 7.0, 384))
        val input = SmartRunAiInput.build(today, runs, { ActivityDetails(effort = 4) }, goal = RunnerGoal("Half marathon in April"))
        val answers =
            listOf("English", "Spanish").map { language ->
                val choices = SmartRunAiInput.request(AnthropicProvider(), key!!, AiConfig(enabled = true), language, input)
                assertTrue(SmartRunGoal.validate(choices))
                assertEquals(SmartRunGoal.RUNNABLE_KINDS.toSet(), choices.options.mapNotNull { it.kind }.toSet() - SmartRunKind.REST)
                assertNotNull(choices.option(SmartRunKind.INTERVALS)!!.intervals)
                "$language\n${SmartRunMenu.json(choices).toString(2)}"
            }
        System.getenv("RUNLINE_MENU_CHECK_OUT")?.let { File(it).writeText(answers.joinToString("\n\n")) }
    }
}
