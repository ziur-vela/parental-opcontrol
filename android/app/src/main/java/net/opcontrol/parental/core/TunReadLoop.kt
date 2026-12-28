// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

interface TunReadSource {
    fun awaitReadable(timeoutMs: Int): Boolean
    fun read(buffer: ByteArray): Int
}

class TunReadLoop(
    private val source: TunReadSource,
    private val isActive: () -> Boolean,
    private val onPacket: (ByteArray) -> Boolean,
    private val onEnded: (String?) -> Unit = {},
    private val pollTimeoutMs: Int = 1000,
    private val pause: (Long) -> Unit = { Thread.sleep(it) }
) {
    fun run() {
        val buffer = ByteArray(MAX_PACKET_SIZE)
        var emptyReads = 0
        while (isActive()) {
            val ready = try {
                source.awaitReadable(pollTimeoutMs)
            } catch (ex: Exception) {
                if (isActive()) onEnded(ex.message ?: "poll error")
                return
            }
            if (!isActive()) return
            if (!ready) continue
            val count = try {
                source.read(buffer)
            } catch (ex: Exception) {
                if (isActive()) onEnded(ex.message ?: "read error")
                return
            }
            if (count == 0) {
                // Not an end: wait a moment and try again, but never spin or wait forever.
                emptyReads++
                if (emptyReads >= MAX_EMPTY_READS) {
                    if (isActive()) onEnded("empty reads")
                    return
                }
                try {
                    pause(EMPTY_READ_PAUSE_MS)
                } catch (_: InterruptedException) {
                    return
                }
                continue
            }
            if (count < 0) {
                if (isActive()) onEnded("eof")
                return
            }
            emptyReads = 0
            if (!onPacket(buffer.copyOf(count))) return
        }
    }

    companion object {
        const val MAX_PACKET_SIZE = 32767
        const val POLL_TIMEOUT_MS = 1000
        const val MAX_EMPTY_READS = 20
        const val EMPTY_READ_PAUSE_MS = 100L
    }
}
