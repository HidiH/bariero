package de.hidi.bariero.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {

    @Test fun backupRoundTrip() {
        val settings = Settings(enabled = true, pausedUntil = 5, lists = setOf("oisd.big"), appRules = mapOf("a" to true))
        val backup = Backup(created = 1, blocked = listOf("b.com"), allowed = listOf("*.a.com"), settings = settings)
        val read = Backup.decode(backup.encode())
        assertEquals(backup, read)
        val applied = read.settingsFor(Settings(enabled = false, pausedUntil = 9))
        assertFalse(applied.enabled)
        assertEquals(9, applied.pausedUntil)
        assertEquals(setOf("oisd.big"), applied.lists)
        assertTrue("gehoert zum Geraet", read.settingsFor(Settings(reliabilityAsked = true)).reliabilityAsked)
    }

    @Test fun restoringKeepsWhatIsThere() {
        val current = UserLists(allowed = listOf("x.com", "y.com"), blocked = listOf("z.com", "w.com"))
        val merged = Backup(blocked = listOf("X.com", "neu.com", "un sinn"), allowed = listOf("z.com")).mergeInto(current)
        assertEquals(listOf("z.com", "y.com"), merged.allowed)
        assertEquals(listOf("x.com", "neu.com", "w.com"), merged.blocked)
    }

    @Test fun restoredListsCannotNameOtherFiles() {
        val lists = listOf(CustomList("eigene-1a", "a", "https://a.com"), CustomList("../gesperrt", "b", "https://b.com"), CustomList("adguard", "c", "https://c.com"))
        val applied = Backup(settings = Settings(customLists = lists)).settingsFor(Settings()).customLists
        assertEquals("eigene-1a", applied[0].id)
        assertEquals(listOf("a", "b", "c"), applied.map { it.name })
        assertTrue(applied.all { Regex("eigene-[0-9a-z]+").matches(it.id) })
    }

    @Test fun readsPlainListsToo() {
        val backup = Backup.decode("# meine\nb.com\n0.0.0.0 c.com\n||d.com^\n@@||a.com^\n")
        assertEquals(listOf("b.com", "c.com", "d.com"), backup.blocked)
        assertEquals(listOf("a.com"), backup.allowed)
    }

    @Test fun refusesOtherFiles() {
        listOf("", "{}", "{\"a\":1}", "<html>", "{kaputt", "{\"format\":99,\"blocked\":[\"a.com\"]}").forEach { text ->
            val failed = try { Backup.decode(text); false } catch (_: IllegalArgumentException) { true }
            assertTrue(text, failed)
        }
    }
}
