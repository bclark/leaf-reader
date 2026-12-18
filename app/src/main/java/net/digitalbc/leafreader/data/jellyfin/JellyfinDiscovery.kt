package net.digitalbc.leafreader.data.jellyfin

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A Jellyfin server that answered the local discovery probe (LEAF-40). */
data class DiscoveredJellyfinServer(
    val id: String,
    val name: String,
    val address: String,
)

/** Discovery could not send its probe at all, e.g. no network or local network access denied. */
class JellyfinDiscoveryUnavailableException(cause: Throwable?) :
    IOException("Couldn't search this network", cause)

/**
 * Jellyfin's standard client discovery (LEAF-40): one UDP broadcast of
 * "Who is JellyfinServer?" to port 7359, then collect replies for a bounded window.
 *
 * Discovery only finds candidates. It never sends credentials, never connects, and never changes
 * settings; the caller fills the server URL only after the user picks a result. There is no subnet
 * scan: the probe goes to the limited broadcast address and each active IPv4 interface's own
 * broadcast address. Cancelling the calling coroutine stops the search within [POLL_MS].
 */
class JellyfinDiscovery(
    private val port: Int = DISCOVERY_PORT,
    private val windowMs: Long = DEFAULT_WINDOW_MS,
    private val targets: () -> List<InetAddress> = ::defaultBroadcastTargets,
) {
    suspend fun search(): List<DiscoveredJellyfinServer> = withContext(Dispatchers.IO) {
        DatagramSocket(null as java.net.SocketAddress?).use { socket ->
            socket.broadcast = true
            socket.bind(InetSocketAddress(0))
            val probe = PROBE.toByteArray(Charsets.US_ASCII)
            var sent = 0
            var lastError: IOException? = null
            for (target in targets().distinct()) {
                try {
                    socket.send(DatagramPacket(probe, probe.size, target, port))
                    sent++
                } catch (e: IOException) {
                    lastError = e
                }
            }
            if (sent == 0) throw JellyfinDiscoveryUnavailableException(lastError)

            val found = LinkedHashMap<String, DiscoveredJellyfinServer>()
            val buffer = ByteArray(MAX_REPLY_BYTES)
            val deadline = System.nanoTime() + windowMs * 1_000_000
            while (true) {
                ensureActive()
                val remainingMs = (deadline - System.nanoTime()) / 1_000_000
                if (remainingMs <= 0) break
                socket.soTimeout = remainingMs.coerceIn(1, POLL_MS).toInt()
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val reply = parseJellyfinDiscoveryReply(
                    String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                ) ?: continue
                if (reply.id !in found && found.size < MAX_SERVERS) found[reply.id] = reply
            }
            found.values.toList()
        }
    }

    companion object {
        const val DISCOVERY_PORT = 7359
        const val PROBE = "Who is JellyfinServer?"
        const val DEFAULT_WINDOW_MS = 3_000L
        internal const val POLL_MS = 200L
        private const val MAX_REPLY_BYTES = 4_096
        private const val MAX_SERVERS = 20
        private const val MAX_NAME_CHARS = 80

        /** Limited broadcast plus each up, non-loopback IPv4 interface's directed broadcast. */
        fun defaultBroadcastTargets(): List<InetAddress> {
            val targets = mutableListOf<InetAddress>(InetAddress.getByName("255.255.255.255"))
            runCatching {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                    .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
                    .flatMap { it.interfaceAddresses }
                    .filter { it.address is Inet4Address }
                    .mapNotNullTo(targets) { it.broadcast }
            }
            return targets.distinct()
        }

        /**
         * Parses one discovery reply such as
         * `{"Address":"http://192.168.1.20:8096","Id":"…","Name":"Technodrome","EndpointAddress":null}`.
         * Returns null for anything that isn't a usable http(s) server address with an Id.
         */
        fun parseJellyfinDiscoveryReply(text: String): DiscoveredJellyfinServer? = runCatching {
            val json = JSONObject(text)
            val id = json.optString("Id").trim()
            val address = json.optString("Address").trim().trimEnd('/')
            if (id.isEmpty() || address.isEmpty()) return null
            val uri = URI(address)
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return null
            if (uri.host.isNullOrBlank() || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
            val name = json.optString("Name").trim().ifEmpty { uri.host }.take(MAX_NAME_CHARS)
            DiscoveredJellyfinServer(id = id, name = name, address = address)
        }.getOrNull()
    }
}
