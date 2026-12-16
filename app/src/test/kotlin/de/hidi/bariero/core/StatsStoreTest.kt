package de.hidi.bariero.core

import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsStoreTest {

    private val hour = StatsStore.HOUR

    @Test fun countsPerHost() {
        val store = StatsStore()
        store.record("a.com", Verdict.PASSED, "app.one", 1)
        store.record("a.com", Verdict.BLOCKED, null, 3)
        store.record("b.com", Verdict.USER_BLOCKED, null, hour + 4)
        val snapshot = store.snapshot(hour + 5)
        assertEquals(
            setOf(
                HostStats("a.com", 3, 1, 1, Verdict.BLOCKED, "app.one"),
                HostStats("b.com", hour + 4, 0, 1, Verdict.USER_BLOCKED),
            ),
            snapshot.hosts.toSet(),
        )
        assertEquals(listOf(HourStats(0, 1, 1), HourStats(1, 0, 1)), snapshot.hours)
        assertEquals(2, snapshot.blockedTotal)
        assertEquals(1, snapshot.since)
    }

    @Test fun recentAreNewestFirstWithoutDuplicates() {
        val store = StatsStore()
        listOf("a", "b", "c", "a", "d", "d").forEachIndexed { i, it -> store.record(it, Verdict.BLOCKED, null, i.toLong()) }
        store.record("e", Verdict.PASSED, null, 9)
        assertEquals(listOf("d", "a", "c"), store.recentlyBlocked())
    }

    @Test fun mergeKeepsWhatWasCountedBeforeLoading() {
        val store = StatsStore()
        store.record("a", Verdict.PASSED, null, 10)
        store.merge(
            StatsSnapshot(
                blockedTotal = 100, since = 2, hours = listOf(HourStats(0, 5, 6)),
                hosts = listOf(HostStats("a", 5, 7, 1, Verdict.BLOCKED, "x"), HostStats("b", 3, 0, 1, Verdict.BLOCKED)),
            ),
        )
        val snapshot = store.snapshot(11)
        assertEquals(HostStats("a", 10, 8, 1, Verdict.PASSED, "x"), snapshot.hosts.first { it.host == "a" })
        assertEquals(listOf(HourStats(0, 6, 6)), snapshot.hours)
        assertEquals(100, snapshot.blockedTotal)
        assertEquals(2, snapshot.since)
    }

    @Test fun oldThingsAreDropped() {
        val store = StatsStore(maxHosts = 10)
        (1..11).forEach { store.record("h$it", Verdict.PASSED, null, it.toLong()) }
        assertEquals((4..11).map { "h$it" }.toSet(), store.snapshot(12).hosts.map { it.host }.toSet())
        assertEquals(1, store.snapshot(167 * hour).hours.size)
        assertEquals(0, store.snapshot(168 * hour).hours.size)
    }

    @Test fun clearEmptiesEverything() {
        val store = StatsStore()
        store.record("a", Verdict.BLOCKED, null, 1)
        store.clear(5)
        assertEquals(StatsSnapshot(since = 5), store.snapshot(5))
        assertTrue(store.recentlyBlocked().isEmpty())
    }

    @Test fun survivesConcurrentUse() {
        val store = StatsStore(maxHosts = 50)
        val writers = (0 until 4).map { t ->
            thread { repeat(20_000) { store.record("h${(it * (t + 1)) % 200}", Verdict.BLOCKED, null, it.toLong()) } }
        }
        while (writers.any { it.isAlive }) {
            store.snapshot(20_000)
            store.recentlyBlocked()
        }
        assertEquals(80_000, store.snapshot(20_000).blockedTotal)
    }
}
