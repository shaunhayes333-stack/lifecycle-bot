package com.lifecyclebot.network

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.net.SocketFactory

/**
 * V5.0.9391 §EVERY_BYTE_ON_THE_WIRE_BY_HOST — owner, 10 Dec 23:49, asked what it takes to see where the data goes. The phone
 * counted about twice what the app's own meters saw (21:59 report: appRx 1,208 MB/h against metered 556 MB/h): NetBytes9368
 * counts an HTTP body only as far as its caller reads it (decompressed text past HttpBodyCap8305 is never read; an unread body
 * is never counted), counts websocket frames as payload characters (not wire bytes), and lives in one process — the lab
 * process (android:process=":lab8906", ResearchFollow8884's price reads) has its own copy, while the phone's count
 * (TrafficStats, by app uid) includes both.
 *
 * This counts what the phone counts: the raw TCP bytes in and out of every socket the app's OkHttp clients open (TLS records,
 * headers, compressed bodies, websocket frames, unread bodies), by the host it connected to. The shared client and the three
 * websocket clients built outside it take this socket factory. The lab process writes its totals to a file each minute; the
 * trading process reads them, so the report sets both against the phone's own count — whatever is left is traffic no OkHttp
 * client carried (system DNS, a library's own connection). Measurement only: nothing is refused or slowed.
 */
object WireSockets9391 {
    class Row { val inBytes = AtomicLong(); val outBytes = AtomicLong(); val sockets = AtomicLong() }
    private val rows = ConcurrentHashMap<String, Row>()
    internal const val LAB_FILE_9391 = "wire_lab_9391.txt"
    @Volatile private var lastLabWriteMs = 0L
    @Volatile private var inLab: Boolean? = null

    private fun row(host: String): Row {
        val key = host.lowercase().removePrefix("www.").ifBlank { "?" }
        return rows[key] ?: if (rows.size < 200) rows.computeIfAbsent(key) { Row() } else rows.computeIfAbsent("other") { Row() }
    }

    /** Pure: the host name a socket connected to ([InetSocketAddress.getHostString] keeps the looked-up name, never a reverse lookup). */
    internal fun hostOf9391(address: SocketAddress?): String = (address as? InetSocketAddress)?.hostString.orEmpty()

