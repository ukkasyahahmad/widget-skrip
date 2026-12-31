package id.shabrr.widgetskrip

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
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

class InputActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent.getLongExtra("widgetId", -1)
        val then = intent.getStringExtra("then") ?: ""
        val args = try { Json.parseToJsonElement(intent.getStringExtra("args") ?: "{}").jsonObject }
            catch (e: Exception) { JsonObject(emptyMap()) }
        val input = EditText(this).apply {
            if (intent.getStringExtra("keyboard") == "number")
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        AlertDialog.Builder(this)
            .setTitle(intent.getStringExtra("label") ?: "Isi")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                val merged = JsonObject(args + ("value" to JsonPrimitive(input.text.toString())))
                CoroutineScope(Dispatchers.IO).launch {
                    Engine.runAction(applicationContext, widgetId, then, merged)
                }
                finish()
            }
            .setNegativeButton("Batal") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }
}

class ConfirmUrlActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("url") ?: return finish()
        AlertDialog.Builder(this)
            .setTitle("Buka tautan?")
            .setMessage(url)
            .setPositiveButton("Buka") { _, _ ->
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))); finish()
            }
            .setNegativeButton("Batal") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }
}

/** Ditampilkan saat widget ditambah lewat menu widget Android: pilih dari pustaka. */
class ConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val appWidgetId = intent.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setContent {
            MaterialTheme {
                val ctx = LocalContext.current
                val widgets by Db.get(ctx).dao().all().collectAsState(initial = emptyList())
                Column(Modifier.fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Pilih widget", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    if (widgets.isEmpty()) Text("Pustaka kosong. Buat widget dulu di aplikasi.")
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(widgets) { w ->
                            Button(onClick = {
                                Bindings.set(ctx, appWidgetId, w.id)
                                CoroutineScope(Dispatchers.IO).launch {
                                    Engine.refresh(ctx, w.id)
                                }
                                val result = Intent().putExtra(
                                    AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                                setResult(RESULT_OK, result); finish()
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text("${w.name} (${w.size})")
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Target Bagikan + pemroses teks terpilih (maks 500 karakter). */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = (intent.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent.getStringExtra(Intent.EXTRA_PROCESS_TEXT) ?: "").take(500)
        setContent {
            MaterialTheme {
                val ctx = LocalContext.current
                var widgets by remember { mutableStateOf<List<WidgetEntity>>(emptyList()) }
                LaunchedEffect(Unit) {
                    widgets = withContext(Dispatchers.IO) {
                        Db.get(ctx).dao().allNow().filter { w ->
                            try {
                                val meta = JsRunner.meta(ctx, w.script)
                                (meta["actions"] as? JsonArray)?.any {
                                    it.jsonPrimitive.contentOrNull == "onShare" } == true
                            } catch (e: Exception) { false }
                        }
                    }
                }
                Column(Modifier.fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Kirim ke widget", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text(text.take(200))
                    if (widgets.isEmpty()) Text("Tidak ada widget dengan onShare.")
                    widgets.forEach { w ->
                        Button(onClick = {
                            CoroutineScope(Dispatchers.IO).launch {
                                Engine.runAction(ctx, w.id, "onShare",
                                    buildJsonObject { put("text", text) })
                            }
                            Toast.makeText(ctx, "Terkirim ke ${w.name}", Toast.LENGTH_SHORT).show()
                            finish()
                        }, modifier = Modifier.fillMaxWidth()) { Text(w.name) }
                    }
                }
            }
        }
    }
}
