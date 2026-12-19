package com.khaas.player.data

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

const val UA = "Khaas/1.0 (Android music player)"
private const val MAX_TEXT_BYTES = 2 * 1024 * 1024
private const val MAX_ART_BYTES = 8 * 1024 * 1024

/** Resolve every redirect target and refuse local/private destinations (provider URLs are untrusted input). */
private object PublicInternetDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val host = hostname.trimEnd('.').lowercase()
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal"))
            throw UnknownHostException("local network hosts are not allowed")
        val addresses = Dns.SYSTEM.lookup(hostname)
        if (addresses.isEmpty() || addresses.any { !isPublicAddress(it) })
            throw UnknownHostException("private or reserved network address is not allowed")
        return addresses
    }

    private fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress) return false
        val b = address.address
        if (address is Inet4Address) {
            val a = b[0].toInt() and 255; val c = b[1].toInt() and 255
            if (a == 0 || a == 10 || a == 127 || a >= 224) return false
            if (a == 100 && c in 64..127) return false       // carrier-grade NAT
            if (a == 169 && c == 254) return false
            if (a == 172 && c in 16..31) return false
            if (a == 192 && (c == 0 || c == 168)) return false
            if (a == 192 && c == 88 && (b[2].toInt() and 255) == 99) return false // deprecated 6to4 relay anycast
            if (a == 198 && c in 18..19) return false // benchmarking
            if (a == 198 && c == 51) return false // documentation range 198.51.100.0/24
            if (a == 203 && c == 0 && (b[2].toInt() and 255) == 113) return false // documentation range 203.0.113.0/24
            return true
        }
        if (address is Inet6Address) {
            // IPv4-mapped IPv6 and NAT64-style addresses can otherwise hide private IPv4 destinations.
            val mappedV4 = b.size == 16 && b.take(10).all { it == 0.toByte() } &&
                b[10] == 0xFF.toByte() && b[11] == 0xFF.toByte()
            if (mappedV4) return isPublicAddress(InetAddress.getByAddress(b.copyOfRange(12, 16)))
            // Only global-unicast 2000::/3 is accepted. This excludes ULA, link-local, documentation,
            // benchmarking, and special-purpose IPv6 ranges rather than trying to maintain a deny-list.
            val first = b[0].toInt() and 255
            if ((first and 0xE0) != 0x20) return false
            if ((b[0].toInt() and 255) == 0x20 && (b[1].toInt() and 255) == 0x01 &&
                (b[2].toInt() and 255) == 0x0D && (b[3].toInt() and 255) == 0xB8) return false
        }
        return true
    }
}

/** One connection pool/dispatcher for all network features. Long jobs derive a client with newBuilder(). */
object AppHttp {
    /** Offline mode (Settings > Privacy): while true, nothing at all leaves the phone. Set from the saved setting at app start. */
    @Volatile var offline: Boolean = false

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (offline) throw IOException("Offline mode is on: Khaas is not using the internet")
                chain.proceed(chain.request())
            }
            .dns(PublicInternetDns)
            .retryOnConnectionFailure(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followSslRedirects(false)
            .addNetworkInterceptor { chain ->
                if (!chain.request().url.isHttps) throw IOException("Khaas only connects to HTTPS endpoints")
                chain.proceed(chain.request())
            }
            .build()
    }
}

private fun isHttps(url: String): Boolean = url.startsWith("https://", ignoreCase = true)

/** Read at most [maxBytes]; unknown Content-Length is still capped while streaming. */
private fun ResponseBody.readBounded(maxBytes: Int): ByteArray? {
    if (maxBytes <= 0) return null
    val known = contentLength()
    if (known > maxBytes.toLong()) return null
    val out = ByteArrayOutputStream(minOf(if (known > 0) known.toInt() else 8192, maxBytes))
    val input = byteStream()
    val buf = ByteArray(8192)
    var total = 0
    while (true) {
        val n = input.read(buf, 0, minOf(buf.size, maxBytes - total + 1))
        if (n < 0) break
        if (n == 0) continue
        total += n
        if (total > maxBytes) return null
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

fun audioUri(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

fun OkHttpClient.fetchStringOrNull(url: String, headers: Map<String, String> = emptyMap()): String? {
    if (!isHttps(url)) return null
    val b = Request.Builder().url(url).header("User-Agent", UA)
    headers.forEach { (k, v) -> b.header(k, v) }
    newCall(b.build()).execute().use { r ->
        if (!r.isSuccessful || !r.request.url.isHttps) return null
        val body = r.body ?: return null
        val bytes = body.readBounded(MAX_TEXT_BYTES) ?: return null
        return bytes.toString(body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8)
    }
}

/** POST as a normal web form (long texts do not fit in a URL). */
fun OkHttpClient.postFormOrNull(url: String, fields: Map<String, String>, headers: Map<String, String> = emptyMap()): String? {
    if (!isHttps(url)) return null
    val form = okhttp3.FormBody.Builder().also { fb -> fields.forEach { (k, v) -> fb.add(k, v) } }.build()
    val b = Request.Builder().url(url).header("User-Agent", UA).post(form)
    headers.forEach { (k, v) -> b.header(k, v) }
    newCall(b.build()).execute().use { r ->
        if (!r.isSuccessful || !r.request.url.isHttps) return null
        val body = r.body ?: return null
        val bytes = body.readBounded(MAX_TEXT_BYTES) ?: return null
        return bytes.toString(body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8)
    }
}

fun OkHttpClient.fetchBytesOrNull(url: String, maxBytes: Int = MAX_ART_BYTES): ByteArray? {
    if (!isHttps(url)) return null
    val b = Request.Builder().url(url).header("User-Agent", UA)
    newCall(b.build()).execute().use { r ->
        if (!r.isSuccessful || !r.request.url.isHttps) return null
        return r.body?.readBounded(maxBytes)
    }
}

/** Cleans tag text so online searches actually match. */
object Clean {
    fun unknown(s: String) = s.isBlank() || s == "<unknown>" || s.equals("Unknown artist", true) || s.equals("Unknown album", true)
    // (?<!\s) keeps long blank runs linear; titles past 1000 characters are not real titles and are cut before matching.
    fun title(t: String): String = t.take(1000)
        .replace(Regex("""(?<!\s)\s*[(\[][^)\]]*(feat|ft\.|remaster|live|version|edit|remix|official|lyric|video|audio|bonus|\bfrom\b|soundtrack|\bost\b|motion picture|\bfilm\b|\bmovie\b)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""(?<!\s)\s+-\s+(\d{4} )?(remaster(ed)?|live|remix|radio edit|from\b|original motion picture).*$""", RegexOption.IGNORE_CASE), "")
        .trim()
    fun allArtists(a: String): List<String> {
        if (unknown(a)) return emptyList()
        return a.split(",", ";", "&", " feat.", " ft.", " feat ", " x ", "/", " and ")
            .map { it.trim() }.filter { it.isNotEmpty() && !unknown(it) }.distinct()
    }
    fun artist(a: String): String {
        if (unknown(a)) return ""
        return a.split(",", ";", "&", " feat.", " ft.", " feat ", " x ", "/").first().trim()
    }
}
