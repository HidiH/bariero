package de.hidi.bariero.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {

    private val lists = RuleSet(
        UserRules.EMPTY,
        blocklist = DomainSet.of(listOf("*.ads.com", "*.shop.de")),
        exceptions = DomainSet.of(listOf("ok.shop.de"), wildcard = true),
    )

    @Test fun ownBlocksCoverSubdomains() {
        val rules = UserRules(allowed = emptyList(), blocked = listOf("bad.com"))
        assertEquals(Verdict.USER_BLOCKED, rules.verdict("bad.com"))
        assertEquals(Verdict.USER_BLOCKED, rules.verdict("a.b.bad.com"))
        assertNull(rules.verdict("notbad.com"))
        assertNull(rules.verdict("com"))
    }

    @Test fun ownAllowsAreExactUnlessWildcard() {
        val rules = UserRules(allowed = listOf("x.com", "*.y.com"), blocked = emptyList())
        assertEquals(Verdict.USER_ALLOWED, rules.verdict("x.com"))
        assertNull(rules.verdict("a.x.com"))
        assertEquals(Verdict.USER_ALLOWED, rules.verdict("y.com"))
        assertEquals(Verdict.USER_ALLOWED, rules.verdict("a.b.y.com"))
    }

    @Test fun theMoreSpecificOwnRuleWins() {
        val rules = UserRules(allowed = listOf("*.x.com", "a.bad.com"), blocked = listOf("ads.x.com", "bad.com"))
        assertEquals(Verdict.USER_BLOCKED, rules.verdict("1.ads.x.com"))
        assertEquals(Verdict.USER_ALLOWED, rules.verdict("www.x.com"))
        assertEquals(Verdict.USER_ALLOWED, rules.verdict("a.bad.com"))
        assertEquals(Verdict.USER_BLOCKED, rules.verdict("b.bad.com"))
        assertEquals("ads.x.com", rules.matching("1.ads.x.com"))
        assertEquals("*.x.com", rules.matching("www.x.com"))
        assertNull(rules.matching("other.org"))
    }

    @Test fun listsAndTheirExceptions() {
        assertEquals(Verdict.BLOCKED, lists.verdict("t.ads.com"))
        assertEquals(Verdict.BLOCKED, lists.verdict("www.shop.de"))
        assertEquals(Verdict.PASSED, lists.verdict("ok.shop.de"))
        assertEquals(Verdict.PASSED, lists.verdict("heise.de"))
    }

    /** Was der Knopf in der Liste verspricht: danach gilt immer das Gegenteil, und zurueck. */
    @Test fun toggleAlwaysFlipsAndLeavesNoLeftovers() {
        val starts = listOf(
            UserLists.EMPTY,
            UserLists(allowed = listOf("t.ads.com"), blocked = emptyList()),
            UserLists(allowed = emptyList(), blocked = listOf("heise.de", "t.ads.com")),
            UserLists(allowed = listOf("*.ads.com"), blocked = listOf("de")),
        )
        for (start in starts) for (host in listOf("t.ads.com", "heise.de", "www.heise.de", "ok.shop.de")) {
            val before = lists.with(start.rules()).verdict(host).blocked
            val once = start.toggle(host, lists)
            assertEquals("$start $host", !before, lists.with(once.rules()).verdict(host).blocked)
            val twice = once.toggle(host, lists)
            assertEquals("$start $host", before, lists.with(twice.rules()).verdict(host).blocked)
            assertTrue("$twice", (twice.allowed intersect twice.blocked.toSet()).isEmpty())
        }
        val clean = UserLists.EMPTY.toggle("t.ads.com", lists)
        assertEquals(listOf("t.ads.com"), clean.allowed)
        assertEquals(UserLists.EMPTY, clean.toggle("t.ads.com", lists))
    }

    @Test fun anEntryIsNeverOnBothLists() {
        val lists = UserLists.EMPTY.allow("a.com").block("a.com")
        assertEquals(emptyList<String>(), lists.allowed)
        assertEquals(listOf("a.com"), lists.blocked)
        assertFalse("a.com" in lists.remove("a.com").blocked)
    }

    @Test fun findsRulesThatChangeNothing() {
        val own = UserLists(
            allowed = listOf("ok.org", "t.ads.com", "*.frei.net"),
            blocked = listOf("x.ads.com", "shop.de", "a.mine.com", "mine.com", "eigene.net", "b.mine.com"),
        )
        val redundant = own.redundant(lists, exceptions = listOf("ok.shop.de"))
        // shop.de bleibt: die Liste macht darunter eine Ausnahme. mine.com bleibt, seine Kinder nicht.
        assertEquals(listOf("x.ads.com", "a.mine.com", "b.mine.com"), redundant.blocked)
        assertEquals(listOf("ok.org"), redundant.allowed)
    }

    @Test fun exactListsDoNotCoverSubdomains() {
        val exact = RuleSet(UserRules.EMPTY, DomainSet.of(listOf("ads.com")), DomainSet.EMPTY)
        assertTrue(UserLists(emptyList(), listOf("ads.com")).redundant(exact, emptyList()).blocked.isEmpty())
    }

    @Test fun aBlockInsideAnAllowedDomainStays() {
        val own = UserLists(allowed = listOf("*.ads.com"), blocked = listOf("x.ads.com"))
        assertTrue(own.redundant(lists, emptyList()).blocked.isEmpty())
    }

    /** Die eigentliche Zusage: nach dem Aufraeumen wird alles genauso entschieden wie vorher. */
    @Test fun tidyingNeverChangesAVerdict() {
        val names = listOf("ads.com", "shop.de", "mine.com", "x.net")
        val hosts = names + names.flatMap { n -> listOf("a.$n", "b.$n", "ok.$n", "c.a.$n", "d.ok.$n") }
        val random = java.util.Random(7)
        val exceptionNames = listOf("ok.shop.de")
        repeat(3000) {
            val own = UserLists(
                allowed = hosts.filter { random.nextInt(8) == 0 }.map { if (random.nextInt(3) == 0) "*.$it" else it },
                blocked = hosts.filter { random.nextInt(5) == 0 },
            )
            val redundant = own.redundant(lists, exceptionNames)
            val tidy = UserLists(own.allowed - redundant.allowed.toSet(), own.blocked - redundant.blocked.toSet())
            for (host in hosts + hosts.map { "z.$it" }) {
                assertEquals("$own ohne $redundant: $host", lists.with(own.rules()).verdict(host).blocked, lists.with(tidy.rules()).verdict(host).blocked)
            }
        }
    }

    @Test fun tidyingManyRulesStaysQuick() {
        val names = List(40_000) { "host$it.beispiel${it % 500}.de" }
        val lists = RuleSet(UserRules.EMPTY, DomainSet.of(names.take(20_000), wildcard = true), DomainSet.EMPTY)
        val begin = System.nanoTime()
        val redundant = UserLists(names.map { "frei.$it" }, names).redundant(lists, names.take(5_000).map { "ok.$it" })
        assertTrue("dauerte zu lange", System.nanoTime() - begin < 5_000_000_000)
        assertEquals(names.subList(5_000, 20_000), redundant.blocked)
        assertTrue(redundant.allowed.isEmpty())
    }
}
