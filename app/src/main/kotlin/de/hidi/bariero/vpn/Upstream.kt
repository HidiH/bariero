/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.vpn

import de.hidi.bariero.core.Dns
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Beantwortet durchgelassene Anfragen. Blockiert, gehoert also in den Hintergrund. */
interface Upstream {
    /** @throws IOException wenn keine brauchbare Antwort kam */
    fun resolve(query: ByteArray, question: Dns.Question): ByteArray

    /** Das Netz hat gewechselt, alte Verbindungen sind wertlos. */
    fun onNetworkChanged() {}

    fun close() {}
}

/** Gewoehnliches DNS. Unsere App laeuft am Tunnel vorbei, die Sockets brauchen keinen Schutz. */
class PlainUpstream(private val servers: () -> List<InetAddress>) : Upstream {

    override fun resolve(query: ByteArray, question: Dns.Question): ByteArray {
        val servers = servers()
        if (servers.isEmpty()) throw UnknownHostException("Kein DNS-Server bekannt")
        var failure: IOException? = null
        for (round in 0 until ROUNDS) {
            for (server in servers.take(2)) {
                try {
                    val answer = udp(server, query, question)
                    return if (Dns.isTruncated(answer)) tcp(server, query, question) else answer
                } catch (ex: IOException) {
                    failure = ex
                }
            }
        }
        throw failure!!
    }

    private fun udp(server: InetAddress, query: ByteArray, question: Dns.Question): ByteArray =
        DatagramSocket().use { socket ->
            // Verbunden nimmt der Socket nur Pakete von genau diesem Server an
            // Als SocketAddress: nur so meldet Java "nicht erreichbar" als IOException, und der zweite
            // Server kommt an die Reihe
            socket.connect(InetSocketAddress(server, PORT))
            socket.send(DatagramPacket(query, query.size))
            val buffer = DatagramPacket(ByteArray(MAX_UDP), MAX_UDP)
            val deadline = System.nanoTime() + TIMEOUT * 1_000_000L
            while (true) {
                val left = ((deadline - System.nanoTime()) / 1_000_000).toInt()
                if (left <= 0) throw SocketTimeoutException()
                socket.soTimeout = left
                buffer.length = MAX_UDP
                socket.receive(buffer)
                val answer = buffer.data.copyOf(buffer.length)
                if (Dns.answers(answer, query, question)) return answer
            }
            @Suppress("UNREACHABLE_CODE")
            throw SocketTimeoutException()
        }

    private fun tcp(server: InetAddress, query: ByteArray, question: Dns.Question): ByteArray =
        Socket().use { socket ->
            socket.connect(InetSocketAddress(server, PORT), TIMEOUT)
            socket.soTimeout = TIMEOUT
            val out = DataOutputStream(socket.getOutputStream().buffered())
            out.writeShort(query.size)
            out.write(query)
            out.flush()
            val input = DataInputStream(socket.getInputStream())
            val answer = ByteArray(input.readUnsignedShort())
            input.readFully(answer)
            if (!Dns.answers(answer, query, question)) throw IOException("Antwort passt nicht zur Frage")
            answer
        }

    private companion object {
        const val PORT = 53
        const val TIMEOUT = 2000
        const val ROUNDS = 2
        const val MAX_UDP = 4096
    }
}

/**
 * DNS over HTTPS nach RFC 8484. Alle Anfragen teilen sich eine HTTP/2-Verbindung.
 *
 * Steht noch keine, baut genau einer sie auf und die anderen warten auf ihn. Ohne das oeffnete
 * jede der Dutzenden Anfragen gleich nach dem Start ihre eigene, und allein die
 * Zertifikatspruefungen lasteten das Geraet so aus, dass alle in die Zeitueberschreitung liefen.
 */
class HttpsUpstream(address: String, private val bootstrap: List<InetAddress>) : Upstream {

    private val url = address.toHttpUrl()
    private val pool = ConnectionPool(2, 60, TimeUnit.SECONDS)
    private val http = OkHttpClient.Builder()
        .connectionPool(pool)
        // Die Adresse des DNS-Servers kann nicht ueber DNS kommen
        .dns { host ->
            if (host == url.host && bootstrap.isNotEmpty()) bootstrap
            else InetAddress.getAllByName(host).toList()
        }
        .connectTimeout(3, TimeUnit.SECONDS)
        // Laenger als eine Anfrage braucht, kuerzer als callTimeout: erst ein Lesefehler
        // veranlasst OkHttp, die Verbindung zu pruefen und notfalls zu verwerfen
        .readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()
    private val connecting = http.newBuilder()
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()
    private val shared = SharedConnection()

