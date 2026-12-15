package app.onionlive.checker.tor.guard

import java.util.Locale

/** Art der Entry-Guard-Auswahl. */
enum class EntryGuardMode {
    /** Tor waehlt den Guard selbst (Standard, beste Anonymitaet). */
    AUTO,

    /** Bevorzugt Guards aus einem Land, z. B. `{de}`. */
    COUNTRY,

    /** Bevorzugt genau einen Guard per Fingerabdruck. */
    FINGERPRINT,
}

/**
 * Entry-Guard-Auswahl fuer das eingebettete Tor.
 *
 * Tor ignoriert diese Optionen, sobald Bridges aktiv sind - Bridges ersetzen
 * den Guard. Die Oberflaeche weist darauf hin.
 *
 * Eine feste Guard-Wahl ist ein Anonymitaets-Kompromiss: Sie verkleinert die
 * Menge moeglicher Guards und kann den Verbindungsaufbau verhindern, wenn der
 * gewaehlte Guard nicht erreichbar ist. [strict] erzwingt die Wahl zusaetzlich
 * (`StrictNodes 1`), statt nur zu bevorzugen.
 */
data class EntryGuard(
    val mode: EntryGuardMode = EntryGuardMode.AUTO,
    val countryCode: String = "",
    /** 40 Hex-Zeichen, optional mit fuehrendem `$`. */
    val fingerprint: String = "",
    val strict: Boolean = true,
) {

    /** Wert fuer `EntryNodes`; null bei [EntryGuardMode.AUTO]. */
    val entryNodes: String?
        get() = when (mode) {
            EntryGuardMode.AUTO -> null
            EntryGuardMode.COUNTRY -> normalizedCountry()?.lowercase(Locale.ROOT)?.let { "{$it}" }
            EntryGuardMode.FINGERPRINT -> normalizedFingerprint()?.let { "$$it" }
        }

    /** Soll `StrictNodes 1` gesetzt werden? */
    val strictNodes: Boolean
        get() = strict && entryNodes != null

    /** True, wenn Tor ohne Guard-Einschraenkung startet. */
    val isAutomatic: Boolean get() = mode == EntryGuardMode.AUTO

    /** Prueft die Eingabe und liefert eine normalisierte Kopie. */
    fun validate(): Result {
        val normalized = when (mode) {
            EntryGuardMode.AUTO -> copy(countryCode = "", fingerprint = "")
            EntryGuardMode.COUNTRY -> {
                val cc = normalizedCountry()
                    ?: return Result.Invalid(Error.COUNTRY_INVALID)
                copy(countryCode = cc, fingerprint = "")
            }

            EntryGuardMode.FINGERPRINT -> {
                val fp = normalizedFingerprint()
                    ?: return Result.Invalid(Error.FINGERPRINT_INVALID)
                copy(fingerprint = fp, countryCode = "")
            }
        }
        return Result.Valid(normalized)
    }

    sealed interface Result {
        data class Valid(val guard: EntryGuard) : Result
        data class Invalid(val error: Error) : Result
    }

    enum class Error {
        /** Kein gueltiger ISO-3166-Landescode. */
        COUNTRY_INVALID,

        /** Kein 40-stelliger Hex-Fingerabdruck. */
        FINGERPRINT_INVALID,
    }

    private fun normalizedCountry(): String? {
        val cc = countryCode.trim().uppercase(Locale.ROOT)
        if (cc.length != 2) return null
        if (cc !in Locale.getISOCountries()) return null
        return cc
    }

    private fun normalizedFingerprint(): String? {
        val fp = fingerprint.trim().removePrefix("$").uppercase(Locale.ROOT)
        if (!FINGERPRINT.matches(fp)) return null
        return fp
    }

    /** Fuer Logs: keine vollstaendigen Fingerabdruecke. */
    override fun toString(): String = buildString {
        append("EntryGuard(mode=").append(mode)
        append(", strict=").append(strict)
        if (mode == EntryGuardMode.COUNTRY) append(", country=").append(countryCode)
        if (mode == EntryGuardMode.FINGERPRINT) {
            append(", fingerprint=").append(fingerprint.take(6)).append("…")
        }
        append(')')
    }

    companion object {
        private val FINGERPRINT = Regex("^[0-9A-F]{40}$")

        /** Laender fuer die Auswahl in der Oberflaeche, alphabetisch. */
        fun countries(): List<String> = Locale.getISOCountries().sorted()

        fun countryName(code: String, locale: Locale = Locale.getDefault()): String =
            runCatching { Locale("", code).getDisplayCountry(locale) }
                .getOrDefault(code)
    }
}
