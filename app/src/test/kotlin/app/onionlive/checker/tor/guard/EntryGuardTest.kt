package app.onionlive.checker.tor.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryGuardTest {

    @Test
    fun `AUTO liefert keine Tor-Optionen`() {
        val guard = EntryGuard()

        assertTrue(guard.isAutomatic)
        assertNull(guard.entryNodes)
        assertFalse(guard.strictNodes)
    }

    @Test
    fun `Land wird normalisiert und als EntryNodes formatiert`() {
        val result = EntryGuard(mode = EntryGuardMode.COUNTRY, countryCode = "de").validate()

        val guard = (result as EntryGuard.Result.Valid).guard
        assertEquals("DE", guard.countryCode)
        assertEquals("{de}", guard.entryNodes)
        assertTrue(guard.strictNodes)
    }

    @Test
    fun `ungueltiger Landescode wird abgelehnt`() {
        val result = EntryGuard(mode = EntryGuardMode.COUNTRY, countryCode = "ZZ").validate()

        assertTrue(result is EntryGuard.Result.Invalid)
        assertEquals(EntryGuard.Error.COUNTRY_INVALID, (result as EntryGuard.Result.Invalid).error)
    }

    @Test
    fun `Fingerprint wird normalisiert`() {
        val fp = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val result = EntryGuard(mode = EntryGuardMode.FINGERPRINT, fingerprint = "$" + fp).validate()

        val guard = (result as EntryGuard.Result.Valid).guard
        assertEquals(fp.uppercase(), guard.fingerprint)
        assertEquals("$" + fp.uppercase(), guard.entryNodes)
    }

    @Test
    fun `ungueltiger Fingerprint wird abgelehnt`() {
        val result = EntryGuard(mode = EntryGuardMode.FINGERPRINT, fingerprint = "abcd").validate()

        assertEquals(EntryGuard.Error.FINGERPRINT_INVALID, (result as EntryGuard.Result.Invalid).error)
    }

    @Test
    fun `strict false setzt kein StrictNodes`() {
        val guard = EntryGuard(
            mode = EntryGuardMode.COUNTRY,
            countryCode = "DE",
            strict = false,
        ).validate() as EntryGuard.Result.Valid

        assertEquals("{de}", guard.guard.entryNodes)
        assertFalse(guard.guard.strictNodes)
    }

    @Test
    fun `toString redigiert Fingerprint`() {
        val text = EntryGuard(
            mode = EntryGuardMode.FINGERPRINT,
            fingerprint = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
        ).toString()

        assertFalse(text.contains("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
        assertTrue(text.contains("AAAAAA"))
    }
}