    override fun resolve(query: ByteArray, question: Dns.Question): ByteArray {
        // Mit Nummer 0, so empfiehlt es der Standard
        val body = Dns.withId(query, 0).toRequestBody(TYPE)
        val request = Request.Builder().url(url).header("Accept", TYPE.toString()).post(body).build()
        val answer = shared.use(
            connect = {
                pool.evictAll()
                fetch(connecting, request)
            },
            connected = { pool.connectionCount() > 0 },
            request = { fetch(http, request) },
        )
        return Dns.withId(answer, Dns.id(query)).also {
            if (!Dns.answers(it, query, question)) throw IOException("Antwort passt nicht zur Frage")
        }
    }

    private fun fetch(client: OkHttpClient, request: Request): ByteArray = client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw BadAnswer("HTTP ${response.code}")
        val source = response.body.source()
        source.request(MAX_ANSWER + 1L)
        if (source.buffer.size !in 12..MAX_ANSWER) throw BadAnswer("Unbrauchbare Antwort")
        source.readByteArray()
    }

    override fun onNetworkChanged() {
        shared.lost()
        http.dispatcher.cancelAll()
        pool.evictAll()
    }

    override fun close() = onNetworkChanged()

    private companion object {
        val TYPE = "application/dns-message".toMediaType()
        const val MAX_ANSWER = 65_000L // muss in ein UDP-Paket passen
    }
}

/** Die Verbindung steht, nur diese eine Antwort taugt nichts. */
internal class BadAnswer(message: String) : IOException(message)

/** Sorgt dafuer, dass eine gemeinsame Verbindung nur von einem zugleich aufgebaut wird. */
internal class SharedConnection {

    private var attempt: CompletableFuture<Unit>? = null

    @Volatile
    private var lastSuccess = 0L

    /**
     * @param connect baut die Verbindung auf und stellt darueber gleich die eigene Anfrage
     * @param connected ob sie noch steht. Nach einer Weile Ruhe raeumt OkHttp sie ab.
     * @param request stellt die Anfrage ueber die bestehende Verbindung
     */
    fun <T> use(connect: () -> T, connected: () -> Boolean = { true }, request: () -> T): T {
        repeat(2) {
            var mine = false
            val current = synchronized(this) {
                attempt?.takeUnless { it.isDone && !connected() } ?: CompletableFuture<Unit>().also {
                    attempt = it
                    mine = true
                }
            }
            if (mine) {
                return try {
                    connect().also {
                        lastSuccess = System.nanoTime()
                        current.complete(Unit)
                    }
                } catch (ex: BadAnswer) {
                    current.complete(Unit)
                    throw ex
                } catch (ex: Throwable) {
                    // Die Wartenden scheitern sofort mit, die naechste Anfrage versucht es neu
                    forget(current)
                    current.completeExceptionally(ex)
                    throw ex
                }
            }
            try {
                current.get(MAX_WAIT, TimeUnit.SECONDS)
            } catch (ex: ExecutionException) {
                throw IOException("Keine Verbindung", ex.cause)
            } catch (ex: TimeoutException) {
                throw IOException("Keine Verbindung", ex)
            }
            try {
                return request().also { lastSuccess = System.nanoTime() }
            } catch (ex: BadAnswer) {
                throw ex
            } catch (ex: IOException) {
                // Auf manche Namen antwortet der Server nur langsam. Kamen eben noch andere
                // Antworten, liegt es daran und nicht an der Verbindung.
                val slowName = ex is InterruptedIOException && System.nanoTime() - lastSuccess < ALIVE
                if (slowName || it == 1) throw ex
                // Sonst ist sie meist im Ruhezustand gestorben. Wer es zuerst merkt, baut sie neu auf.
                forget(current)
            }
        }
        throw IOException("Keine Verbindung")
    }

    fun lost() = synchronized(this) { attempt = null }

    private fun forget(failed: CompletableFuture<Unit>) = synchronized(this) {
        if (attempt === failed) attempt = null
    }

    private companion object {
        const val MAX_WAIT = 12L
        const val ALIVE = 4_000_000_000L
    }
}
