package id.shabrr.widgetskrip

import android.appwidget.AppWidgetManager
import android.content.*
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val openId = intent.getLongExtra("widgetId", -1)
        setContent { MaterialTheme { App(openId) } }
    }
}

fun extractScript(raw: String): String {
    val m = Regex("```(?:javascript|js)?\\s*([\\s\\S]*?)```").find(raw)
    return (m?.groupValues?.get(1) ?: raw).trim()
}

@Composable
fun App(openId: Long) {
    val ctx = LocalContext.current
    val dao = Db.get(ctx).dao()
    val widgets by dao.all().collectAsState(initial = emptyList())
    var screen by remember { mutableStateOf(if (openId > 0) "detail:$openId" else "list") }
    val scope = rememberCoroutineScope()

    when {
        screen == "list" -> Column(Modifier.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Widget Skrip", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            if (!JsRunner.isSupported())
                Text("Peringatan: JavaScriptEngine tidak didukung di perangkat ini.",
                    color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { screen = "create" }) { Text("Buat widget") }
                OutlinedButton(onClick = { screen = "gallery" }) { Text("Galeri contoh") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val template = ctx.assets.open("template-widget.md")
                        .bufferedReader().readText()
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("template", template))
                    Toast.makeText(ctx, "Template disalin", Toast.LENGTH_SHORT).show()
                }) { Text("Salin template") }
                OutlinedButton(onClick = {
                    val template = ctx.assets.open("template-widget.md")
                        .bufferedReader().readText()
                    val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, template)
                        .putExtra(Intent.EXTRA_SUBJECT, "template-widget.md")
                    ctx.startActivity(Intent.createChooser(i, "Unduh template"))
                }) { Text("Unduh template") }
            }
            val installed = Bindings.installed(ctx)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(widgets) { w ->
                    Card(onClick = { screen = "detail:${w.id}" },
                        modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(w.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text("Ukuran ${w.size} · " +
                                if (w.id in installed) "terpasang" else "belum terpasang")
                            if (w.lastRefresh > 0) Text("Refresh terakhir: " +
                                SimpleDateFormat("dd MMM HH:mm", Locale("id"))
                                    .format(Date(w.lastRefresh)))
                            w.lastError?.let {
                                Text("Error: $it", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
        screen == "create" -> EditScreen(null) { screen = "list" }
        screen == "gallery" -> Column(Modifier.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Galeri contoh", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Examples.all.forEach { (nama, skrip) ->
                Button(onClick = {
                    scope.launch {
                      try {
                        val meta = JsRunner.meta(ctx, skrip)
                        val m = meta["meta"]!!.jsonObject
                        val id = dao.insert(WidgetEntity(
                            name = m["name"]?.jsonPrimitive?.contentOrNull ?: nama,
                            size = m["size"]?.jsonPrimitive?.contentOrNull ?: "medium",
                            script = skrip,
                            stateJson = (meta["state"] ?: JsonObject(emptyMap())).toString(),
                            secretsJson = (m["secrets"] ?: JsonArray(emptyList())).toString(),
                            refreshMinutes = (m["refreshMinutes"]?.jsonPrimitive?.intOrNull ?: 60)
                                .coerceAtLeast(15),
                        ))
                        RefreshWorker.schedule(ctx, id, 60)
                        Engine.refresh(ctx, id)
                        screen = "detail:$id"
                      } catch (e: Exception) {
                        Toast.makeText(ctx, "Gagal: ${e.message}", Toast.LENGTH_LONG).show()
                      }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(nama) }
            }
            OutlinedButton(onClick = { screen = "list" }) { Text("Kembali") }
        }
        screen.startsWith("detail:") -> {
            val id = screen.removePrefix("detail:").toLong()
            val w = widgets.firstOrNull { it.id == id }
            if (w == null) { screen = "list" } else DetailScreen(w,
                onBack = { screen = "list" },
                onEdit = { screen = "edit:$id" })
        }
        screen.startsWith("edit:") -> {
            val id = screen.removePrefix("edit:").toLong()
            EditScreen(widgets.firstOrNull { it.id == id }) { screen = "detail:$id" }
        }
    }
}

@Composable
fun DetailScreen(w: WidgetEntity, onBack: () -> Unit, onEdit: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(w.name, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Ukuran ${w.size} · refresh tiap ${w.refreshMinutes} menit")
        val domains = Engine.parseDomains(w.domainsJson)
        if (domains.isNotEmpty()) Text("Domain pernah diakses: ${domains.joinToString(", ")}")
        w.lastError?.let { err ->
            Text("Error terakhir: $err", color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("error",
                    "Skrip widget ini error: $err\n\n${w.script}\n\nPerbaiki sesuai template."))
                Toast.makeText(ctx, "Disalin untuk AI", Toast.LENGTH_SHORT).show()
            }) { Text("Salin untuk AI") }
        }
        Button(onClick = {
            val awm = AppWidgetManager.getInstance(ctx)
            val provider = ComponentName(ctx, when (w.size) {
                "small" -> SmallWidgetReceiver::class.java
                "large" -> LargeWidgetReceiver::class.java
                else -> MediumWidgetReceiver::class.java
            })
            if (awm.isRequestPinAppWidgetSupported) {
                // binding dilakukan di ConfigActivity saat widget terpasang
                awm.requestPinAppWidget(provider, null, null)
                Toast.makeText(ctx, "Pilih \"${w.name}\" saat diminta", Toast.LENGTH_LONG).show()
            } else Toast.makeText(ctx, "Launcher tidak mendukung pin widget",
                Toast.LENGTH_SHORT).show()
        }, modifier = Modifier.fillMaxWidth()) { Text("Pasang ke layar utama") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                scope.launch { Engine.refresh(ctx, w.id) }
            }) { Text("Refresh sekarang") }
            OutlinedButton(onClick = onEdit) { Text("Edit") }
            OutlinedButton(onClick = {
                scope.launch {
                    val meta = JsRunner.meta(ctx, w.script)
                    Db.get(ctx).dao().update(w.copy(
                        stateJson = (meta["state"] ?: JsonObject(emptyMap())).toString(),
                        cacheJson = "{}"))
                    Engine.refresh(ctx, w.id)
                }
            }) { Text("Reset data") }
        }
        OutlinedButton(onClick = { confirmDelete = true },
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error)) { Text("Hapus widget") }
        OutlinedButton(onClick = onBack) { Text("Kembali") }
        Text("Skrip:", fontWeight = FontWeight.Bold)
        LazyColumn(Modifier.weight(1f)) {
            item { Text(w.script, fontSize = 12.sp) }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Hapus \"${w.name}\"?") },
        text = { Text("Skrip, state, cache, secret, alarm, dan jadwal kerja dihapus. " +
            "Widget di layar utama akan menampilkan \"Widget dihapus\".") },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    RefreshWorker.cancel(ctx, w.id)
                    Secrets.deleteAll(ctx, w.id)
                    Db.get(ctx).dao().delete(w)
                    Engine.renderAll(ctx, w.id)
                    onBack()
                }
            }) { Text("Hapus") }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Batal") } },
    )
}

