package it.kapfer.bankteller.enablebanking

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.server.application.install
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.response.respondText
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [derivePsuIpAddress] — the PSU header derivation's forwarded-vs-socket
 * contract (PSU_HEADER_NOT_PROVIDED regression, observed live: Handelsbanken
 * and Swedbank answer EB 422 when the Psu-Ip-Address header is omitted, and
 * the header was omitted on EVERY direct-connection run because
 * `request.origin.remoteHost` is X-Forwarded-For-derived once the
 * XForwardedHeaders plugin is installed — a direct browser→container
 * connection sends no XFF and reads null).
 *
 * The pure matrix is tested hermetically (the in-process test engine has no
 * real socket: `local.remoteHost` surfaces as "localhost", a hostname the
 * sanitizer correctly rejects — production Netty connections surface the
 * true socket peer, e.g. the container bridge address); the XFF-proxied
 * path is pinned end-to-end through the installed plugin.
 */
class PsuContextTest {

    // ---------------------------------------------------------------
    // Pure derivation matrix
    // ---------------------------------------------------------------

    @Test
    fun `direct connection derives the socket peer when origin is null`() {
        // THE regression: origin (XFF-derived) reads null on a direct
        // connection; the socket peer must serve or the header is omitted
        // and the enforcing ASPSPs fail every run.
        assertEquals(
            "10.89.0.2",
            derivePsuIpAddress(originRemoteHost = null, localRemoteHost = "10.89.0.2"),
        )
    }

    @Test
    fun `origin hostname falls back to a literal socket peer`() {
        assertEquals(
            "127.0.0.1",
            derivePsuIpAddress(originRemoteHost = "localhost", localRemoteHost = "127.0.0.1"),
        )
    }

    @Test
    fun `mapped IPv6 socket peer normalizes to its IPv4 literal`() {
        assertEquals(
            "127.0.0.1",
            derivePsuIpAddress(originRemoteHost = null, localRemoteHost = "::ffff:127.0.0.1"),
        )
    }

    @Test
    fun `forwarded literal wins over the socket peer`() {
        assertEquals(
            "203.0.113.7",
            derivePsuIpAddress(originRemoteHost = "203.0.113.7", localRemoteHost = "10.89.0.2"),
        )
    }

    @Test
    fun `garbage forwarded value falls back to the socket peer`() {
        assertEquals(
            "10.89.0.2",
            derivePsuIpAddress(originRemoteHost = "not-an-ip.example.com", localRemoteHost = "10.89.0.2"),
        )
    }

    @Test
    fun `non-literal forwarded value is never DNS-resolved and falls through to the socket peer`() {
        // The XFF-derived origin is request-controlled: a hostname there must
        // not trigger a lookup (it could resolve to an attacker-chosen
        // address that then rides EB as Psu-Ip-Address). The literal socket
        // peer wins instead.
        val resolved = mutableListOf<String>()
        val result = derivePsuIpAddress(
            originRemoteHost = "attacker.example.com",
            localRemoteHost = "10.89.0.2",
            resolveHost = { host -> resolved += host; "6.6.6.6" },
        )
        assertEquals("10.89.0.2", result, "socket-peer literal must win over the unresolved forwarded hostname")
        assertEquals(emptyList(), resolved, "a request-controlled XFF hostname must NEVER trigger DNS resolution")
    }

    @Test
    fun `forwarded hostname is skipped while only the socket hostname resolves`() {
        val resolved = mutableListOf<String>()
        val result = derivePsuIpAddress(
            originRemoteHost = "attacker.example.com",
            localRemoteHost = "4a4c1c313590",
            resolveHost = { host -> resolved += host; if (host == "4a4c1c313590") "10.89.0.2" else "6.6.6.6" },
        )
        assertEquals("10.89.0.2", result, "only the socket-peer hostname may be resolved")
        assertEquals(listOf("4a4c1c313590"), resolved, "the resolver must see only the server-controlled socket peer")
    }

    @Test
    fun `both sides garbage omits the header, never sends garbage`() {
        // Hermetic resolver: nothing resolves.
        assertNull(derivePsuIpAddress("example.com", "localhost", resolveHost = { null }))
        assertNull(derivePsuIpAddress(originRemoteHost = null, localRemoteHost = null))
    }

    @Test
    fun `socket-peer hostname forward-resolves to its literal`() {
        // THE production regression: Netty surfaces the socket peer as a
        // reverse-DNS HOSTNAME (localhost, or the container's bridge host
        // name). Forward-resolving it recovers the literal the peer socket
        // carries (a local /etc/hosts round-trip — no network).
        assertEquals(
            // /etc/hosts ordering varies by host (IPv4- vs IPv6-first) —
            // the same loopback-literal tolerance the engine end-to-end
            // test below pins.
            true,
            derivePsuIpAddress(null, "localhost") in setOf("127.0.0.1", "::1"),
        )
        // The same contract with an injected resolver, for machines whose
        // /etc/hosts differ:
        assertEquals(
            "10.89.0.2",
            derivePsuIpAddress(null, "4a4c1c313590", resolveHost = { host ->
                if (host == "4a4c1c313590") "10.89.0.2" else null
            }),
        )
    }

    @Test
    fun `unresolvable hostnames omit the header`() {
        assertNull(derivePsuIpAddress("not-a-host.invalid", "also.invalid", resolveHost = { null }))
    }

    // ---------------------------------------------------------------
    // End-to-end: the XFF-proxied path through the installed plugin
    // ---------------------------------------------------------------

    @Test
    fun `proxied connection derives the forwarded client IP`() = testApplication {
        application {
            install(XForwardedHeaders)
            routing {
                get("/probe") {
                    call.respondText(call.derivePsuIpAddress() ?: "null")
                }
            }
        }
        val body = client.get("/probe") {
            header("X-Forwarded-For", "203.0.113.7")
        }.bodyAsText()
        assertEquals("203.0.113.7", body)
    }

    @Test
    fun `engine hostname peer resolves to a literal`() = testApplication {
        // The in-process engine's socket peer is "localhost" (Netty's
        // reverse-DNS shape) — the resolution step turns it back into its
        // literal, so a DIRECT connection derives a sendable IP instead
        // of omitting the header. This pins the whole fallback chain
        // end-to-end: hostname peer → forward resolution → literal.
        application {
            install(XForwardedHeaders)
            routing {
                get("/probe") {
                    call.respondText(call.derivePsuIpAddress() ?: "omitted")
                }
            }
        }
        val body = client.get("/probe").bodyAsText()
        assertTrue(body != "omitted", "engine peer must resolve, got omitted")
        assertTrue(
            body == "127.0.0.1" || body == "::1",
            "engine peer must resolve to the loopback literal, got: $body",
        )
    }
}
