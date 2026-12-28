package com.runline.app.ai

import java.net.URLDecoder

class OwnServerSetup private constructor(
    val address: String,
    val key: String,
) {
    val host: String get() = address.removePrefix("https://")

    companion object {
        private const val PREFIX = "runline://own-server#"
        private const val MAX_LENGTH = 2_000

        fun isCode(value: String?): Boolean = value?.trimStart()?.startsWith(PREFIX) == true

        fun read(value: String): OwnServerSetup? {
            val code = value.trim()
            if (!isCode(code) || code.length > MAX_LENGTH) return null
            val fields = code.removePrefix(PREFIX).split('&').associate { it.substringBefore('=') to decode(it.substringAfter('=', "")) }
            val address = fields["address"]?.let(OwnServerAddress::normalize)
            val key = fields["key"] ?: if ("key" in fields) null else ""
            return if (address != null && key != null && AiProviderCatalog.ownServer.acceptsKey(key)) OwnServerSetup(address, key) else null
        }

        private fun decode(value: String): String? = runCatching { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrNull()
    }
}
