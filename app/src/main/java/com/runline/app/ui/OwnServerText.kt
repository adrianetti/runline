package com.runline.app.ui

import com.runline.app.R
import com.runline.app.ai.AiFailure

internal object OwnServerText {
    fun of(reason: AiFailure.Reason?): Int =
        when (reason) {
            AiFailure.Reason.ADDRESS -> R.string.own_server_error_address
            AiFailure.Reason.NETWORK -> R.string.own_server_error_silent
            AiFailure.Reason.CERTIFICATE -> R.string.own_server_error_certificate
            AiFailure.Reason.KEY -> R.string.own_server_error_key
            AiFailure.Reason.SERVER -> R.string.own_server_error_asleep
            AiFailure.Reason.RATE_LIMIT -> R.string.own_server_error_busy
            AiFailure.Reason.MODEL -> R.string.own_server_error_model
            AiFailure.Reason.THINKING -> R.string.own_server_error_thinking
            AiFailure.Reason.STORAGE -> R.string.ai_error_storage
            AiFailure.Reason.RESPONSE, AiFailure.Reason.DISABLED, null -> R.string.own_server_error_reply
        }
}
