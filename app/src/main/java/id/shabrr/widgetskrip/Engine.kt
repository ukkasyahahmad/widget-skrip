package id.shabrr.widgetskrip

import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

/** Orkestrasi: refresh (requests -> cache -> render), aksi antre per widget, efek. */
object Engine {
    private val locks = ConcurrentHashMap<Long, kotlinx.coroutines.sync.Mutex>()
    private fun lock(id: Long) = locks.getOrPut(id) { kotlinx.coroutines.sync.Mutex() }

    fun battery(ctx: Context): Pair<Int, Boolean> {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return level to bm.isCharging
    }

    fun today(): String {
        val c = Calendar.getInstance()
        return "%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
            c.get(Calendar.DAY_OF_MONTH))
    }

    suspend fun refresh(context: Context, widgetId: Long) {
        lock(widgetId).lock()
        try { refreshLocked(context, widgetId) } finally { lock(widgetId).unlock() }
    }

    private suspend fun refreshLocked(context: Context, widgetId: Long) {
        val dao = Db.get(context).dao()
        var w = dao.byId(widgetId) ?: return
        val (bat, charging) = battery(context)
        val dark = (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        try {
            // ganti hari -> onNewDay sekali
            if (w.lastDate.isNotEmpty() && w.lastDate != today()) {
                val r = JsRunner.action(context, w.script, "onNewDay", JsonObject(emptyMap()),
                    Json.parseToJsonElement(w.stateJson), Json.parseToJsonElement(w.cacheJson),
                    dark, 300, 200, bat, charging)
                w = w.copy(stateJson = r["state"].toString())
            }
            // requests maksimal 3 putaran, maks 10 request
            val data = Json.parseToJsonElement(w.cacheJson).jsonObject.toMutableMap()
            val declared = parseSecrets(w.secretsJson)
            val domains = parseDomains(w.domainsJson).toMutableSet()
            var total = 0; var anyOk = false
            repeat(3) {
                val reqs = JsRunner.requests(context, w.script,
                    Json.parseToJsonElement(w.stateJson), JsonObject(data),
                    dark, 300, 200, bat, charging)
                val todo = reqs.map { it.jsonObject }
                    .filter { (it["id"]?.jsonPrimitive?.contentOrNull ?: "") !in data }
                if (todo.isEmpty()) return@repeat
                for (req in todo) {
                    if (total >= 10) break
                    total++
                    val id = req["id"]?.jsonPrimitive?.contentOrNull ?: continue
                    val res = withContext(Dispatchers.IO) {
                        Requests.run(context, widgetId, req, declared)
                    }
                    res["_host"]?.jsonPrimitive?.contentOrNull?.let { domains.add(it) }
                    if (res["ok"]?.jsonPrimitive?.booleanOrNull == true) anyOk = true
                    data[id] = JsonObject(res - "_host")
                }
            }
            // refresh gagal total -> pertahankan cache lama
            val newCache = if (total == 0 || anyOk) JsonObject(data).toString() else w.cacheJson
            w = w.copy(cacheJson = newCache, lastRefresh = System.currentTimeMillis(),
                lastError = null, lastDate = today(),
                domainsJson = JsonArray(domains.map { JsonPrimitive(it) }).toString())
            dao.update(w)
        } catch (e: Exception) {
            dao.update(w.copy(lastError = e.message ?: e.toString(), lastDate = today()))
        }
        renderAll(context, widgetId)
    }

    suspend fun renderAll(context: Context, widgetId: Long) {
        val w = Db.get(context).dao().byId(widgetId) ?: return
        val (bat, charging) = battery(context)
        val dark = (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val nodeJson = try {
            JsRunner.render(context, w.script, Json.parseToJsonElement(w.stateJson),
                Json.parseToJsonElement(w.cacheJson), dark, 300, 200, bat, charging)
                .also { NodeParser.parse(it) }
        } catch (e: Exception) {
            """{"type":"column","padding":16,"background":"#A12A2A","children":[
               {"type":"text","text":"Error skrip","fontSize":18,"fontWeight":"bold","color":"#FFFFFF"},
               {"type":"text","text":${JsonPrimitive(e.message ?: "tidak diketahui")},"fontSize":13,"color":"#FFFFFF"}]}"""
        }
        val manager = GlanceAppWidgetManager(context)
        val ids = manager.getGlanceIds(WidgetSkripGlance::class.java)
        for (gid in ids) {
            val appId = manager.getAppWidgetId(gid)
            if (Bindings.get(context, appId) == widgetId) {
                updateAppWidgetState(context, PreferencesGlanceStateDefinition, gid) { prefs ->
                    prefs.toMutablePreferences().apply {
                        this[stringPreferencesKey("node")] = nodeJson
                        this[stringPreferencesKey("widgetId")] = widgetId.toString()
                    }
                }
                WidgetSkripGlance().update(context, gid)
            }
        }
    }

    /** Aksi dari ketukan. Efek sensitif hanya dari sini (ketukan pengguna). */
    suspend fun runAction(context: Context, widgetId: Long, name: String, args: JsonObject) {
        lock(widgetId).lock()
        try {
            val dao = Db.get(context).dao()
            val w = dao.byId(widgetId) ?: return
            val (bat, charging) = battery(context)
            val dark = (context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            val r = JsRunner.action(context, w.script, name, args,
                Json.parseToJsonElement(w.stateJson), Json.parseToJsonElement(w.cacheJson),
                dark, 300, 200, bat, charging)
            dao.update(w.copy(stateJson = r["state"].toString(), lastError = null))
            val effects = (r["effects"] as? JsonArray)?.map { it.jsonObject } ?: emptyList()
            for (fx in effects) applyEffect(context, widgetId, fx)
        } catch (e: Exception) {
            val dao = Db.get(context).dao()
            dao.byId(widgetId)?.let { dao.update(it.copy(lastError = e.message)) }
        } finally { lock(widgetId).unlock() }
        renderAll(context, widgetId)
    }

    private suspend fun applyEffect(context: Context, widgetId: Long, fx: JsonObject) {
        fun s(k: String) = fx[k]?.jsonPrimitive?.contentOrNull
        when (s("type")) {
            "open_url" -> s("url")?.let { url ->
                // selalu minta konfirmasi lewat Activity
                val i = Intent(context, ConfirmUrlActivity::class.java)
                    .putExtra("url", url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(i)
            }
            "open_app" -> s("package")?.let { pkg ->
                context.packageManager.getLaunchIntentForPackage(pkg)?.let {
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); context.startActivity(it)
                }
            }
            "copy" -> {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("widget", s("text") ?: ""))
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Disalin", Toast.LENGTH_SHORT).show()
                }
            }
            "share" -> {
                val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, s("text") ?: "")
                context.startActivity(Intent.createChooser(i, "Bagikan")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            "input" -> {
                val i = Intent(context, InputActivity::class.java)
                    .putExtra("widgetId", widgetId)
                    .putExtra("label", s("label") ?: "Isi")
                    .putExtra("keyboard", s("keyboard") ?: "text")
                    .putExtra("then", s("then") ?: "")
                    .putExtra("args", (fx["args"] ?: JsonObject(emptyMap())).toString())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(i)
            }
            "notify" -> Notify.schedule(context, widgetId, s("title") ?: "Widget",
                s("body") ?: "", fx["atMillis"]?.jsonPrimitive?.longOrNull ?: 0L)
            "request" -> {
                val req = fx["request"]?.jsonObject ?: return
                val w = Db.get(context).dao().byId(widgetId) ?: return
                val res = withContext(Dispatchers.IO) {
                    Requests.run(context, widgetId, req, parseSecrets(w.secretsJson))
                }
                val then = s("then") ?: return
                runAction(context, widgetId, then,
                    buildJsonObject { put("response", JsonObject(res - "_host")) })
            }
            "refresh" -> refresh(context, widgetId)
        }
    }

    fun parseSecrets(json: String): Map<String, String> =
        try { Json.parseToJsonElement(json).jsonArray.associate {
            val o = it.jsonObject
            (o["name"]?.jsonPrimitive?.contentOrNull ?: "") to
                (o["host"]?.jsonPrimitive?.contentOrNull ?: "")
        }.filterKeys { it.isNotEmpty() } } catch (e: Exception) { emptyMap() }

    fun parseDomains(json: String): List<String> =
        try { Json.parseToJsonElement(json).jsonArray.mapNotNull {
            it.jsonPrimitive.contentOrNull } } catch (e: Exception) { emptyList() }
}

object Notify {
    fun schedule(context: Context, widgetId: Long, title: String, body: String, atMillis: Long) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) return
        val i = Intent(context, NotifyReceiver::class.java)
            .putExtra("title", title).putExtra("body", body)
        val pi = PendingIntent.getBroadcast(context, (widgetId * 1000 + title.hashCode()).toInt(),
            i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (atMillis > System.currentTimeMillis()) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi) }
            catch (e: SecurityException) { am.set(AlarmManager.RTC_WAKEUP, atMillis, pi) }
        } else {
            context.sendBroadcast(i)
        }
    }
}

class NotifyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("widget", "Widget",
            NotificationManager.IMPORTANCE_DEFAULT))
        val n = NotificationCompat.Builder(context, "widget")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(intent.getStringExtra("title") ?: "Widget")
            .setContentText(intent.getStringExtra("body") ?: "")
            .setAutoCancel(true).build()
        try { nm.notify((System.currentTimeMillis() % 100000).toInt(), n) }
        catch (e: SecurityException) { }
    }
}
