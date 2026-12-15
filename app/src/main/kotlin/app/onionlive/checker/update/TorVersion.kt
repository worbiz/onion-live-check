package app.onionlive.checker.update

/**
 * Tor-Version mit vier Bestandteilen (`0.4.9.5`).
 *
 * Tor nummeriert Releases immer vierstellig. Die Klasse ist bewusst klein und
 * ohne Android-Abhaengigkeiten, damit die Versionslogik in JVM-Tests vollstaendig
 * abgedeckt werden kann.
 */
data class TorVersion(
    val major: Int,
    val minor: Int,
    val micro: Int,
    val patch: Int,
) : Comparable<TorVersion> {

    override fun compareTo(other: TorVersion): Int =
        compareValuesBy(this, other, { it.major }, { it.minor }, { it.micro }, { it.patch })

    override fun toString(): String = "$major.$minor.$micro.$patch"

    companion object {
        /**
         * Akzeptiert stabile Versionen (`0.4.9.5`) und kennzeichnet Vorabversionen
         * (`-alpha`, `-rc`) nicht als neuer: Sie werden gar nicht erst erkannt,
         * damit ein Alpha-Release kein vermeintliches Update ausloest.
         */
        private val STABLE = Regex("""^(\d+)\.(\d+)\.(\d+)\.(\d+)$""")

        /** Findet `<version>`-Eintraege in Maven-Metadaten. */
        private val MAVEN_VERSION = Regex("""<version>\s*([^<\s]+)\s*</version>""")

        /** Findet `tor-0.4.9.5.tar.gz` in der Verzeichnisliste von dist.torproject.org. */
        private val TARBALL = Regex("""tor-(\d+\.\d+\.\d+\.\d+)\.tar\.gz""")

        fun parse(raw: String): TorVersion? =
            STABLE.matchEntire(raw.trim())?.toVersion()

        /**
         * kmp-tor kodiert die Tor-Version in der Resource-Version:
         * `409.5.0` -> Tor `0.4.9.5`, `408.25.0` -> Tor `0.4.8.25`.
         */
        fun fromKmpTorResource(raw: String): TorVersion? {
            val parts = raw.trim().split('.')
            if (parts.size != 3) return null
            if (parts.any { part -> part.isEmpty() || part.any { !it.isDigit() } }) return null

            val series = parts[0].toIntOrNull() ?: return null
            val patch = parts[1].toIntOrNull() ?: return null
            val build = parts[2].toIntOrNull() ?: return null
            // Nur stabile Releases (z. B. 409.5.0). Suffixe wie -alpha wurden
            // oben schon abgewiesen; unbekannte Build-Nummern ebenfalls.
            if (build != 0) return null
            if (series < 100) return null

            return TorVersion(major = 0, minor = series / 100, micro = series % 100, patch = patch)
        }

        /** Hoechste Tor-Version in einer Maven-Metadatendatei. */
        fun latestInMavenMetadata(xml: String): TorVersion? =
            MAVEN_VERSION.findAll(xml)
                .mapNotNull { fromKmpTorResource(it.groupValues[1]) }
                .maxOrNull()

        /** Hoechste stabile Tor-Version in einer dist.torproject.org-Verzeichnisliste. */
        fun latestInTarballListing(html: String): TorVersion? =
            TARBALL.findAll(html)
                .mapNotNull { parse(it.groupValues[1]) }
                .maxOrNull()

        private fun MatchResult.toVersion() = TorVersion(
            major = groupValues[1].toInt(),
            minor = groupValues[2].toInt(),
            micro = groupValues[3].toInt(),
            patch = groupValues[4].toInt(),
        )
    }
}

/**
 * App-Version (`0.2.0`), unabhaengig von der Android-Versionierung.
 * Ein angehaengtes `-debug` wird ignoriert.
 */
data class AppVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
) : Comparable<AppVersion> {

    override fun compareTo(other: AppVersion): Int =
        compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val PATTERN = Regex("""^v?(\d+)\.(\d+)\.(\d+)(?:[-+].*)?$""")

        fun parse(raw: String): AppVersion? {
            val match = PATTERN.matchEntire(raw.trim()) ?: return null
            return AppVersion(
                major = match.groupValues[1].toInt(),
                minor = match.groupValues[2].toInt(),
                patch = match.groupValues[3].toInt(),
            )
        }
    }
}
