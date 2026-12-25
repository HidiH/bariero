package de.hidi.bariero.vpn

import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedConnectionTest {

    private fun <T> together(count: Int, work: () -> T): List<Result<T>> {
        val pool = Executors.newFixedThreadPool(count)
        try {
            return pool.invokeAll(List(count) { Callable { runCatching(work) } }).map { it.get(20, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun manyAtOnceOpenOneConnection() {
        val shared = SharedConnection()
        val connects = AtomicInteger()
        val results = together(50) {
            shared.use(connect = { connects.incrementAndGet(); Thread.sleep(200); "neu" }, request = { "bestehend" })
        }
        assertEquals(1, connects.get())
        assertEquals(1, results.count { it.getOrNull() == "neu" })
        assertEquals(49, results.count { it.getOrNull() == "bestehend" })
    }

    @Test fun whenConnectingFailsEveryoneLearnsItAtOnceAndTheNextTriesAgain() {
        val shared = SharedConnection()
        val connects = AtomicInteger()
        val begin = System.nanoTime()
        val results = together(20) {
            shared.use<String>(connect = { connects.incrementAndGet(); Thread.sleep(300); throw IOException("aus") }, request = { "ok" })
        }
        assertTrue(results.all { it.exceptionOrNull() is IOException })
        assertTrue("nicht nacheinander", (System.nanoTime() - begin) / 1_000_000 < 2000)
        assertTrue(connects.get() < 20)
        assertEquals("ok", shared.use(connect = { "ok" }, request = { "alt" }))
    }

    @Test fun aDeadConnectionIsReplacedOnce() {
        val shared = SharedConnection()
        shared.use(connect = { }, request = { })
        val alive = AtomicBoolean(false)
        val connects = AtomicInteger()
        val results = together(30) {
            shared.use(
                connect = { connects.incrementAndGet(); Thread.sleep(50); alive.set(true); "ok" },
                request = { if (alive.get()) "ok" else throw IOException("tot") },
            )
        }
        assertTrue(results.all { it.getOrNull() == "ok" })
        assertEquals(1, connects.get())
    }

    @Test fun aServerThatRefusesIsNotAskedForever() {
        val shared = SharedConnection()
        shared.use(connect = { }, request = { })
        val requests = AtomicInteger()
        val result = runCatching {
            shared.use<Unit>(connect = { requests.incrementAndGet(); throw IOException() }, request = { requests.incrementAndGet(); throw IOException() })
        }
        assertTrue(result.isFailure)
        assertEquals(2, requests.get())
    }

    @Test fun oneSlowNameOrBadAnswerDoesNotCostTheConnection() {
        val shared = SharedConnection()
        val connects = AtomicInteger()
        val connect = { connects.incrementAndGet(); Unit }
        shared.use(connect) { }
        for (failure in listOf(java.net.SocketTimeoutException(), BadAnswer("HTTP 400"))) {
            assertTrue(runCatching { shared.use(connect) { throw failure } }.isFailure)
            shared.use(connect) { }
        }
        assertEquals(1, connects.get())
    }

    @Test fun aConnectionClosedWhileIdleIsReplacedOnce() {
        val shared = SharedConnection()
        val open = AtomicBoolean(false)
        val connects = AtomicInteger()
        val strays = AtomicInteger()
        fun ask() = shared.use(
            connect = { connects.incrementAndGet(); Thread.sleep(100); open.set(true) },
            request = { if (!open.get()) strays.incrementAndGet() },
            connected = open::get,
        )
        ask()
        open.set(false)
        assertTrue(together(30) { ask() }.all { it.isSuccess })
        assertEquals("einmal am Anfang, einmal nach der Ruhe", 2, connects.get())
        assertEquals(0, strays.get())
    }
}
