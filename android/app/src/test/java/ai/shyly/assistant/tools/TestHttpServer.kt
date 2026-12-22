package ai.shyly.assistant.tools

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Minimal real HTTP/1.1 server for local transport tests.
 *
 * Android JVM unit tests compile against android.jar, which does not expose
 * JDK-only `com.sun.net.httpserver` classes. This helper uses plain java.net
 * sockets, binds an ephemeral loopback port, and closes each connection after
 * a single Content-Length response.
 */
internal class TestHttpServer(
    private val handler: (TestHttpRequest) -> TestHttpResponse,
) : AutoCloseable {
    private val serverSocket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    private val running = AtomicBoolean(true)
    private val failure = AtomicReference<Throwable?>(null)
    private val pool = Executors.newCachedThreadPool()
    private val clients = CopyOnWriteArrayList<Socket>()

    val port: Int get() = serverSocket.localPort

    init {
        pool.execute {
            while (running.get()) {
                try {
                    val socket = serverSocket.accept()
                    clients.add(socket)
                    pool.execute { serve(socket) }
                } catch (error: Throwable) {
                    if (running.get()) failure.compareAndSet(null, error)
                    break
                }
            }
        }
    }

    private fun serve(socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = 5_000
                val input = BufferedInputStream(client.getInputStream())
                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val headers = LinkedHashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: return
                    if (line.isEmpty()) break
                    val separator = line.indexOf(':')
                    if (separator > 0) {
                        headers[line.substring(0, separator).trim().lowercase()] =
                            line.substring(separator + 1).trim()
                    }
                }
                val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                val body = if (contentLength > 0) readFully(input, contentLength) else ByteArray(0)
                val response = try {
                    handler(TestHttpRequest(parts[0], parts[1], headers, body))
                } catch (error: Throwable) {
                    failure.compareAndSet(null, error)
                    TestHttpResponse(500, emptyMap(), "test-handler-failure".toByteArray())
                }
                val reason = when (response.status) {
                    200 -> "OK"
                    401 -> "Unauthorized"
                    404 -> "Not Found"
                    500 -> "Internal Server Error"
                    else -> "Status"
                }
                val output = buildString {
                    append("HTTP/1.1 ${response.status} $reason\r\n")
                    response.headers.forEach { (name, value) -> append("$name: $value\r\n") }
                    append("Content-Length: ${response.body.size}\r\n")
                    append("Connection: close\r\n\r\n")
                }
                val stream = client.getOutputStream()
                stream.write(output.toByteArray(Charsets.UTF_8))
                stream.write(response.body)
                stream.flush()
            } catch (error: Throwable) {
                // Client-side timeouts during teardown are expected and not test failures.
                if (running.get()) failure.compareAndSet(null, error)
            }
        }
    }

    override fun close() {
        running.set(false)
        try {
            serverSocket.close()
        } catch (_: Throwable) {
        }
        clients.forEach { socket ->
            try {
                socket.close()
            } catch (_: Throwable) {
            }
        }
        pool.shutdownNow()
        failure.get()?.let { throw it }
    }

    private fun readLine(input: InputStream): String? {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte == -1) return if (buffer.size() == 0) null else buffer.toString(Charsets.UTF_8.name())
            if (byte == '\n'.code) {
                val bytes = buffer.toByteArray()
                val length = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                return String(bytes, 0, length, Charsets.UTF_8)
            }
            buffer.write(byte)
        }
    }

    private fun readFully(input: InputStream, length: Int): ByteArray {
        val bytes = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(bytes, offset, length - offset)
            if (read == -1) break
            offset += read
        }
        return if (offset == length) bytes else bytes.copyOf(offset)
    }
}

internal data class TestHttpRequest(
    val method: String,
    val path: String,
    val headers: Map<String, String>,
    val body: ByteArray,
) {
    val bodyText: String get() = body.toString(Charsets.UTF_8)
}

internal data class TestHttpResponse(
    val status: Int,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray = ByteArray(0),
)
