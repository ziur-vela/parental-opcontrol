package net.opcontrol.parental

import net.opcontrol.parental.core.TunReadLoop
import net.opcontrol.parental.core.TunReadSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class TunReadLoopTest {
    @Test
    fun idleWaitsWithoutRepeatedReads() {
        val reads = AtomicInteger()
        val polls = AtomicInteger()
        val active = AtomicBoolean(true)
        val source = object : TunReadSource {
            override fun awaitReadable(timeoutMs: Int): Boolean {
                polls.incrementAndGet()
                Thread.sleep(10)
                return false
            }

            override fun read(buffer: ByteArray): Int {
                reads.incrementAndGet()
                return -1
            }
        }
        val thread = Thread {
            TunReadLoop(source, { active.get() }, { true }, pollTimeoutMs = 50).run()
        }
        thread.start()
        Thread.sleep(120)
        active.set(false)
        thread.join(500)
        assertFalse(thread.isAlive)
        assertEquals(0, reads.get())
        assertTrue(polls.get() >= 1)
    }

    @Test
    fun stopEndsAWaitingPollQuickly() {
        val entered = CountDownLatch(1)
        val wake = CountDownLatch(1)
        val active = AtomicBoolean(true)
        val reads = AtomicInteger()
        val source = object : TunReadSource {
            override fun awaitReadable(timeoutMs: Int): Boolean {
                entered.countDown()
                wake.await(5, TimeUnit.SECONDS)
                return false
            }

            override fun read(buffer: ByteArray): Int {
                reads.incrementAndGet()
                return -1
            }
        }
        val thread = Thread {
            TunReadLoop(source, { active.get() }, { true }, pollTimeoutMs = 1000).run()
        }
        thread.start()
        assertTrue(entered.await(500, TimeUnit.MILLISECONDS))
        val start = System.nanoTime()
        active.set(false)
        wake.countDown()
        thread.join(500)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertFalse(thread.isAlive)
        assertTrue("stop took ${elapsedMs}ms", elapsedMs < 300)
        assertEquals(0, reads.get())
    }

    @Test
    fun zeroEofAndErrorsEndWithoutSpinning() {
        for (mode in listOf("eof", "error")) {
            val reads = AtomicInteger()
            val ended = AtomicInteger()
            val source = object : TunReadSource {
                override fun awaitReadable(timeoutMs: Int): Boolean = true

                override fun read(buffer: ByteArray): Int {
                    reads.incrementAndGet()
                    return when (mode) {
                        "eof" -> -1
                        else -> throw IllegalStateException("boom")
                    }
                }
            }
            var reason: String? = null
            TunReadLoop(
                source = source,
                isActive = { true },
                onPacket = { true },
                onEnded = { reason = it; ended.incrementAndGet() },
                pollTimeoutMs = 1000
            ).run()
            assertEquals("mode $mode reads", 1, reads.get())
            assertEquals("mode $mode ended", 1, ended.get())
            assertNotNull("mode $mode reason", reason)
        }
    }

    @Test
    fun aShortRunOfEmptyReadsDoesNotEndTheFilterAndALongOneDoes() {
        val reads = AtomicInteger()
        val pauses = AtomicInteger()
        val packets = AtomicInteger()
        var reason: String? = null
        val source = object : TunReadSource {
            override fun awaitReadable(timeoutMs: Int): Boolean = true
            override fun read(buffer: ByteArray): Int = if (reads.incrementAndGet() == 6) 1 else 0
        }
        TunReadLoop(
            source = source,
            isActive = { true },
            onPacket = { packets.incrementAndGet(); true },
            onEnded = { reason = it },
            pause = { pauses.incrementAndGet() }
        ).run()
        assertEquals(1, packets.get())
        assertEquals("empty reads", reason)
        assertEquals(6 + TunReadLoop.MAX_EMPTY_READS, reads.get())
        assertEquals(5 + TunReadLoop.MAX_EMPTY_READS - 1, pauses.get())
    }

    @Test
    fun readablePacketIsDeliveredAndLoopStopsOnEof() {
        val packets = mutableListOf<ByteArray>()
        val reads = AtomicInteger()
        val source = object : TunReadSource {
            override fun awaitReadable(timeoutMs: Int): Boolean {
                assertEquals(1000, timeoutMs)
                return true
            }

            override fun read(buffer: ByteArray): Int {
                return if (reads.getAndIncrement() == 0) {
                    buffer[0] = 7
                    buffer[1] = 8
                    buffer[2] = 9
                    3
                } else {
                    -1
                }
            }
        }
        var ended = false
        TunReadLoop(
            source = source,
            isActive = { true },
            onPacket = { packets.add(it); true },
            onEnded = { ended = true },
            pollTimeoutMs = 1000
        ).run()
        assertEquals(1, packets.size)
        assertEquals(listOf<Byte>(7, 8, 9), packets[0].toList())
        assertTrue(ended)
    }
}
