package id.shabrr.widgetskrip

import android.graphics.*
import androidx.core.graphics.PathParser
import kotlinx.serialization.json.*
import kotlin.math.min

/** Node canvas -> Bitmap (dibatasi 600x600 agar aman untuk RemoteViews). */
object CanvasDraw {
    fun bitmap(node: Node, targetW: Int = 400, targetH: Int = 400): Bitmap {
        val o = node.raw ?: JsonObject(emptyMap())
        val vw = o["viewWidth"]?.jsonPrimitive?.floatOrNull ?: 100f
        val vh = o["viewHeight"]?.jsonPrimitive?.floatOrNull ?: 100f
        val w = min(targetW, 600).coerceAtLeast(50)
        val h = min((w * vh / vw).toInt(), 600).coerceAtLeast(50)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(w / vw, h / vh)
        val shapes = (o["shapes"] as? JsonArray)?.map { it.jsonObject } ?: emptyList()
        for (sh in shapes) drawShape(canvas, sh)
        return bmp
    }

    private fun paint(sh: JsonObject, fill: Boolean): Paint? {
        val spec = sh[if (fill) "fill" else "stroke"] ?: return null
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = if (fill) Paint.Style.FILL else Paint.Style.STROKE
        p.strokeWidth = sh["strokeWidth"]?.jsonPrimitive?.floatOrNull ?: 2f
        p.strokeCap = if (sh["cap"]?.jsonPrimitive?.contentOrNull == "round")
            Paint.Cap.ROUND else Paint.Cap.BUTT
        when (spec) {
            is JsonPrimitive -> p.color = try {
                Color.parseColor(spec.content) } catch (e: Exception) { Color.BLACK }
            is JsonObject -> {
                val from = spec["from"]?.jsonArray
                val to = spec["to"]?.jsonArray
                val colors = spec["colors"]?.jsonArray?.map {
                    try { Color.parseColor(it.jsonPrimitive.content) }
                    catch (e: Exception) { Color.BLACK }
                }?.toIntArray() ?: intArrayOf(Color.BLACK, Color.WHITE)
                p.shader = LinearGradient(
                    from?.get(0)?.jsonPrimitive?.floatOrNull ?: 0f,
                    from?.get(1)?.jsonPrimitive?.floatOrNull ?: 0f,
                    to?.get(0)?.jsonPrimitive?.floatOrNull ?: 100f,
                    to?.get(1)?.jsonPrimitive?.floatOrNull ?: 100f,
                    colors, null, Shader.TileMode.CLAMP)
            }
            else -> return null
        }
        (sh["shadow"] as? JsonObject)?.let { s ->
            p.setShadowLayer(
                s["blur"]?.jsonPrimitive?.floatOrNull ?: 4f,
                s["dx"]?.jsonPrimitive?.floatOrNull ?: 0f,
                s["dy"]?.jsonPrimitive?.floatOrNull ?: 2f,
                try { Color.parseColor(s["color"]?.jsonPrimitive?.contentOrNull ?: "#66000000") }
                catch (e: Exception) { Color.DKGRAY })
        }
        return p
    }

    private fun drawShape(canvas: Canvas, sh: JsonObject) {
        fun f(k: String, d: Float = 0f) = sh[k]?.jsonPrimitive?.floatOrNull ?: d
        val fills = listOfNotNull(paint(sh, true), paint(sh, false))
        if (fills.isEmpty() && sh["shape"]?.jsonPrimitive?.contentOrNull != "label") return
        when (sh["shape"]?.jsonPrimitive?.contentOrNull) {
            "rect" -> fills.forEach { p ->
                canvas.drawRoundRect(RectF(f("x"), f("y"), f("x") + f("w"), f("y") + f("h")),
                    f("radius"), f("radius"), p)
            }
            "circle" -> fills.forEach { canvas.drawCircle(f("cx"), f("cy"), f("r"), it) }
            "arc" -> fills.forEach { p ->
                val r = f("r")
                canvas.drawArc(RectF(f("cx") - r, f("cy") - r, f("cx") + r, f("cy") + r),
                    f("start"), f("sweep"), false, p)
            }
            "line" -> fills.forEach { canvas.drawLine(f("x1"), f("y1"), f("x2"), f("y2"), it) }
            "path" -> {
                val d = sh["d"]?.jsonPrimitive?.contentOrNull ?: return
                val path = try { PathParser.createPathFromPathData(d) } catch (e: Exception) { return }
                fills.forEach { canvas.drawPath(path, it) }
            }
            "label" -> {
                val p = paint(sh, true) ?: Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
                p.textSize = f("size", 14f)
                if (sh["bold"]?.jsonPrimitive?.booleanOrNull == true)
                    p.typeface = Typeface.DEFAULT_BOLD
                p.textAlign = when (sh["anchor"]?.jsonPrimitive?.contentOrNull) {
                    "middle" -> Paint.Align.CENTER
                    "end" -> Paint.Align.RIGHT
                    else -> Paint.Align.LEFT
                }
                canvas.drawText(sh["text"]?.jsonPrimitive?.contentOrNull ?: "", f("x"), f("y"), p)
            }
        }
    }
}
