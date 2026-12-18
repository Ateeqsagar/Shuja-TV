package com.nova.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One way to play a trailer: a video link (plus a separate audio link when the video has no sound) and the User-Agent its server expects. */
class StreamOption(val label: String, val video: String, val audio: String?, val ua: String)

/** What a stream look-up found. options is empty when nothing could be found; note then says why (shown on screen for troubleshooting). */
class StreamResult(val options: List<StreamOption>, val note: String)

/**
 * Turns a YouTube video id into links the app's own video player can play, so trailers do not need the
 * YouTube app or an embedded web page (which many TVs refuse to play). Uses the same requests the YouTube
 * apps for Quest and iPhone make; if both are refused, a few public Piped servers are asked.
 */
object YtStream {
    private class Client(val name: String, val id: String, val version: String, val ua: String, val extra: Map<String, Any>)

    private val VR = Client(
        "VR", "28", "1.65.10",
        "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
        mapOf("clientName" to "ANDROID_VR", "deviceMake" to "Oculus", "deviceModel" to "Quest 3", "osName" to "Android", "osVersion" to "12L", "androidSdkVersion" to 32)
    )
    private val IOS = Client(
        "iOS", "5", "20.10.4",
        "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
        mapOf("clientName" to "IOS", "deviceMake" to "Apple", "deviceModel" to "iPhone16,2", "osName" to "iPhone", "osVersion" to "18.3.2.22D82")
    )
    private val PIPED = listOf("https://pipedapi.kavin.rocks", "https://api.piped.private.coffee", "https://pipedapi.adminforge.de")
    private const val PIPED_UA = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/120 Safari/537.36"

    suspend fun resolve(id: String): StreamResult = withContext(Dispatchers.IO) {
        val (a, b) = coroutineScope {
            val x = async { ask(VR, id) }
            val y = async { ask(IOS, id) }
            Pair(x.await(), y.await())
        }
        val all = a.first + b.first
        if (all.isNotEmpty()) return@withContext StreamResult(all, "")
        val p = piped(id)
        if (p.isNotEmpty()) return@withContext StreamResult(p, "")
        StreamResult(emptyList(), listOf(a.second, b.second, "Piped: no answer").filter { it.isNotBlank() }.joinToString("   "))
    }

    private fun ask(c: Client, id: String): Pair<List<StreamOption>, String> {
        return try {
            val j = post(c, id)
            val opts = options(c, j)
            if (opts.isNotEmpty()) {
                Pair(opts, "")
            } else {
                val ps = j.optJSONObject("playabilityStatus")
                val why = ps?.optString("reason").orEmpty().take(60)
                Pair(emptyList(), c.name + ": " + (ps?.optString("status").orEmpty().ifBlank { "no formats" }) + (if (why.isNotBlank()) " ($why)" else ""))
            }
        } catch (e: Exception) {
            Pair(emptyList(), c.name + ": " + (e.message ?: e.javaClass.simpleName).take(60))
        }
    }

    private fun post(c: Client, id: String): JSONObject {
        val client = JSONObject().put("clientVersion", c.version).put("hl", "en").put("gl", "US")
        for ((k, v) in c.extra) client.put(k, v)
        val body = JSONObject()
            .put("context", JSONObject().put("client", client))
            .put("videoId", id)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)
            .toString()
        val conn = URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 8000
            conn.readTimeout = 12000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("User-Agent", c.ua)
            conn.setRequestProperty("X-YouTube-Client-Name", c.id)
            conn.setRequestProperty("X-YouTube-Client-Version", c.version)
            conn.setRequestProperty("Origin", "https://www.youtube.com")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP " + conn.responseCode)
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    /** Picks what to try, best first: HLS (if given), the best picture + sound pair (up to 1080p), then the best ready-made picture-and-sound file. */
    private fun options(c: Client, j: JSONObject): List<StreamOption> {
        val sd = j.optJSONObject("streamingData") ?: return emptyList()
        val out = ArrayList<StreamOption>()
        val hls = sd.optString("hlsManifestUrl")
        if (hls.isNotBlank()) out.add(StreamOption(c.name + " hls", hls, null, c.ua))

        var bv: JSONObject? = null
        var ba: JSONObject? = null
        val ad = sd.optJSONArray("adaptiveFormats")
        if (ad != null) {
            for (i in 0 until ad.length()) {
                val f = ad.optJSONObject(i) ?: continue
                if (f.optString("url").isBlank()) continue
                val mime = f.optString("mimeType")
                if (mime.startsWith("video/mp4") && mime.contains("avc1")) {
                    val h = f.optInt("height")
                    val cur = bv
                    if (h <= 1080 && (cur == null || h > cur.optInt("height") || (h == cur.optInt("height") && f.optInt("bitrate") > cur.optInt("bitrate")))) bv = f
                } else if (mime.startsWith("audio/mp4")) {
                    val cur = ba
                    if (cur == null || f.optInt("bitrate") > cur.optInt("bitrate")) ba = f
                }
            }
        }
        val v = bv
        val a = ba
        if (v != null && a != null) out.add(StreamOption(c.name + " " + v.optInt("height") + "p", v.optString("url"), a.optString("url"), c.ua))

        var bm: JSONObject? = null
        val fm = sd.optJSONArray("formats")
        if (fm != null) {
            for (i in 0 until fm.length()) {
                val f = fm.optJSONObject(i) ?: continue
                if (f.optString("url").isBlank()) continue
                val cur = bm
                if (cur == null || f.optInt("height") > cur.optInt("height")) bm = f
            }
        }
        val m = bm
        if (m != null) out.add(StreamOption(c.name + " " + m.optInt("height") + "p file", m.optString("url"), null, c.ua))
        return out
    }

    private fun get(url: String): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 6000
            conn.readTimeout = 9000
            conn.setRequestProperty("User-Agent", PIPED_UA)
            if (conn.responseCode !in 200..299) null else conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** Last resort: public Piped servers list ready-made picture-and-sound files for a video. */
    private fun piped(id: String): List<StreamOption> {
        for (base in PIPED) {
            try {
                val raw = get("$base/streams/$id") ?: continue
                val j = JSONObject(raw)
                val vs = j.optJSONArray("videoStreams") ?: continue
                var best: JSONObject? = null
                var bestH = -1
                for (i in 0 until vs.length()) {
                    val f = vs.optJSONObject(i) ?: continue
                    if (f.optBoolean("videoOnly") || f.optString("url").isBlank()) continue
                    if (!f.optString("mimeType").startsWith("video/mp4")) continue
                    val h = f.optInt("height")
                    if (h > bestH) {
                        bestH = h
                        best = f
                    }
                }
                val b = best
                if (b != null) return listOf(StreamOption("Piped " + bestH + "p", b.optString("url"), null, PIPED_UA))
            } catch (e: Exception) {
            }
        }
        return emptyList()
    }
}
