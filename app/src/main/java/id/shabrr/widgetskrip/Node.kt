package id.shabrr.widgetskrip

import kotlinx.serialization.json.*

data class Node(
    val type: String,
    val text: String? = null,
    val children: List<Node> = emptyList(),
    val fontSize: Int = 16,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val color: String? = null,
    val background: String? = null,
    val cornerRadius: Int = 0,
    val padding: Int = 0,
    val value: Float = 0f,
    val max: Float = 1f,
    val checked: Boolean = false,
    val action: String? = null,
    val argsJson: String = "{}",
    val confirm: Boolean = false,
    val url: String? = null,
    val fit: String = "cover",
    val columns: Int = 3,
    val widthDp: Int? = null,
    val heightDp: Int? = null,
    val fillWidth: Boolean = false,
    val fillHeight: Boolean = false,
    val weight: Boolean = false,
    val align: String? = null,
    val raw: JsonObject? = null,
)

object NodeParser {
    private val known = setOf("column","row","box","list","grid","text","button","image",
        "checkbox","switch","radio","progress","clock","timer","spacer","divider","canvas")

    fun parse(json: String): Node {
        val root = Json.parseToJsonElement(json).jsonObject
        var count = 0
        fun node(o: JsonObject, depth: Int): Node {
            require(depth <= 8) { "Pohon node lebih dari 8 tingkat" }
            require(++count <= 100) { "Lebih dari 100 node" }
            val type = o["type"]?.jsonPrimitive?.contentOrNull
                ?: throw IllegalArgumentException("Node tanpa type")
            require(type in known) { "Node tidak dikenal: $type" }
            val kids = (o["children"] as? JsonArray)?.map { node(it.jsonObject, depth + 1) }
                ?: emptyList()
            if (type in setOf("column","row","box")) require(kids.size <= 10) { "$type maksimal 10 anak" }
            if (type in setOf("list","grid")) {
                require(kids.size <= 50) { "$type maksimal 50 anak" }
                require(kids.none { it.type in setOf("list","grid") }) { "list/grid tidak boleh bersarang" }
            }
            if (type == "canvas") {
                val shapes = (o["shapes"] as? JsonArray)?.size ?: 0
                require(shapes <= 200) { "Canvas maksimal 200 bentuk" }
            }
            fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull
            fun i(k: String, d: Int) = o[k]?.jsonPrimitive?.intOrNull ?: d
            fun f(k: String, d: Float) = o[k]?.jsonPrimitive?.floatOrNull ?: d
            val onClick = o["onClick"] as? JsonObject
            val wEl = o["width"]; val hEl = o["height"]
            return Node(
                type = type, text = s("text"), children = kids,
                fontSize = i("fontSize", 16),
                bold = s("fontWeight") in setOf("bold","medium"),
                italic = o["italic"]?.jsonPrimitive?.booleanOrNull ?: false,
                color = s("color"), background = s("background"),
                cornerRadius = i("cornerRadius", 0),
                padding = (o["padding"] as? JsonPrimitive)?.intOrNull ?: 0,
                value = f("value", 0f), max = f("max", 1f),
                checked = o["checked"]?.jsonPrimitive?.booleanOrNull ?: false,
                action = onClick?.get("action")?.jsonPrimitive?.contentOrNull,
                argsJson = (onClick?.get("args") ?: JsonObject(emptyMap())).toString(),
                confirm = onClick?.get("confirm")?.jsonPrimitive?.booleanOrNull ?: false,
                url = s("url"), fit = s("fit") ?: "cover",
                columns = i("columns", 3).coerceIn(2, 5),
                widthDp = (wEl as? JsonPrimitive)?.intOrNull,
                heightDp = (hEl as? JsonPrimitive)?.intOrNull,
                fillWidth = s("width") == "fill", fillHeight = s("height") == "fill",
                weight = o["weight"]?.jsonPrimitive?.booleanOrNull ?: false,
                align = s("align") ?: s("textAlign"),
                raw = o,
            )
        }
        return node(root, 1)
    }
}

val contohManual: Node = NodeParser.parse("""
{"type":"column","padding":16,"cornerRadius":24,"background":"#0E4D3E","children":[
 {"type":"text","text":"Widget Skrip","fontSize":22,"fontWeight":"bold","color":"#FFFFFF"},
 {"type":"text","text":"Pilih widget dari pustaka","fontSize":14,"color":"#CFE8DD"}]}
""".trimIndent())
