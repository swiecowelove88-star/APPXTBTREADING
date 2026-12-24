package pl.xtbanalyzer.app.security

/**
 * Usuwa potencjalne klucze API i tokeny z komunikatów błędów przed ich wyświetleniem użytkownikowi.
 */
object SecretSanitizer {
    private val secretPatterns = listOf(
        Regex("""Bearer\s+[A-Za-z0-9\-._~+/]+=*""", RegexOption.IGNORE_CASE),
        Regex("""(api[-_]?key|token|apikey|x-api-key)\s*[:=]\s*[^\s&,"']+""", RegexOption.IGNORE_CASE),
        Regex("""(nvapi|sk|gsk|re)_[A-Za-z0-9\-_]{10,}"""),
        Regex("""(nvapi|sk)-[A-Za-z0-9\-_]{10,}"""),
        Regex("""AIza[0-9A-Za-z\-_]{20,}""")
    )

    fun sanitize(message: String?): String {
        if (message.isNullOrBlank()) return "Nieznany błąd komunikacji."
        var result: String = message
        secretPatterns.forEach { regex ->
            result = result.replace(regex, "[UKRYTO]")
        }
        return result.take(260)
    }

    fun maskKey(key: String?): String {
        if (key.isNullOrBlank()) return ""
        val trimmed = key.trim()
        return if (trimmed.length <= 6) {
            "••••••••"
        } else {
            "••••••••••••${trimmed.takeLast(4)}"
        }
    }
}
