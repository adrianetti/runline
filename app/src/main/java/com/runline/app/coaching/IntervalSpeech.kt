package com.runline.app.coaching

import android.content.Context
import com.runline.app.R
import com.runline.app.core.IntervalCue
import com.runline.app.core.IntervalPhrase
import com.runline.app.core.IntervalScript
import com.runline.app.core.IntervalWord
import com.runline.app.i18n.AppLanguage

object IntervalSpeech {
    private const val MINUTE = IntervalWord.SECONDS_PER_MINUTE
    private const val SLOTS = 4

    fun text(
        context: Context,
        cue: IntervalCue,
    ): String {
        val local = AppLanguage.localizedContext(context)
        return IntervalScript.lines(cue).joinToString(" ") { line ->
            val words = List(SLOTS) { slot -> line.words.getOrNull(slot)?.let { word(local, it) } ?: "" }
            local.getString(phrase(line.phrase), words[0], words[1], words[2], words.last())
        }
    }

    private fun phrase(phrase: IntervalPhrase) =
        when (phrase) {
            IntervalPhrase.SESSION -> R.string.v27_say_session
            IntervalPhrase.FAST -> R.string.v27_say_fast
            IntervalPhrase.FAST_LAST -> R.string.v27_say_fast_last
            IntervalPhrase.TARGET -> R.string.v27_say_target
            IntervalPhrase.TARGET_BAND -> R.string.v27_say_target_band
            IntervalPhrase.EASY -> R.string.v27_say_easy
            IntervalPhrase.REPEAT_PACE -> R.string.v27_say_repeat_pace
            IntervalPhrase.COOLDOWN -> R.string.v27_say_cooldown
            IntervalPhrase.DONE -> R.string.v27_say_done
            IntervalPhrase.AVERAGE -> R.string.v27_say_average
        }

    private fun word(
        local: Context,
        word: IntervalWord,
    ): String =
        when (word) {
            is IntervalWord.Count -> word.value.toString()
            is IntervalWord.Length -> length(local, word)
            is IntervalWord.Pace -> local.getString(R.string.v17_coach_pace, word.secondsPerKm / MINUTE, word.secondsPerKm % MINUTE)
            is IntervalWord.Clock -> clock(local, word.secondsPerKm)
        }

    private fun minutes(
        local: Context,
        count: Int,
    ) = local.resources.getQuantityString(R.plurals.v17_coach_minutes, count, count)

    private fun seconds(
        local: Context,
        count: Int,
    ) = if (count == 1) local.getString(R.string.v27_say_second) else local.getString(R.string.v27_say_seconds, count.toString())

    private fun length(
        local: Context,
        length: IntervalWord.Length,
    ): String {
        val whole = length.minutes.takeIf { it > 0 }?.let { minutes(local, it) }
        val rest = length.rest.takeIf { it > 0 }?.let { seconds(local, it) }
        return if (whole != null && rest != null) local.getString(R.string.v27_say_length, whole, rest) else whole ?: rest.orEmpty()
    }

    private fun clock(
        local: Context,
        secondsPerKm: Int,
    ): String {
        val whole = minutes(local, secondsPerKm / MINUTE)
        val rest = secondsPerKm % MINUTE
        return if (rest == 0) whole else local.getString(R.string.v27_say_length, whole, rest.toString())
    }
}