    /** A socket that counts its stream bytes under the host it connects to. */
    private class Counted(private val rowName9725: String? = null) : Socket() {
        @Volatile private var r: Row? = null
        override fun connect(endpoint: SocketAddress?, timeout: Int) {
            r = row(rowName9725 ?: hostOf9391(endpoint)).also { it.sockets.incrementAndGet() }
            super.connect(endpoint, timeout)
        }
        override fun getInputStream(): InputStream {
            val inner = super.getInputStream()
            return object : InputStream() {
                override fun read(): Int = inner.read().also { if (it >= 0) r?.inBytes?.incrementAndGet() }
                override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len).also { if (it > 0) r?.inBytes?.addAndGet(it.toLong()) }
                override fun available(): Int = inner.available()
                override fun close() = inner.close()
            }
        }
        override fun getOutputStream(): OutputStream {
            val inner = super.getOutputStream()
            return object : OutputStream() {
                override fun write(b: Int) { inner.write(b); r?.outBytes?.incrementAndGet() }
                override fun write(b: ByteArray, off: Int, len: Int) { inner.write(b, off, len); r?.outBytes?.addAndGet(len.toLong()) }
                override fun flush() = inner.flush()
                override fun close() = inner.close()
            }
        }
        override fun close() { try { super.close() } finally { labWriteSoon9391() } }
    }

    /** The socket factory every OkHttp client of the app takes (SharedHttpClient and the websocket clients). */
    val factory: SocketFactory = object : SocketFactory() {
        override fun createSocket(): Socket = Counted()
        override fun createSocket(host: String?, port: Int): Socket = Counted().apply { connect(InetSocketAddress(host, port)) }
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
            Counted().apply { bind(InetSocketAddress(localHost, localPort)); connect(InetSocketAddress(host, port)) }
        override fun createSocket(host: InetAddress?, port: Int): Socket = Counted().apply { connect(InetSocketAddress(host, port)) }
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
            Counted().apply { bind(InetSocketAddress(localAddress, localPort)); connect(InetSocketAddress(address, port)) }
    }

    /** V5.0.9725 — a factory whose sockets are counted under [name] instead of their host (one host can serve several streams). */
    internal fun named9725(name: String): SocketFactory = object : SocketFactory() {
        override fun createSocket(): Socket = Counted(name)
        override fun createSocket(host: String?, port: Int): Socket = Counted(name).apply { connect(InetSocketAddress(host, port)) }
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
            Counted(name).apply { bind(InetSocketAddress(localHost, localPort)); connect(InetSocketAddress(host, port)) }
        override fun createSocket(host: InetAddress?, port: Int): Socket = Counted(name).apply { connect(InetSocketAddress(host, port)) }
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
            Counted(name).apply { bind(InetSocketAddress(localAddress, localPort)); connect(InetSocketAddress(address, port)) }
    }

    /** V5.0.9725 — the bytes received so far by the sockets counted under [name]. */
    internal fun inBytes9725(name: String): Long = rows[name]?.inBytes?.get() ?: 0L

    private fun labProcess(): Boolean = inLab ?: (try {
        val name = if (android.os.Build.VERSION.SDK_INT >= 28) android.app.Application.getProcessName() else ""
        name.endsWith(com.lifecyclebot.engine.LabProcess8906.PROCESS_SUFFIX_8906)
    } catch (_: Throwable) { false }).also { inLab = it }

    /** In the lab process: its totals to a file at most once a minute (the trading process reads them for the report). */
    private fun labWriteSoon9391() {
        val now = System.currentTimeMillis()
        if (now - lastLabWriteMs < 60_000L || !labProcess()) return
        lastLabWriteMs = now
        try {
            val dir = com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir ?: return
            val (i, o) = totals9391()
            java.io.File(dir, LAB_FILE_9391).writeText("$now $i $o")
        } catch (_: Throwable) {}
    }

    /** V5.0.9392 — the owner's Stop then Start begins the count again (open sockets carry on into fresh rows). */
    internal fun reset9392() { rows.clear() }

    /** (in, out) bytes of every socket this process opened. */
    internal fun totals9391(): Pair<Long, Long> = rows.values.sumOf { it.inBytes.get() } to rows.values.sumOf { it.outBytes.get() }

    /** Pure: the lab file's (writtenAt, in, out), or null. */
    internal fun parseLab9391(text: String): Triple<Long, Long, Long>? = text.trim().split(' ').takeIf { it.size == 3 }?.let { p ->
        val a = p[0].toLongOrNull(); val b = p[1].toLongOrNull(); val c = p[2].toLongOrNull()
        if (a == null || b == null || c == null) null else Triple(a, b, c)
    }

    private fun labTotals(): Triple<Long, Long, Long>? = try {
        com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { java.io.File(it, LAB_FILE_9391) }?.takeIf { it.isFile }?.readText()?.let { parseLab9391(it) }
    } catch (_: Throwable) { null }

    /** For the report, beside netBytes9368: this process's sockets by host, the lab's totals, and what the phone counted beyond both. */
    fun statusLine9391(phoneRxSinceStart: Long, phoneTxSinceStart: Long, uptimeMs: Long): String {
        val (i, o) = totals9391()
        val lab = labTotals()
        val h = uptimeMs.coerceAtLeast(1L) / 3_600_000.0
        fun mb(b: Long) = b / 1_048_576
        val top = rows.entries.sortedByDescending { it.value.inBytes.get() + it.value.outBytes.get() }.take(12).joinToString(" ") { (k, r) ->
            "$k=${mb(r.inBytes.get())}/${mb(r.outBytes.get())}MB/${r.sockets.get()}s" }.ifBlank { "-" }
        val unattributed = if (phoneRxSinceStart >= 0L) phoneRxSinceStart + phoneTxSinceStart - i - o else -1L
        return "wire9391[thisProcess in=${mb(i)}MB out=${mb(o)}MB (${"%.0f".format((i + o) / 1_048_576.0 / h)}MB/h) " +
            "lab=${lab?.let { "${mb(it.second)}/${mb(it.third)}MB lifetime" } ?: "-"} phoneSinceStart=${if (phoneRxSinceStart >= 0L) mb(phoneRxSinceStart + phoneTxSinceStart) else -1}MB " +
            "notOnTheseSockets=${if (unattributed >= 0L) mb(unattributed) else -1}MB top{$top} rule=raw TCP bytes in/out of every socket the app's " +
            "OkHttp clients open, by host (in/out MB, sockets); the phone's count includes the lab process; measurement only]"
    }
}
