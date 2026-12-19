package app.sonata.n4ta.link

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

/**
 * The smallest HTTP/1.1 server that does the job: one request per connection, request bodies
 * up to 64 KB, responses either from memory or streamed (with byte ranges, so the desktop can
 * resume downloads and seek while streaming). Runs on a few daemon threads.
 */
class MiniHttp(private val handler: (Req) -> Resp) {
    class Req(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        /** lower-case names */
        val headers: Map<String, String>,
        val body: ByteArray,
        val remote: InetAddress?,
    ) {
        fun header(name: String) = headers[name.lowercase()]
    }

    class Resp(
        val status: Int,
        val type: String = "application/json; charset=utf-8",
        val body: ByteArray? = null,
        /** streamed body: total length and a writer */
        val length: Long = body?.size?.toLong() ?: 0L,
        val writer: ((OutputStream) -> Unit)? = null,
        val headers: Map<String, String> = emptyMap(),
    ) {
        companion object {
            fun json(text: String, status: Int = 200) = Resp(status, body = text.toByteArray())
            fun text(text: String, status: Int) = Resp(status, "text/plain; charset=utf-8", text.toByteArray())
        }
    }

    @Volatile
    private var server: ServerSocket? = null
    private val count = AtomicInteger()
    private val pool = Executors.newFixedThreadPool(16, ThreadFactory { r ->
        Thread(r, "sonata-link-${count.incrementAndGet()}").apply { isDaemon = true }
    })

    val port: Int get() = server?.localPort ?: -1
    val running: Boolean get() = server?.isClosed == false

    /** Binds to the first free port from [preferred] on; returns it. */
    fun start(preferred: Int): Int {
        stop()
        var last: Exception? = null
        for (p in preferred until preferred + 12) {
            try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(p), 32)
                server = s
                Thread({ acceptLoop(s) }, "sonata-link-accept").apply { isDaemon = true }.start()
                return p
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IllegalStateException("no port")
    }

    fun stop() {
        try { server?.close() } catch (_: Exception) {}
        server = null
    }

    private fun acceptLoop(s: ServerSocket) {
        while (!s.isClosed) {
            val c = try { s.accept() } catch (_: Exception) { break }
            try {
                pool.execute { serve(c) }
            } catch (_: Exception) {
                try { c.close() } catch (_: Exception) {}
            }
        }
    }

    private fun serve(c: Socket) {
        c.use { sock ->
            try {
                sock.soTimeout = 30_000
                sock.tcpNoDelay = true
                val input = BufferedInputStream(sock.getInputStream(), 16 * 1024)
                val req = read(input, sock.inetAddress) ?: return
                val resp = try {
                    handler(req)
                } catch (e: Exception) {
                    Resp.text("error: ${e.javaClass.simpleName}", 500)
                }
                write(sock.getOutputStream(), req, resp)
            } catch (_: SocketException) {
                // the other side went away (closed a stream, seeked): nothing to do
            } catch (_: Exception) {
            }
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
            if (sb.length > 8192) return null
        }
        return sb.toString()
    }

    private fun read(input: InputStream, remote: InetAddress?): Req? {
        val line = readLine(input) ?: return null
        val parts = line.split(' ')
        if (parts.size < 2) return null
        val headers = HashMap<String, String>()
        while (true) {
            val h = readLine(input) ?: break
            if (h.isEmpty()) break
            val i = h.indexOf(':')
            if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
            if (headers.size > 64) return null
        }
        val len = headers["content-length"]?.toIntOrNull() ?: 0
        if (len > 64 * 1024) return null
        val body = ByteArray(len.coerceAtLeast(0))
        var off = 0
        while (off < body.size) {
            val n = input.read(body, off, body.size - off)
            if (n < 0) break
            off += n
        }
        val target = parts[1]
        val q = target.indexOf('?')
        val rawPath = if (q >= 0) target.substring(0, q) else target
        val query = HashMap<String, String>()
        if (q >= 0) {
            for (kv in target.substring(q + 1).split('&')) {
                if (kv.isEmpty()) continue
                val e = kv.indexOf('=')
                val k = if (e >= 0) kv.substring(0, e) else kv
                val v = if (e >= 0) kv.substring(e + 1) else ""
                query[decode(k)] = decode(v)
            }
        }
        return Req(parts[0].uppercase(), decode(rawPath), query, headers, body, remote)
    }

    private fun decode(s: String) = try { URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { s }

    private fun reason(code: Int) = when (code) {
        200 -> "OK"; 204 -> "No Content"; 206 -> "Partial Content"; 304 -> "Not Modified"
        400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 404 -> "Not Found"
        405 -> "Method Not Allowed"; 416 -> "Range Not Satisfiable"; 429 -> "Too Many Requests"
        else -> if (code >= 500) "Server Error" else "OK"
    }

    private fun write(out0: OutputStream, req: Req, r: Resp) {
        val out = java.io.BufferedOutputStream(out0, 64 * 1024)
        val head = ByteArrayOutputStream()
        fun h(s: String) = head.write((s + "\r\n").toByteArray())
        h("HTTP/1.1 ${r.status} ${reason(r.status)}")
        h("Content-Type: ${r.type}")
        h("Content-Length: ${r.length}")
        h("Connection: close")
        h("Cache-Control: no-store")
        h("X-Content-Type-Options: nosniff")
        r.headers.forEach { (k, v) -> h("$k: $v") }
        h("")
        out.write(head.toByteArray())
        if (req.method != "HEAD") {
            when {
                r.body != null -> out.write(r.body)
                r.writer != null -> r.writer.invoke(out)
            }
        }
        out.flush()
    }
}
