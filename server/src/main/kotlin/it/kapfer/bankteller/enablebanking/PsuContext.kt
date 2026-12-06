package it.kapfer.bankteller.enablebanking

import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import java.net.InetAddress

/**
 * Derives the PSU IP address for user-triggered data-plane calls
 * (spec: enable-banking-client — the PSU header set).
 *
 * The engine surfaces the peer address in TWO shapes, neither a priori a
 * literal:
 *
 * - [ApplicationCall.request.origin] is X-Forwarded-For-derived once the
 *   `XForwardedHeaders` plugin is installed: the real client IP exactly
 *   when a reverse proxy fronts the server; NULL on a direct connection
 *   (the self-hosted default: browser → container port mapping).
 * - [io.ktor.server.request.ApplicationRequest.local]'s `remoteHost` is
 *   the SOCKET peer — which Netty surfaces as a reverse-DNS HOSTNAME
 *   (the peer InetAddress's host name: `localhost`, or in the container
 *   the mapped bridge host name), not the literal.
 *
 * Both shapes are handled: a strict literal on either side wins directly
 * (forwarded literal first — proxied deployments keep the real client
 * IP); otherwise the SOCKET-PEER hostname is forward-resolved back to the
 * literal it names (one /etc/hosts round-trip — the same address the peer
 * socket carries). The XFF-derived origin is request-controlled and is
 * accepted ONLY as a literal: a non-literal forwarded value is skipped,
 * never DNS-resolved (no request-triggered lookups, and a spoofed
 * forwarded hostname can never become the Psu-Ip-Address sent to EB).
 * [PsuHeaders] sanitizes every candidate — the header is only ever sent as
 * a strict IP literal.
 *
 * Without the resolution step, every direct-connection run derived null
 * → the `Psu-Ip-Address` header was omitted entirely → Enable Banking
 * answered 422 "PSU header psu-ip-address is not provided" for the
 * ASPSPs that enforce it (observed: Handelsbanken and Swedbank fail every
 * run while every other ASPSP tolerates the omission — one run shares
 * one PSU header set across all sessions, so the split is per-ASPSP
 * enforcement, not per-connection).
 */
fun ApplicationCall.derivePsuIpAddress(): String? = derivePsuIpAddress(
    originRemoteHost = request.origin.remoteHost,
    localRemoteHost = request.local.remoteHost,
)

/**
 * The derivation matrix: forwarded literal → socket-peer literal →
 * forward-resolved socket-peer host → omitted (null — never a hostname or
 * garbage: EB 422s on non-literals).
 *
 * The forward-resolve step applies ONLY to the server-controlled socket peer
 * ([localRemoteHost]). The XFF-derived [originRemoteHost] is request-controlled:
 * it is accepted only when it is already a strict IP literal, and a non-literal
 * is skipped (falling through to the next rung) rather than resolved.
 *
 * [resolveHost] resolves a hostname to an address literal; the default
 * performs a real lookup (local /etc/hosts names resolve without network
 * — `localhost`, the container's bridge host name); tests inject a fake.
 */
fun derivePsuIpAddress(
    originRemoteHost: String?,
    localRemoteHost: String?,
    resolveHost: (String) -> String? = ::defaultResolveHost,
): String? {
    // Forwarded (XFF-derived) values are request-controlled: accepted only as
    // literals, never resolved.
    PsuHeaders.sanitizeIpAddress(originRemoteHost)?.let { return it }
    PsuHeaders.sanitizeIpAddress(localRemoteHost)?.let { return it }
    // Only the server-controlled socket peer is forward-resolved.
    val socketHost = localRemoteHost?.trim()?.takeIf { it.isNotEmpty() }
    if (socketHost != null) {
        PsuHeaders.sanitizeIpAddress(resolveHost(socketHost))?.let { return it }
    }
    return null
}

private fun defaultResolveHost(host: String): String? = try {
    // getAllByName, not getByName: the first address that sanitizes to a
    // usable literal is taken (a dual-stack host maps to both families).
    InetAddress.getAllByName(host).firstNotNullOfOrNull { address ->
        address.hostAddress?.takeIf { literal ->
            PsuHeaders.sanitizeIpAddress(literal) != null
        }
    }
} catch (_: Exception) {
    null // unresolvable — the header is omitted, never guessed
}
