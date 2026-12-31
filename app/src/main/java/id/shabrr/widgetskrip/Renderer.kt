package id.shabrr.widgetskrip

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.widget.Chronometer
import android.widget.RemoteViews
import android.widget.TextClock
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.*
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.unit.ColorProvider
import androidx.glance.appwidget.*
import androidx.glance.appwidget.components.Scaffold
import androidx.glance.appwidget.lazy.*
import androidx.glance.layout.*
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.*
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.net.URL

fun parseColor(hex: String?, fallback: Color): Color =
    try { if (hex == null) fallback else Color(android.graphics.Color.parseColor(hex)) }
    catch (e: Exception) { fallback }

class NodeAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId,
                                  parameters: ActionParameters) {
        val widgetId = parameters[ActionParameters.Key<Long>("widgetId")] ?: return
        val action = parameters[ActionParameters.Key<String>("action")] ?: return
        val argsJson = parameters[ActionParameters.Key<String>("args")] ?: "{}"
        val confirm = parameters[ActionParameters.Key<Boolean>("confirm")] ?: false
        if (confirm) {
            val prefs = context.getSharedPreferences("confirm", Context.MODE_PRIVATE)
            val key = "$widgetId:$action:$argsJson"
            val last = prefs.getLong(key, 0)
            if (System.currentTimeMillis() - last > 5_000) {
                prefs.edit().putLong(key, System.currentTimeMillis()).apply()
                android.widget.Toast.makeText(context, "Ketuk lagi untuk konfirmasi",
                    android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            prefs.edit().remove(key).apply()
        }
        val args = try { Json.parseToJsonElement(argsJson).jsonObject }
            catch (e: Exception) { JsonObject(emptyMap()) }
        Engine.runAction(context, widgetId, action, args)
    }
}

class OpenDetailAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId,
                                  parameters: ActionParameters) {
        val widgetId = parameters[ActionParameters.Key<Long>("widgetId")] ?: -1
        val i = android.content.Intent(context, MainActivity::class.java)
            .putExtra("widgetId", widgetId)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
    }
}

