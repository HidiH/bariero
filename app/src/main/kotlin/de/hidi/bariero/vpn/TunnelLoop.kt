/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.vpn

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import de.hidi.bariero.core.Packet
import de.hidi.bariero.data.Journal
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import kotlin.concurrent.thread

/** Liest Pakete aus dem Tunnel, bis er geschlossen wird. */
class TunnelLoop(
    private val tunnel: ParcelFileDescriptor,
    private val onPacket: (Packet, (ByteArray) -> Unit) -> Unit,
    private val onBroken: (TunnelLoop) -> Unit,
) {

    private val output = FileOutputStream(tunnel.fileDescriptor)
    private val stopRead: FileDescriptor
    private val stopWrite: FileDescriptor
    private var closed = false

    init {
        val pipe = Os.pipe()
        stopRead = pipe[0]
        stopWrite = pipe[1]
        thread(name = "Tunnel", priority = Thread.MAX_PRIORITY) { run() }
    }

    private fun run() {
        val input = FileInputStream(tunnel.fileDescriptor)
        val buffer = ByteArray(32767)
        val polls = arrayOf(poll(tunnel.fileDescriptor), poll(stopRead))
        var broken = false
        try {
            while (true) {
                try {
                    Os.poll(polls, -1)
                } catch (ex: ErrnoException) {
                    if (ex.errno == OsConstants.EINTR) continue
                    throw ex
                }
                if (polls[1].revents.toInt() != 0) break
                if (polls[0].revents.toInt() and OsConstants.POLLIN == 0) throw IOException("Tunnel ist weg")
                val size = input.read(buffer)
                if (size > 0) Packet.parse(buffer, size)?.let { onPacket(it, ::write) }
            }
        } catch (ex: IOException) {
            broken = true
            Journal.warn("Tunnel abgerissen", ex)
        } catch (ex: ErrnoException) {
            broken = true
            Journal.warn("Tunnel abgerissen", ex)
        } finally {
            val report = synchronized(this) {
                val unexpected = broken && !closed
                closed = true
                unexpected
            }
            tunnel.close()
            try { Os.close(stopRead) } catch (_: ErrnoException) {}
            if (report) {
                try { Os.close(stopWrite) } catch (_: ErrnoException) {}
                onBroken(this)
            }
        }
    }

    private fun poll(descriptor: FileDescriptor) = StructPollfd().apply {
        fd = descriptor
        events = OsConstants.POLLIN.toShort()
    }

    @Synchronized
    private fun write(packet: ByteArray) {
        if (closed) return
        try {
            output.write(packet)
        } catch (_: IOException) {
            // Der Lesefaden merkt es auch und kuemmert sich
        }
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        try { Os.close(stopWrite) } catch (_: ErrnoException) {}
    }
}
