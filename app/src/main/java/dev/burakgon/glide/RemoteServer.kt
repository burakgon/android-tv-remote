package dev.burakgon.glide

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.InetAddress
import kotlin.time.Duration.Companion.seconds

const val PORT = 8765

class RemoteServer(private val service: RemoteService) {
    private val engine = embeddedServer(CIO, host = "0.0.0.0", port = PORT) {
        install(WebSockets) {
            pingPeriod = 5.seconds
            timeout = 8.seconds
            maxFrameSize = 32_768
        }
        routing {
            val files = mapOf(
                "/" to "index.html", "/remote.css" to "remote.css",
                "/remote.js" to "remote.js", "/gestures.js" to "gestures.js",
                "/icon.svg" to "icon.svg"
            )
            for ((route, asset) in files) {
                get(route) {
                    if (!call.localClient()) return@get call.respond(HttpStatusCode.Forbidden)
                    call.response.header("Cache-Control", "no-store")
                    call.response.header("X-Content-Type-Options", "nosniff")
                    call.response.header("Referrer-Policy", "no-referrer")
                    call.response.header("Content-Security-Policy",
                        "default-src 'self'; connect-src 'self' ws://${call.request.headers[HttpHeaders.Host]}; " +
                            "frame-ancestors 'none'; object-src 'none'; base-uri 'none'; form-action 'none'")
                    val type = when (asset.substringAfterLast('.')) {
                        "js" -> ContentType.Application.JavaScript
                        "css" -> ContentType.Text.CSS
                        "svg" -> ContentType.Image.SVG
                        else -> ContentType.Text.Html
                    }
                    call.respondBytes(service.assets.open(asset).use { it.readBytes() }, type)
                }
            }
            webSocket("/control") {
                // Any device on the network may connect. This keeps out other websites
                // that a browser on the network has open.
                val host = call.request.headers[HttpHeaders.Host]
                if (!call.localClient() || call.request.headers[HttpHeaders.Origin] != "http://$host") {
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Origin rejected"))
                    return@webSocket
                }
                val session = this
                try {
                    // Stay on the main thread, so that everything received while it was busy is
                    // handled at once. Switching to it for each message allows one per frame,
                    // and a phone sends more than that.
                    withContext(Dispatchers.Main) {
                        service.join(session)
                        for (frame in incoming) {
                            if (frame !is Frame.Text) break
                            val message = runCatching { JSONObject(frame.readText()) }.getOrNull() ?: break
                            service.handle(session, message)
                        }
                    }
                } finally {
                    withContext(NonCancellable + Dispatchers.Main) { service.leave(session) }
                }
            }
        }
    }

    private fun ApplicationCall.localClient(): Boolean {
        val host = request.headers[HttpHeaders.Host] ?: return false
        if (!host.matches(Regex("""(?:[0-9.]+|localhost)(?::[0-9]{1,5})?"""))) return false
        val address = InetAddress.getByName(request.local.remoteAddress)
        return address.isSiteLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress
    }

    fun start() = engine.start(wait = false)
    fun stop() = engine.stop(50, 500)
}
