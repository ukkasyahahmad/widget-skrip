package id.shabrr.widgetskrip

import android.content.Context
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** HTTP untuk requests(ctx): hanya HTTPS, tolak IP lokal/privat, batas 1 MB / 15 dtk. */
object Requests {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false).build()

    fun isPrivateHost(host: String): Boolean {
        if (host.equals("localhost", true) || host.endsWith(".local", true)) return true
        val addrs = try { InetAddress.getAllByName(host) } catch (e: Exception) { return true }
        return addrs.any { it.isLoopbackAddress || it.isSiteLocalAddress ||
            it.isLinkLocalAddress || it.isAnyLocalAddress }
    }

    /**
     * Jalankan satu request. Secret diganti di sini, hanya untuk host yang cocok.
     * Redirect diikuti manual maks 3x; secret tidak ikut ke host lain (placeholder
     * sudah terganti hanya pada request pertama ke host-nya, redirect membawa
     * header tanpa Authorization bila host berubah).
     */
    fun run(context: Context, widgetId: Long, req: JsonObject,
            declared: Map<String, String>): JsonObject {
        val rawUrl = req["url"]?.jsonPrimitive?.contentOrNull
            ?: return result(false, 0, "url kosong")
        val method = req["method"]?.jsonPrimitive?.contentOrNull ?: "GET"
        val headers = (req["headers"] as? JsonObject)?.mapValues {
            it.value.jsonPrimitive.contentOrNull ?: ""
        } ?: emptyMap()
        val body = req["body"]?.jsonPrimitive?.contentOrNull ?: ""

        var url = rawUrl
        var hdrs = headers
        var hops = 0
        while (true) {
            val parsed = url.toHttpUrlOrNull()
                ?: return result(false, 0, "URL tidak valid")
            if (parsed.scheme != "https") return result(false, 0, "Hanya HTTPS yang diizinkan")
            if (isPrivateHost(parsed.host)) return result(false, 0, "Alamat lokal/privat ditolak")
            val values = declared.keys.associateWith { Secrets.get(context, widgetId, it) ?: "" }
            val finalUrl = SecretSubstitution.substitute(url, parsed.host, declared, values)
            val builder = Request.Builder().url(finalUrl)
            hdrs.forEach { (k, v) ->
                builder.header(k, SecretSubstitution.substitute(v, parsed.host, declared, values))
            }
            val reqBody = if (method in setOf("POST","PUT","PATCH"))
                SecretSubstitution.substitute(body, parsed.host, declared, values)
                    .toRequestBody("application/json".toMediaType()) else null
            builder.method(method, reqBody)
            client.newCall(builder.build()).execute().use { resp ->
                if (resp.code in 301..308 && resp.header("Location") != null && hops < 3) {
                    val loc = resp.header("Location")!!
                    val next = parsed.resolve(loc) ?: return result(false, resp.code, "Redirect tidak valid")
                    if (next.host != parsed.host) {
                        hdrs = hdrs.filterKeys { !it.equals("Authorization", true) }
                    }
                    url = next.toString(); hops++
                    return@use
                }
                val bytes = resp.body?.bytes()?.take(1_000_000)?.toByteArray() ?: ByteArray(0)
                val text = String(bytes, Charsets.UTF_8)
                val bodyEl: JsonElement = try { Json.parseToJsonElement(text) }
                    catch (e: Exception) { JsonPrimitive(text) }
                return buildJsonObject {
                    put("ok", resp.isSuccessful); put("status", resp.code); put("body", bodyEl)
                    put("_host", parsed.host)
                }
            }
        }
    }

    private fun result(ok: Boolean, status: Int, msg: String) = buildJsonObject {
        put("ok", ok); put("status", status); put("body", msg)
    }

}
