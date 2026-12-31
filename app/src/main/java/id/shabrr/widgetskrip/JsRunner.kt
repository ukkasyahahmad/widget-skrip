package id.shabrr.widgetskrip

import android.content.Context
import androidx.javascriptengine.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * Menjalankan skrip widget di Jetpack JavaScriptEngine.
 * Isolate baru per evaluasi, timeout 1 detik. Skrip hanya menerima ctx.
 */
object JsRunner {
    // JavaScriptEngine butuh thread dengan Looper? Sandbox dibuat dari main thread aman.
    fun isSupported(): Boolean = try { JavaScriptSandbox.isSupported() } catch (e: Throwable) { false }

    // Satu sandbox dipakai bersama; isolate baru per evaluasi.
    // Membuat sandbox baru tiap evaluasi memicu "Binding to already bound service".
    @Volatile private var sandboxFuture:
        com.google.common.util.concurrent.ListenableFuture<JavaScriptSandbox>? = null

    private suspend fun sandbox(context: Context): JavaScriptSandbox {
        val f = sandboxFuture ?: synchronized(this) {
            sandboxFuture ?: JavaScriptSandbox
                .createConnectedInstanceAsync(context.applicationContext)
                .also { sandboxFuture = it }
        }
        return f.await()
    }

    private suspend fun eval(context: Context, code: String): String {
        check(isSupported()) { "JavaScriptEngine tidak didukung di perangkat ini (butuh WebView versi baru)" }
        val isolate = sandbox(context).createIsolate()
        try {
            return withTimeout(1_000) {
                isolate.evaluateJavaScriptAsync(code).await()
            }.also { check(it.length <= 1_000_000) { "Hasil skrip terlalu besar" } }
        } finally {
            try { isolate.close() } catch (e: Exception) { }
        }
    }

    private fun ctxJson(state: JsonElement, data: JsonElement, dark: Boolean,
                        widthDp: Int, heightDp: Int, battery: Int, charging: Boolean): String {
        val cal = Calendar.getInstance()
        val date = "%04d-%02d-%02d".format(cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
        return buildJsonObject {
            put("state", state); put("data", data)
            putJsonObject("now") {
                put("millis", System.currentTimeMillis()); put("date", date)
                put("hour", cal.get(Calendar.HOUR_OF_DAY)); put("minute", cal.get(Calendar.MINUTE))
                put("weekday", cal.get(Calendar.DAY_OF_WEEK) - 1)
            }
            putJsonObject("widget") { put("width", widthDp); put("height", heightDp); put("dark", dark) }
            putJsonObject("device") { put("battery", battery); put("charging", charging) }
        }.toString()
    }

    private fun wrap(script: String, ctx: String, call: String) =
        "$script\n;const ctx=$ctx;\nJSON.stringify(($call));"

    /** meta + state awal, untuk validasi saat simpan. */
    suspend fun meta(context: Context, script: String): JsonObject {
        val out = eval(context, "$script\n;JSON.stringify({meta:widget.meta,state:widget.state||{}," +
            "actions:Object.keys(widget.actions||{}),hasRequests:typeof widget.requests==='function'});")
        return Json.parseToJsonElement(out).jsonObject
    }

    suspend fun requests(context: Context, script: String, state: JsonElement, data: JsonElement,
                         dark: Boolean, w: Int, h: Int, battery: Int, charging: Boolean): JsonArray {
        val ctx = ctxJson(state, data, dark, w, h, battery, charging)
        val out = eval(context, wrap(script, ctx,
            "typeof widget.requests==='function' ? (widget.requests(ctx)||[]) : []"))
        return Json.parseToJsonElement(out).jsonArray
    }

    suspend fun render(context: Context, script: String, state: JsonElement, data: JsonElement,
                       dark: Boolean, w: Int, h: Int, battery: Int, charging: Boolean): String {
        val ctx = ctxJson(state, data, dark, w, h, battery, charging)
        return eval(context, wrap(script, ctx, "widget.render(ctx)"))
    }

    /** Mengembalikan {state, effects}. */
    suspend fun action(context: Context, script: String, name: String, args: JsonElement,
                       state: JsonElement, data: JsonElement,
                       dark: Boolean, w: Int, h: Int, battery: Int, charging: Boolean): JsonObject {
        val ctx = ctxJson(state, data, dark, w, h, battery, charging)
        val call = "(()=>{const fn=(widget.actions||{})[${JsonPrimitive(name)}];" +
            "if(!fn) throw new Error('Aksi tidak ada: $name');" +
            "const effects=fn(ctx,$args)||[];return {state:ctx.state,effects};})()"
        val out = eval(context, wrap(script, ctx, call))
        return Json.parseToJsonElement(out).jsonObject
    }
}

// ListenableFuture -> coroutine
suspend fun <T> com.google.common.util.concurrent.ListenableFuture<T>.await(): T =
    suspendCancellableCoroutine { cont ->
        addListener({
            try { cont.resumeWith(Result.success(get())) }
            catch (e: Exception) { cont.resumeWith(Result.failure(e.cause ?: e)) }
        }, Executors.newSingleThreadExecutor())
    }
