package it.kapfer.bankteller.enablebanking

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * PsuHeaders.sanitizeIpAddress — EB rejects the Psu-Ip-Address header with
 * 422 unless it is a valid IPv4/IPv6 literal. Behind container port mappings
 * the engine's remote host can surface as a non-literal; anything that is
 * not a plain IP literal must be dropped (header omitted) rather than sent.
 */
class PsuHeadersTest {

    @Test
    fun `accepts plain IPv4 literals`() {
        assertEquals("192.168.1.10", PsuHeaders.sanitizeIpAddress("192.168.1.10"))
        assertEquals("0.0.0.0", PsuHeaders.sanitizeIpAddress("0.0.0.0"))
        assertEquals("255.255.255.255", PsuHeaders.sanitizeIpAddress("255.255.255.255"))
    }

    @Test
    fun `rejects out-of-range IPv4 octets`() {
        assertNull(PsuHeaders.sanitizeIpAddress("256.1.1.1"))
        assertNull(PsuHeaders.sanitizeIpAddress("1.2.3.999"))
    }

    @Test
    fun `accepts plain IPv6 literals`() {
        assertEquals("::1", PsuHeaders.sanitizeIpAddress("::1"))
        assertEquals("2001:db8::1", PsuHeaders.sanitizeIpAddress("2001:db8::1"))
        assertEquals("fe80::a", PsuHeaders.sanitizeIpAddress("fe80::a"))
    }

    @Test
    fun `strips bracketed IPv6 form`() {
        assertEquals("::1", PsuHeaders.sanitizeIpAddress("[::1]"))
    }

    @Test
    fun `rejects hostnames and garbage`() {
        assertNull(PsuHeaders.sanitizeIpAddress("localhost"))
        assertNull(PsuHeaders.sanitizeIpAddress("example.com"))
        assertNull(PsuHeaders.sanitizeIpAddress(""))
        assertNull(PsuHeaders.sanitizeIpAddress(null))
        assertNull(PsuHeaders.sanitizeIpAddress("   "))
    }

    @Test
    fun `rejects zone-scoped IPv6`() {
        // fe80::1%eth0 — a zone id is not a valid remote literal for EB
        assertNull(PsuHeaders.sanitizeIpAddress("fe80::1%eth0"))
    }

    @Test
    fun `normalizes IPv4-mapped IPv6 to the embedded IPv4 literal`() {
        // Container bridge port forwarding (podman/Docker) intermittently
        // surfaces the peer in the mapped form, keyed by which socket
        // family the connection landed on. The embedded IPv4 is the same
        // address — normalizing it keeps the Psu-Ip-Address header present
        // (rejecting it made some initial imports fail with EB 422
        // "psu-ip-address is not provided" while others succeeded).
        assertEquals("127.0.0.1", PsuHeaders.sanitizeIpAddress("::ffff:127.0.0.1"))
        assertEquals("172.17.0.1", PsuHeaders.sanitizeIpAddress("::ffff:172.17.0.1"))
        assertEquals("192.168.1.10", PsuHeaders.sanitizeIpAddress("::ffff:192.168.1.10"))
    }

    @Test
    fun `still rejects malformed mapped forms`() {
        // Only the exact ::ffff:<dotted-quad> form is mapped; anything else
        // with dots in it stays invalid IPv6 and is rejected.
        assertNull(PsuHeaders.sanitizeIpAddress("::ffff:999.1.1.1"))
        assertNull(PsuHeaders.sanitizeIpAddress("::ffff:not.an.ip"))
        assertNull(PsuHeaders.sanitizeIpAddress("1::ffff:127.0.0.1"))
        assertNull(PsuHeaders.sanitizeIpAddress("::ffff:"))
    }
}