@Composable
fun EditScreen(existing: WidgetEntity?, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var script by remember { mutableStateOf(existing?.script ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingMeta by remember { mutableStateOf<JsonObject?>(null) }
    var secretValues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    Column(Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (existing == null) "Buat widget" else "Edit widget",
            fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Tempel skrip dari AI (blok kode ``` juga bisa).")
        OutlinedTextField(script, { script = it }, Modifier.fillMaxWidth().weight(1f),
            label = { Text("Skrip JavaScript") })
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = {
            scope.launch {
                try {
                    val clean = extractScript(script)
                    val meta = JsRunner.meta(ctx, clean)
                    val m = meta["meta"]?.jsonObject
                        ?: throw IllegalArgumentException("meta tidak ada")
                    val secrets = (m["secrets"] as? JsonArray)?.map { it.jsonObject }
                        ?: emptyList()
                    // validasi render dengan data kosong
                    val nodeJson = JsRunner.render(ctx, clean,
                        meta["state"] ?: JsonObject(emptyMap()), JsonObject(emptyMap()),
                        false, 300, 200, 100, false)
                    NodeParser.parse(nodeJson)
                    script = clean
                    pendingMeta = meta
                    secretValues = secrets.associate {
                        (it["name"]?.jsonPrimitive?.contentOrNull ?: "") to ""
                    }
                    error = null
                } catch (e: Exception) {
                    error = "Validasi gagal: ${e.message}"
                    pendingMeta = null
                }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Validasi") }

        pendingMeta?.let { meta ->
            val m = meta["meta"]!!.jsonObject
            val secrets = (m["secrets"] as? JsonArray)?.map { it.jsonObject } ?: emptyList()
            Text("Nama: ${m["name"]?.jsonPrimitive?.contentOrNull} · " +
                "ukuran ${m["size"]?.jsonPrimitive?.contentOrNull}")
            if (secrets.isNotEmpty()) {
                Text("Persetujuan secret. Secret hanya dikirim ke host-nya:",
                    fontWeight = FontWeight.Bold)
                secrets.forEach { s ->
                    val name = s["name"]?.jsonPrimitive?.contentOrNull ?: ""
                    val host = s["host"]?.jsonPrimitive?.contentOrNull ?: ""
                    OutlinedTextField(secretValues[name] ?: "",
                        { secretValues = secretValues + (name to it) },
                        Modifier.fillMaxWidth(),
                        label = { Text("$name → $host") })
                }
            }
            Button(onClick = {
                scope.launch {
                    val dao = Db.get(ctx).dao()
                    val refresh = (m["refreshMinutes"]?.jsonPrimitive?.intOrNull ?: 60)
                        .coerceAtLeast(15)
                    val secretsJson = (m["secrets"] ?: JsonArray(emptyList())).toString()
                    val id: Long
                    if (existing == null) {
                        id = dao.insert(WidgetEntity(
                            name = m["name"]?.jsonPrimitive?.contentOrNull ?: "Widget",
                            size = m["size"]?.jsonPrimitive?.contentOrNull ?: "medium",
                            script = script,
                            stateJson = (meta["state"] ?: JsonObject(emptyMap())).toString(),
                            secretsJson = secretsJson,
                            approvedSecretsJson = secretsJson,
                            refreshMinutes = refresh,
                        ))
                    } else {
                        // state dipertahankan; key baru dari nilai awal
                        val oldState = Json.parseToJsonElement(existing.stateJson).jsonObject
                        val initState = (meta["state"] as? JsonObject) ?: JsonObject(emptyMap())
                        val merged = JsonObject(initState + oldState)
                        dao.update(existing.copy(
                            name = m["name"]?.jsonPrimitive?.contentOrNull ?: existing.name,
                            size = m["size"]?.jsonPrimitive?.contentOrNull ?: existing.size,
                            script = script, stateJson = merged.toString(),
                            secretsJson = secretsJson,
                            approvedSecretsJson = secretsJson,
                            refreshMinutes = refresh, lastError = null,
                        ))
                        id = existing.id
                    }
                    secretValues.forEach { (name, value) ->
                        if (value.isNotEmpty()) Secrets.put(ctx, id, name, value)
                    }
                    RefreshWorker.schedule(ctx, id, refresh)
                    Engine.refresh(ctx, id)
                    onDone()
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (secrets.isEmpty()) "Simpan" else "Setujui dan simpan")
            }
        }
        OutlinedButton(onClick = onDone) { Text("Batal") }
    }
}
