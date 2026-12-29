package dev.bookkeeper.android.core.network

import dev.bookkeeper.android.core.storage.ServerConfigStore
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val LOCAL_DOMAIN_SUFFIXES = listOf(
    ".local",
    ".lan",
    ".home",
    ".home.arpa",
    ".localdomain",
    ".internal",
    ".intranet",
    ".corp",
    ".priv",
)

/**
 * Returns true if [rawUrl] points to a host that is typically on the user's local network
 * (private/link-local IPv4/IPv6 addresses, mDNS `.local` / LAN domain suffixes, or single-label
 * hostnames) and therefore requires `android.permission.ACCESS_LOCAL_NETWORK` on Android 17+.
 */
fun isLocalNetworkUrl(rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return false
    val candidate = if (trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    ) {
        trimmed
    } else {
        ServerConfigStore.normalizeServerUrl(trimmed)
    }
    val host = candidate.toHttpUrlOrNull()?.host ?: return false
    return isLocalNetworkHost(host)
}

fun isLocalNetworkHost(rawHost: String): Boolean {
    val host = rawHost.trim().trimStart('[').trimEnd(']').lowercase()
    if (host.isEmpty()) return false

    // Loopback does not require local network permission.
    if (host == "localhost" || host == "::1") return false

    parseIpv4(host)?.let { octets ->
        val a = octets[0]
        val b = octets[1]
        return when {
            a == 127 -> false // Loopback 127.0.0.0/8
            a == 10 -> true // RFC 1918 10.0.0.0/8
            a == 172 && b in 16..31 -> true // RFC 1918 172.16.0.0/12
            a == 192 && b == 168 -> true // RFC 1918 192.168.0.0/16
            a == 169 && b == 254 -> true // Link-local 169.254.0.0/16
            a == 100 && b in 64..127 -> true // Shared address space / CGNAT 100.64.0.0/10
            else -> false
        }
    }

    if (host.contains(':')) {
        val withoutZone = host.substringBefore('%')
        val firstHextet = withoutZone.substringBefore(':').toIntOrNull(16) ?: return false
        return when {
            // Unique Local Address (fc00::/7)
            (firstHextet and 0xfe00) == 0xfc00 -> true
            // Link-Local (fe80::/10)
            (firstHextet and 0xffc0) == 0xfe80 -> true
            else -> false
        }
    }

    if (LOCAL_DOMAIN_SUFFIXES.any { host.endsWith(it) }) return true

    // Single-label hostname (e.g. "http://bookkeeper:8080" or "http://proxmox-books")
    if (!host.contains('.')) return true

    return false
}

private fun parseIpv4(host: String): IntArray? {
    val parts = host.split('.')
    if (parts.size != 4) return null
    val octets = IntArray(4)
    for (i in 0 until 4) {
        val part = parts[i]
        if (part.isEmpty() || part.length > 3) return null
        val value = part.toIntOrNull() ?: return null
        if (value !in 0..255) return null
        octets[i] = value
    }
    return octets
}
