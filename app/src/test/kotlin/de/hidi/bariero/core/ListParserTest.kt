package de.hidi.bariero.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListParserTest {

    private fun parse(line: String) = ArrayList<String>().also { ListParser.parse(line, it::add) }

    @Test fun hostsFiles() {
        assertEquals(listOf("a.com"), parse("0.0.0.0 a.com"))
        assertEquals(listOf("a.com"), parse("127.0.0.1\ta.com  # Werbung"))
        assertEquals(listOf("a.com", "b.com"), parse("0.0.0.0 a.com b.com"))
        assertEquals(listOf("a.com"), parse(":: a.com"))
        assertEquals(emptyList<String>(), parse("127.0.0.1 localhost"))
        assertEquals(emptyList<String>(), parse("0.0.0.0 0.0.0.0"))
        assertEquals(emptyList<String>(), parse("0.0.0.0"))
        assertEquals(emptyList<String>(), parse("255.255.255.255 broadcasthost"))
    }

    @Test fun plainDomains() {
        assertEquals(listOf("a.com"), parse("A.com\r"))
        assertEquals(listOf("*.a.com"), parse("*.a.com"))
        assertEquals(listOf("a_b.c-d.com"), parse("a_b.c-d.com."))
        assertEquals(listOf("xn--mller-kva.de"), parse("müller.de"))
    }

    @Test fun adblockRules() {
        assertEquals(listOf("*.a.com"), parse("||a.com^"))
        assertEquals(listOf("*.a.com"), parse("||a.com"))
        assertEquals(listOf("*.a.com"), parse("||*.a.com^"))
        assertEquals(listOf("*.a.com"), parse("||a.com^\$important"))
        assertEquals(listOf("@@good.com"), parse("@@||good.com^"))
        assertEquals(listOf("@@good.com"), parse("@@||good.com^|"))
    }

    @Test fun dnsmasq() {
        assertEquals(listOf("*.a.com"), parse("address=/a.com/0.0.0.0"))
        assertEquals(listOf("*.a.com"), parse("local=/a.com/"))
    }

    @Test fun rulesThatDoNotWorkInDnsAreIgnored() {
        listOf(
            "", "  ", "# x", "! x", "[Adblock Plus]", "/ads[0-9]+/", "||a.com/banner^", "||a.com^\$third-party",
            "||ads*.a.com^", "example.com##.ad", "@@a.com", "http://a.com/x", "com", "<html>", "1.2.3.4",
        ).forEach { assertEquals(it, emptyList<String>(), parse(it)) }
    }

    @Test fun domainRejectsNonsense() {
        listOf("", "a", "a..b", ".a.com", "a b.com", "1.2.3.4", "x".repeat(64) + ".com").forEach {
            assertNull(it, ListParser.domain(it))
        }
        assertEquals("a.com", ListParser.domain(" A.COM. "))
    }
}
