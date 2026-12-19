package net.digitalbc.leafreader.data.jellyfin

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.digitalbc.leafreader.ui.menu.JellyfinDiscoveryState
import net.digitalbc.leafreader.ui.menu.isSelectedJellyfinServer
import net.digitalbc.leafreader.ui.menu.runJellyfinDiscovery
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** LEAF-40: discovery against a loopback UDP responder; no real network or server involved. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class JellyfinDiscoveryTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private var responder: Responder? = null

    @After fun tearDown() {
        responder?.close()
    }

    /** Answers every probe with [replies], each sent as its own datagram back to the sender. */
    private class Responder(private val replies: List<String>) : AutoCloseable {
        val socket = DatagramSocket(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
        val probes = CopyOnWriteArrayList<String>()
        private val worker = thread(isDaemon = true) {
            val buf = ByteArray(1024)
            while (!socket.isClosed) {
                val packet = DatagramPacket(buf, buf.size)
                try { socket.receive(packet) } catch (_: Exception) { break }
                probes += String(packet.data, packet.offset, packet.length, Charsets.US_ASCII)
                for (reply in replies) {
                    val bytes = reply.toByteArray()
                    socket.send(DatagramPacket(bytes, bytes.size, packet.socketAddress))
                }
            }
        }
        val port get() = socket.localPort
        override fun close() { socket.close(); worker.join(1_000) }
    }

    private fun discoveryFor(vararg replies: String, windowMs: Long = 500): JellyfinDiscovery {
        val r = Responder(replies.toList()).also { responder = it }
        return JellyfinDiscovery(port = r.port, windowMs = windowMs, targets = { listOf(loopback) })
    }

    private fun reply(id: String, name: String, address: String) =
        """{"Address":"$address","Id":"$id","Name":"$name","EndpointAddress":null}"""

    @Test fun `found - lists name and address and sends only the standard probe`() = runBlocking {
        val discovery = discoveryFor(reply("a1", "Technodrome", "http://192.168.1.20:8096"))
        val servers = discovery.search()
        assertEquals(listOf(DiscoveredJellyfinServer("a1", "Technodrome", "http://192.168.1.20:8096")), servers)
        assertEquals(listOf("Who is JellyfinServer?"), responder!!.probes)
    }

    @Test fun `none - returns empty after the bounded window`() = runBlocking {
        val discovery = discoveryFor(windowMs = 300)
        val started = System.nanoTime()
        assertEquals(emptyList<DiscoveredJellyfinServer>(), discovery.search())
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("search must stop near its window, took ${elapsedMs}ms", elapsedMs in 250..2_000)
        assertEquals(JellyfinDiscoveryState.NoneFound, runJellyfinDiscovery { discovery.search() })
    }

    @Test fun `multiple servers are kept in reply order and deduplicated by Id`() = runBlocking {
        val discovery = discoveryFor(
            reply("a1", "Technodrome", "http://192.168.1.20:8096"),
            reply("b2", "Dimension X", "https://jf.example.com"),
            reply("a1", "Technodrome (again)", "http://10.0.0.5:8096"),
        )
        val servers = discovery.search()
        assertEquals(listOf("a1", "b2"), servers.map { it.id })
        assertEquals("Technodrome", servers[0].name)
        assertEquals("https://jf.example.com", servers[1].address)
    }

    @Test fun `malformed replies are ignored without losing valid ones`() = runBlocking {
        val discovery = discoveryFor(
            "not json",
            """{"Id":"x","Name":"No address"}""",
            """{"Address":"http://192.168.1.9:8096","Name":"No id"}""",
            reply("f", "Bad scheme", "ftp://192.168.1.9"),
            reply("u", "Userinfo", "http://user:pw@192.168.1.9:8096"),
            reply("ok", "Good", "http://192.168.1.30:8096/"),
        )
        assertEquals(listOf(DiscoveredJellyfinServer("ok", "Good", "http://192.168.1.30:8096")), discovery.search())
    }

    @Test fun `a blank name falls back to the host`() {
        val parsed = JellyfinDiscovery.parseJellyfinDiscoveryReply(reply("z", " ", "http://192.168.1.40:8096"))
        assertEquals("192.168.1.40", parsed?.name)
        assertNull(JellyfinDiscovery.parseJellyfinDiscoveryReply("[]"))
    }

    @Test fun `cancellation stops the search promptly`() = runBlocking {
        val discovery = discoveryFor(windowMs = 30_000)
        val job = async(Dispatchers.Default) { discovery.search() }
        delay(300)
        val started = System.nanoTime()
        job.cancel()
        try { job.await(); fail("cancelled search must not return results") } catch (_: CancellationException) {}
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("cancel took ${elapsedMs}ms", elapsedMs < 1_000)
    }

    @Test fun `cancellation is not reported as a failed search`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val job = async { runJellyfinDiscovery { gate.await(); emptyList() } }
        delay(50)
        job.cancel()
        try { job.await(); fail("expected cancellation") } catch (_: CancellationException) {}
    }

    @Test fun `no probe could be sent maps to unavailable`() = runBlocking {
        val discovery = JellyfinDiscovery(port = 9, windowMs = 200, targets = { emptyList() })
        try { discovery.search(); fail("expected unavailable") } catch (_: JellyfinDiscoveryUnavailableException) {}
        assertEquals(JellyfinDiscoveryState.Unavailable, withTimeout(2_000) { runJellyfinDiscovery { discovery.search() } })
    }

    @Test fun `selected server matches the URL field after normalization`() {
        assertTrue(isSelectedJellyfinServer("http://192.168.1.20:8096", " http://192.168.1.20:8096/ "))
        assertFalse(isSelectedJellyfinServer("http://192.168.1.20:8096", "http://192.168.1.21:8096"))
        assertFalse(isSelectedJellyfinServer("http://192.168.1.20:8096", ""))
    }
}