@Composable
fun RenderNode(node: Node, widgetId: Long) {
    var mod: GlanceModifier = GlanceModifier
    if (node.fillWidth) mod = mod.fillMaxWidth()
    if (node.fillHeight) mod = mod.fillMaxHeight()
    if (node.widthDp != null) mod = mod.width(node.widthDp.dp)
    if (node.heightDp != null) mod = mod.height(node.heightDp.dp)
    if (node.weight) mod = mod.fillMaxWidth()
    if (node.background != null) {
        mod = if (node.cornerRadius > 0 && Build.VERSION.SDK_INT >= 31)
            mod.background(parseColor(node.background, Color.Transparent))
                .cornerRadius(node.cornerRadius.dp)
        else mod.background(parseColor(node.background, Color.Transparent))
    }
    if (node.padding > 0) mod = mod.padding(node.padding.dp)
    if (node.action != null) {
        mod = mod.clickable(actionRunCallback<NodeAction>(
            actionParametersOf(
                ActionParameters.Key<Long>("widgetId") to widgetId,
                ActionParameters.Key<String>("action") to node.action,
                ActionParameters.Key<String>("args") to node.argsJson,
                ActionParameters.Key<Boolean>("confirm") to node.confirm,
            )))
    }
    when (node.type) {
        "column" -> Column(mod) { node.children.forEach { RenderNode(it, widgetId) } }
        "row" -> Row(mod, verticalAlignment = Alignment.CenterVertically) {
            node.children.forEach { RenderNode(it, widgetId) }
        }
        "box" -> Box(mod) { node.children.forEach { RenderNode(it, widgetId) } }
        "list" -> LazyColumn(mod) {
            items(node.children) { RenderNode(it, widgetId) }
        }
        "grid" -> LazyVerticalGrid(
            gridCells = GridCells.Fixed(node.columns), modifier = mod) {
            items(node.children) { RenderNode(it, widgetId) }
        }
        "text" -> Text(
            node.text ?: "",
            style = TextStyle(
                color = ColorProvider(parseColor(node.color, Color.Black)),
                fontSize = node.fontSize.sp,
                fontWeight = if (node.bold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (node.italic) FontStyle.Italic else FontStyle.Normal,
                textAlign = when (node.align) {
                    "center" -> TextAlign.Center
                    "end" -> TextAlign.End
                    else -> TextAlign.Start
                },
            ),
            modifier = mod,
        )
        "button" -> Button(
            text = node.text ?: "",
            onClick = if (node.action != null) actionRunCallback<NodeAction>(
                actionParametersOf(
                    ActionParameters.Key<Long>("widgetId") to widgetId,
                    ActionParameters.Key<String>("action") to node.action,
                    ActionParameters.Key<String>("args") to node.argsJson,
                    ActionParameters.Key<Boolean>("confirm") to node.confirm,
                )) else actionRunCallback<OpenDetailAction>(
                actionParametersOf(ActionParameters.Key<Long>("widgetId") to widgetId)),
            modifier = mod,
            colors = ButtonDefaults.buttonColors(
                backgroundColor = ColorProvider(parseColor(node.background, Color(0xFF0E4D3E))),
                contentColor = ColorProvider(parseColor(node.color, Color.White)),
            ),
        )
        "checkbox", "switch", "radio" -> CheckBox(
            checked = node.checked, onCheckedChange = null,
            text = node.text ?: "", modifier = mod,
        )
        "progress" -> LinearProgressIndicator(
            progress = if (node.max > 0) (node.value / node.max).coerceIn(0f, 1f) else 0f,
            modifier = mod.fillMaxWidth(),
            color = ColorProvider(parseColor(node.color, Color(0xFF2E9E5B))),
            backgroundColor = ColorProvider(parseColor(node.background, Color.LightGray)),
        )
        "spacer" -> Spacer(mod.height(8.dp))
        "divider" -> Box(mod.fillMaxWidth().height(1.dp).background(Color.Gray)) {}
        "canvas" -> {
            val bmp = remember(node.raw.toString()) { CanvasDraw.bitmap(node) }
            Image(provider = ImageProvider(bmp), contentDescription = null, modifier = mod)
        }
        "image" -> RemoteImage(node, mod)
        "clock" -> AndroidRemoteViews(
            remoteViews = RemoteViews(LocalContext.current.packageName, R.layout.clock_view),
            modifier = mod)
        "timer" -> {
            val until = node.raw?.get("until")?.jsonPrimitive?.longOrNull ?: 0L
            val rv = RemoteViews(LocalContext.current.packageName, R.layout.timer_view)
            rv.setChronometerCountDown(R.id.timer, true)
            rv.setChronometer(R.id.timer,
                android.os.SystemClock.elapsedRealtime() +
                    (until - System.currentTimeMillis()), null, true)
            AndroidRemoteViews(remoteViews = rv, modifier = mod)
        }
        else -> Text("[${node.type}]", modifier = mod)
    }
}

@Composable
private fun RemoteImage(node: Node, mod: GlanceModifier) {
    val url = node.url ?: return
    var bmp by remember(url) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(url) {
        bmp = withContext(Dispatchers.IO) {
            try {
                if (!url.startsWith("https://")) null
                else URL(url).openStream().use { BitmapFactory.decodeStream(it) }
                    ?.let { b ->
                        val scale = 600f / maxOf(b.width, b.height)
                        if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(
                            b, (b.width * scale).toInt(), (b.height * scale).toInt(), true) else b
                    }
            } catch (e: Exception) { null }
        }
    }
    val b = bmp
    if (b != null) Image(provider = ImageProvider(b), contentDescription = null,
        modifier = mod, contentScale = if (node.fit == "contain")
            ContentScale.Fit else ContentScale.Crop)
    else Box(mod) {}
}

class WidgetSkripGlance : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val widgetId = Bindings.get(context, appId)
        provideContent {
            val prefs = currentState<androidx.datastore.preferences.core.Preferences>()
            val nodeJson = prefs[stringPreferencesKey("node")]
            GlanceTheme {
                Scaffold {
                    Box(GlanceModifier.fillMaxSize().clickable(
                        actionRunCallback<OpenDetailAction>(
                            actionParametersOf(
                                ActionParameters.Key<Long>("widgetId") to widgetId)))) {
                        val node = try {
                            if (nodeJson != null) NodeParser.parse(nodeJson) else contohManual
                        } catch (e: Exception) { contohManual }
                        RenderNode(node, widgetId)
                    }
                }
            }
        }
        if (widgetId > 0) {
            CoroutineScope(Dispatchers.IO).launch { Engine.refresh(context, widgetId) }
        }
    }

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        val appId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        Bindings.remove(context, appId)
    }
}

class SmallWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = WidgetSkripGlance()
}
class MediumWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = WidgetSkripGlance()
}
class LargeWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = WidgetSkripGlance()
}
