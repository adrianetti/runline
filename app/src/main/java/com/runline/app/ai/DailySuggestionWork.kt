package com.runline.app.ai

import com.runline.app.core.SmartRunChoices
import java.time.LocalDate
import java.util.UUID

data class SmartRunAiState(
    val running: Boolean,
    val choices: SmartRunChoices? = null,
    val failure: AiFailure.Reason? = null,
    val id: String? = null,
    val changed: Boolean = false,
    val preparedAtMs: Long? = null,
)

object DailySuggestionWork {
    private const val RETRY_COOLDOWN_MS = 60_000
    private const val REMEMBERED_DAYS = 14

    data class Attempt(
        val today: LocalDate,
        val now: Long,
        val zone: String,
        val inputKey: String,
        val explicit: Boolean,
    )

    data class Ports(
        val persist: (DailySuggestion) -> Unit,
        val beforeRequest: () -> Unit,
        val request: () -> SmartRunChoices,
        val isCurrent: () -> Boolean,
    )

    fun execute(
        attempt: Attempt,
        previous: DailySuggestion?,
        ports: Ports,
    ): SmartRunAiState {
        requireCurrent(ports)
        return settled(attempt, previous) ?: requested(attempt, previous, ports)
    }

    private fun requireCurrent(ports: Ports) {
        if (!ports.isCurrent()) throw AiFailure(AiFailure.Reason.DISABLED)
    }

    private fun settled(
        attempt: Attempt,
        previous: DailySuggestion?,
    ): SmartRunAiState? {
        if (attempt.explicit || previous == null) return null
        val sameDay = previous.day == attempt.today.toString() && attempt.now >= previous.attemptedAt
        val answered = previous.choices != null
        return when {
            sameDay && previous.inputKey == attempt.inputKey && answered -> {
                SmartRunAiState(false, previous.choices, id = previous.token, preparedAtMs = previous.attemptedAt)
            }

            !previous.canAutomaticallyRequest(attempt.today, attempt.now, attempt.zone) -> {
                SmartRunAiState(false, changed = answered, failure = AiFailure.Reason.RESPONSE.takeUnless { answered })
            }

            else -> {
                null
            }
        }
    }

    private fun requested(
        attempt: Attempt,
        previous: DailySuggestion?,
        ports: Ports,
    ): SmartRunAiState {
        if (attempt.explicit && previous != null && attempt.now - previous.attemptedAt < RETRY_COOLDOWN_MS) {
            throw AiFailure(AiFailure.Reason.RATE_LIMIT)
        }
        ports.beforeRequest()
        requireCurrent(ports)
        val day = attempt.today.toString()
        val reservation =
            DailySuggestion(
                day,
                attempt.zone,
                attempt.now,
                attempt.inputKey,
                UUID.randomUUID().toString(),
                attemptedDays = (previous?.attemptedDays.orEmpty() + day).distinct().takeLast(REMEMBERED_DAYS),
            )
        ports.persist(reservation)
        requireCurrent(ports)
        val result = ports.request()
        requireCurrent(ports)
        ports.persist(reservation.copy(choices = result))
        return SmartRunAiState(false, result, id = reservation.token, preparedAtMs = reservation.attemptedAt)
    }
}
