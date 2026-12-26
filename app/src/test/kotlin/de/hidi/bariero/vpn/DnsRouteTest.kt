package de.hidi.bariero.vpn

import de.hidi.bariero.core.Dns
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsRouteTest {

    private class Fake(override val addresses: List<InetAddress> = emptyList()) : Upstream {
        override fun resolve(query: ByteArray, question: Dns.Question) = query
    }

    private val hotel = NetworkInfo(connected = true, id = 1, dns = listOf(InetAddress.getByName("10.0.0.1")))
    private val mobile = NetworkInfo(connected = true, id = 2, dns = listOf(InetAddress.getByName("10.9.9.9")))

    @Volatile
    private var network = hotel
    private var onRead: () -> Unit = {}
    private val now = AtomicLong(1_000_000)
    private val router = Fake()
    private val chosen = Fake()
    private val borrowed = Fake()
    private lateinit var servers: () -> List<InetAddress>
    private lateinit var agreed: () -> Long
    private val route = DnsRoute({ network.also { onRead() } }, router, chosen, now::get) { servers, network ->
        this.servers = servers
        agreed = network
        borrowed
    }

    private val status get() = route.status.value
    private val offer = DnsStatus(trouble = true, offer = hotel.id)
    private val detour = DnsStatus(detour = true)

    private fun move(to: NetworkInfo) {
        network = to
        route.refresh()
    }

    private fun fail(times: Int = DnsRoute.TROUBLE_AFTER) = repeat(times) { route.failed(route.attempt()) }

    /** So lange, dass es kein Aussetzer mehr ist */
    private fun failLong() {
        fail()
        now.addAndGet(DnsRoute.OFFER_AFTER)
        fail(1)
    }

    private fun takeDetour() {
        failLong()
        assertTrue(route.takeDetour(status.offer))
        assertEquals(detour, status)
    }

    private fun knock(after: Long = DnsRoute.KNOCK_DARK) = route.also { now.addAndGet(after) }.knock(screenOn = true)

    @Test fun asksTheChosenServerFromTheStart() {
        assertSame(chosen, route.attempt().upstream)
        assertEquals(DnsStatus(), status)
    }

    @Test fun reportsTroubleOnceAfterSeveralFailuresInARow() {
        fail(DnsRoute.TROUBLE_AFTER - 1)
        route.answered(route.attempt())
        fail(DnsRoute.TROUBLE_AFTER - 1)
        assertEquals(DnsStatus(), status)
        assertTrue(route.failed(route.attempt()))
        assertFalse(route.failed(route.attempt()))
        assertEquals(DnsStatus(trouble = true), status)
        route.answered(route.attempt())
        assertEquals(DnsStatus(), status)
    }

    /** An einer Verbindung haengen viele Anfragen, die zusammen scheitern. */
    @Test fun aHiccupIsNoReasonToGiveUpEncryption() {
        // Ein einzelner Ausfall von vorhin zaehlt nicht mit
        fail(1)
        now.addAndGet(DnsRoute.OFFER_AFTER * 10)
        fail(50)
        now.addAndGet(DnsRoute.OFFER_AFTER - 1)
        fail(50)
        assertEquals(DnsStatus(trouble = true), status)
        now.incrementAndGet()
        fail(1)
        assertEquals(offer, status)
        // Von selbst geht nichts an den Server des Netzes
        assertSame(chosen, route.attempt().upstream)
        route.answered(route.attempt())
        assertEquals(DnsStatus(), status)
    }

    @Test fun withoutNetworkNothingCountsAsFailure() {
        move(NetworkInfo())
        failLong()
        assertEquals(DnsStatus(), status)
        assertFalse(route.takeDetour(NetworkInfo.NONE))
        assertSame(chosen, route.attempt().upstream)
    }

    @Test fun usesTheServersOfTheNetworkOnRequest() {
        takeDetour()
        assertSame(borrowed, route.attempt().upstream)
        assertEquals(hotel.dns, servers())
        assertEquals(hotel.id, agreed())
    }

    @Test fun agreementCountsOnlyForTheNetworkTheUserSaw() {
        assertFalse(route.takeDetour(hotel.id))
        failLong()
        // Der Knopf stand noch da, das Netz ist aber schon ein anderes
        network = mobile
        assertFalse(route.takeDetour(hotel.id))
        // Auch dort antwortet nichts. Zugestimmt hat der Nutzer trotzdem nur fuer das Hotel.
        failLong()
        assertEquals(mobile.id, status.offer)
        assertFalse(route.takeDetour(hotel.id))
        assertSame(chosen, route.attempt().upstream)
    }

    @Test fun aNetworkChangeInTheMiddleOfTheRequestIsHarmless() {
        failLong()
        var reads = 0
        onRead = { if (++reads == 1) network = mobile }
        route.takeDetour(hotel.id)
        onRead = {}
        assertSame(chosen, route.attempt().upstream)
        assertTrue(servers().isEmpty())
        route.refresh()
        assertEquals(DnsStatus(), status)
    }

    @Test fun offersNothingWhereItWouldNotHelp() {
        route.choose(router)
        failLong()
        assertEquals(DnsStatus(trouble = true), status)
        // Derselbe Server, etwa ein Pi-hole, das auch der Router nennt
        route.choose(Fake(hotel.dns + mobile.dns))
        failLong()
        assertEquals(DnsStatus(trouble = true), status)
        // Nennt der Router ausserdem sich selbst, hilft es doch
        move(hotel.copy(dns = hotel.dns + InetAddress.getByName("10.0.0.2")))
        takeDetour()
        assertEquals(listOf(InetAddress.getByName("10.0.0.2")), servers())
        move(hotel)
        route.choose(Fake(mobile.dns))
        failLong()
        assertEquals(offer, status)
        route.choose(chosen)
        move(hotel.copy(dns = emptyList()))
        failLong()
        assertEquals(DnsStatus(trouble = true), status)
        // Die Server erfaehrt Android manchmal erst spaeter
        move(hotel)
        assertEquals(offer, status)
    }

    @Test fun anotherNetworkNeverGetsARequestByAccident() {
        takeDetour()
        network = mobile
        assertTrue(servers().isEmpty())
        assertSame(chosen, route.attempt().upstream)
        route.refresh()
        assertEquals(DnsStatus(), status)
    }

    @Test fun theSameConnectionKeepsTheDetour() {
        takeDetour()
        move(mobile)
        move(hotel)
        assertEquals(detour, status)
        // Neu verbunden heisst neu fragen
        move(hotel.copy(id = 3))
        assertEquals(DnsStatus(), status)
        assertSame(chosen, route.attempt().upstream)
    }

    @Test fun anAgreementReplacesTheOneBefore() {
        takeDetour()
        move(mobile)
        takeDetour()
        move(hotel)
        assertEquals(DnsStatus(), status)
    }

    @Test fun aNewNetworkStartsWithoutTheOldFailures() {
        val late = route.attempt()
        fail(DnsRoute.TROUBLE_AFTER - 1)
        network = mobile
        repeat(DnsRoute.TROUBLE_AFTER) { route.failed(late) }
        fail(DnsRoute.TROUBLE_AFTER - 1)
        assertFalse(status.trouble)
    }

    @Test fun lateResultsOfTheChosenServerChangeNothing() {
        val late = route.attempt()
        takeDetour()
        repeat(DnsRoute.TROUBLE_AFTER) { route.failed(late) }
        repeat(DnsRoute.PROOFS) { assertFalse(route.answered(late)) }
        assertEquals(detour, status)
    }

    /** Beim Ausschalten sind oft noch Anfragen unterwegs. */
    @Test fun lateResultsDoNotSpoilAFreshStart() {
        val late = route.attempt()
        route.reset()
        repeat(DnsRoute.TROUBLE_AFTER) { route.failed(late) }
        assertEquals(DnsStatus(), status)
    }

    @Test fun noticesWhenTheServerOfTheNetworkFailsToo() {
        takeDetour()
        failLong()
        assertEquals(DnsStatus(trouble = true, detour = true), status)
        // Dann ist nichts zu verlieren, es wird oefter nachgesehen
        assertTrue(knock() != null)
        assertNull(knock(DnsRoute.KNOCK_SOON - 1))
        assertTrue(knock(1) != null)
    }

    @Test fun knocksSoonThenRarely() {
        assertNull(knock())
        takeDetour()
        assertNull(knock(DnsRoute.KNOCK_SOON - 1))
        val first = knock(1)!!
        assertSame(chosen, first.upstream)
        route.failed(first)
        assertEquals(detour, status)
        assertNull(knock(DnsRoute.KNOCK - 1))
        route.failed(knock(1)!!)
        now.addAndGet(DnsRoute.KNOCK_DARK - 1)
        assertNull(route.knock(screenOn = false))
        now.incrementAndGet()
        assertTrue(route.knock(screenOn = false) != null)
    }

    @Test fun returnsAfterTwoAnswersInARow() {
        takeDetour()
        assertFalse(route.answered(knock()!!))
        // Die Bestaetigung darf sofort folgen
        route.failed(knock(0)!!)
        assertFalse(route.answered(knock()!!))
        assertEquals(detour, status)
        assertTrue(route.answered(knock(0)!!))
        assertEquals(DnsStatus(), status)
        assertSame(chosen, route.attempt().upstream)
    }

    @Test fun aKnockProvesNothingForAnotherNetworkOrServer() {
        takeDetour()
        val hotelKnocks = List(2) { knock()!! }
        move(mobile)
        hotelKnocks.forEach { assertFalse(route.answered(it)) }
        move(hotel)
        assertEquals(detour, status)

        route.choose(Fake())
        takeDetour()
        hotelKnocks.forEach { assertFalse(route.answered(it)) }
        assertEquals(detour, status)
    }

    @Test fun asksForTheSignInFirst() {
        move(hotel.copy(portal = true))
        failLong()
        assertEquals(offer.copy(portal = true), status)
        assertTrue(route.takeDetour(status.offer))
        // Angemeldet, da lohnt es sich gleich nachzusehen
        move(hotel)
        assertEquals(detour, status)
        assertTrue(knock(0) != null)
    }

    @Test fun signingInForgetsTheFailures() {
        move(hotel.copy(portal = true))
        failLong()
        move(hotel)
        assertEquals(DnsStatus(), status)
    }

    @Test fun goesBackOnRequestAndWithANewChoice() {
        takeDetour()
        route.reset()
        assertEquals(DnsStatus(), status)
        assertSame(chosen, route.attempt().upstream)

        takeDetour()
        val other = Fake()
        assertSame(chosen, route.choose(other))
        assertEquals(DnsStatus(), status)
        assertSame(other, route.attempt().upstream)
    }

    @Test fun survivesEverythingAtOnce() {
        val networks = listOf(hotel, mobile, NetworkInfo(), hotel.copy(portal = true))
        val threads = List(6) { n ->
            thread {
                repeat(5_000) { i ->
                    when ((i + n) % 6) {
                        0 -> move(networks[i / 7 % networks.size])
                        1 -> route.takeDetour(status.offer)
                        2 -> route.knock(true)?.let(route::answered)
                        3 -> route.answered(route.attempt())
                        4 -> now.addAndGet(5_000)
                        else -> fail(20)
                    }
                }
            }
        }
        threads.forEach { it.join() }
        val before = status
        route.refresh()
        assertEquals(before, status)
        assertEquals(status.detour, route.attempt().upstream === borrowed)
    }
}
