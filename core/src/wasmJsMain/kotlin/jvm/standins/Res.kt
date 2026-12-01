package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.dp
import org.xmlpull.v1.XmlPullParser

/*
 * The PC app's painterResource("drawable/x.xml") in the browser: its Android vector pictures (the server logos), kept
 * here as text and turned into vector images (paths, groups with translate and scale, strokes, linear gradients).
 */

private val files = mapOf(
        "drawable/ic_launcher_foreground.xml" to """<?xml version="1.0" encoding="utf-8"?>
<!-- Sonicwave: a row of equalizer bars cresting into a wave. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">

    <path android:pathData="M33,52 L39,52 L39,74 L33,74 Z M43,42 L49,42 L49,74 L43,74 Z M53,34 L59,34 L59,74 L53,74 Z M63,44 L69,44 L69,74 L63,74 Z M73,54 L79,54 L79,74 L73,74 Z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="linear"
                android:startX="30"
                android:startY="74"
                android:endX="80"
                android:endY="30">
                <item android:offset="0" android:color="#FF00A4DC" />
                <item android:offset="1" android:color="#FFC86BFA" />
            </gradient>
        </aapt:attr>
    </path>

    <path
        android:strokeColor="#FFFFFFFF"
        android:strokeWidth="3"
        android:strokeLineCap="round"
        android:fillColor="#00000000"
        android:pathData="M29,80 Q37,74 45,80 T61,80 T77,80 T85,78" />
</vector>
""",
        "drawable/ic_logo_emby.xml" to """<?xml version="1.0" encoding="utf-8"?>
<!-- The Emby logo, from Simple Icons (simpleicons.org), in Emby green. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#FF52B54B" android:pathData="M11.041 0c-.007 0-1.456 1.43-3.219 3.176L4.615 6.352l.512.513.512.512-2.819 2.791L0 12.961l1.83 1.848c1.006 1.016 2.438 2.46 3.182 3.209l1.351 1.359.508-.496c.28-.273.515-.498.524-.498.008 0 1.266 1.264 2.794 2.808L12.97 24l.187-.182c.23-.225 5.007-4.95 5.717-5.656l.52-.516-.502-.513c-.276-.282-.5-.52-.496-.53.003-.009 1.264-1.26 2.802-2.783 1.538-1.522 2.8-2.776 2.803-2.785.005-.012-3.617-3.684-6.107-6.193L17.65 4.6l-.505.505c-.279.278-.517.501-.53.497-.013-.005-1.27-1.267-2.793-2.805A449.655 449.655 0 0011.041 0zM9.223 7.367c.091.038 7.951 4.608 7.957 4.627.003.013-1.781 1.056-3.965 2.32a999.898 999.898 0 01-3.996 2.307c-.019.006-.026-1.266-.026-4.629 0-3.7.007-4.634.03-4.625Z" />
</vector>
""",
        "drawable/ic_logo_jellyfin.xml" to """<?xml version="1.0" encoding="utf-8"?>
<!-- The Jellyfin logo (jellyfin-ux branding/SVG/icon-transparent.svg), by the Jellyfin contributors, CC BY-SA 4.0. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="24dp" android:height="24dp" android:viewportWidth="512" android:viewportHeight="512">
    <path android:pathData="M256,201.6c-20.4,0 -86.2,119.3 -76.2,139.4s142.5,19.9 152.4,0S276.5,201.6 256,201.6z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear" android:startX="110.25" android:startY="213.3" android:endX="496.14" android:endY="436.09"
                android:startColor="#FFAA5CC3" android:endColor="#FF00A4DC" />
        </aapt:attr>
    </path>
    <path android:pathData="M256,23.3c-61.6,0 -259.8,359.4 -229.6,420.1s429.3,60 459.2,0S317.6,23.3 256,23.3zM406.5,390.8c-19.6,39.3 -281.1,39.8 -300.9,0s110.1,-275.3 150.4,-275.3S426.1,351.4 406.5,390.8z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear" android:startX="110.25" android:startY="213.3" android:endX="496.14" android:endY="436.09"
                android:startColor="#FFAA5CC3" android:endColor="#FF00A4DC" />
        </aapt:attr>
    </path>
</vector>
""",
        "drawable/ic_logo_plex.xml" to """<?xml version="1.0" encoding="utf-8"?>
<!-- Plex's chevron (the mark in its logo and app icon), from the Plex logo on Simple Icons (simpleicons.org), in Plex gold. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
    <group android:scaleX="2.7" android:scaleY="2.7" android:translateX="-39.49" android:translateY="-20.28">
        <path android:fillColor="#FFEBAF00" android:pathData="M19.142 15.29h-2.39l2.247-3.332-2.247-3.335h2.39l2.248 3.335-2.248 3.332Z" />
    </group>
</vector>
""",
        "drawable/ic_logo_subsonic.xml" to """<?xml version="1.0" encoding="utf-8"?>
<!-- Sonicwave's own mark for Navidrome and other Subsonic servers: a music note on a server (not any server's logo). -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#FF2E86DE" android:pathData="M5,2h14a3,3 0,0 1,3,3v14a3,3 0,0 1,-3,3h-14a3,3 0,0 1,-3,-3v-14a3,3 0,0 1,3,-3z" />
    <path android:fillColor="#FFFFFFFF" android:pathData="M15.5,5.5v8.1a2.9,2.9 0,1 1,-1.6,-2.6V8.2l-5,1.1v6.1a2.9,2.9 0,1 1,-1.6,-2.6V7.9z" />
</vector>
""",
)

@Composable
fun painterResource(resourcePath: String): Painter {
    val v = remember(resourcePath) { vectorOf(files[resourcePath] ?: EMPTY) }
    return rememberVectorPainter(v)
}

private const val EMPTY = """<vector android:width="1dp" android:height="1dp" android:viewportWidth="1" android:viewportHeight="1"></vector>"""

private fun color(s: String?): Color? {
    if (s == null || !s.startsWith("#")) return null
    val h = s.substring(1)
    val v = when (h.length) {
        3 -> ("FF" + h.map { "$it$it" }.joinToString("")).toLong(16)
        6 -> ("FF" + h).toLong(16)
        8 -> h.toLong(16)
        else -> return null
    }
    return Color(v.toInt())
}

private fun num(s: String?, def: Float = 0f) = s?.removeSuffix("dp")?.toFloatOrNull() ?: def

private fun vectorOf(xml: String): ImageVector {
    val p = XmlPullParser()
    p.setInput(xml.encodeToByteArray().inputStreamOf(), null)
    fun a(n: String) = p.getAttributeValue(null, "android:$n")
    var b: ImageVector.Builder? = null
    // A path's attributes, finished at its end tag (a gradient for it may come in between).
    var pathData: String? = null
    var fill: Brush? = null
    var stroke: Brush? = null
    var strokeW = 0f
    var cap = StrokeCap.Butt
    var gradTarget: String? = null
    var g = mutableMapOf<String, String>()
    val stops = ArrayList<Pair<Float, Color>>()
    while (true) {
        when (p.next()) {
            XmlPullParser.END_DOCUMENT -> break
            XmlPullParser.START_TAG -> when (p.name) {
                "vector" -> b = ImageVector.Builder(defaultWidth = num(a("width"), 24f).dp, defaultHeight = num(a("height"), 24f).dp,
                    viewportWidth = num(a("viewportWidth"), 24f), viewportHeight = num(a("viewportHeight"), 24f))
                "group" -> b?.addGroup(rotate = num(a("rotation")), pivotX = num(a("pivotX")), pivotY = num(a("pivotY")),
                    scaleX = num(a("scaleX"), 1f), scaleY = num(a("scaleY"), 1f), translationX = num(a("translateX")), translationY = num(a("translateY")))
                "path" -> {
                    pathData = a("pathData")
                    fill = color(a("fillColor"))?.let { SolidColor(it) }
                    stroke = color(a("strokeColor"))?.let { SolidColor(it) }
                    strokeW = num(a("strokeWidth"))
                    cap = when (a("strokeLineCap")) { "round" -> StrokeCap.Round; "square" -> StrokeCap.Square; else -> StrokeCap.Butt }
                }
                "aapt:attr" -> gradTarget = p.getAttributeValue(null, "name")
                "gradient" -> {
                    g = mutableMapOf()
                    for (k in listOf("startX", "startY", "endX", "endY", "startColor", "centerColor", "endColor", "type")) a(k)?.let { g[k] = it }
                    stops.clear()
                }
                "item" -> color(a("color"))?.let { stops += num(a("offset")) to it }
            }
            XmlPullParser.END_TAG -> when (p.name) {
                "gradient" -> {
                    val list = if (stops.isNotEmpty()) stops.toList() else listOfNotNull(color(g["startColor"])?.let { 0f to it }, color(g["centerColor"])?.let { 0.5f to it }, color(g["endColor"])?.let { 1f to it })
                    if (list.size >= 2) {
                        val brush = Brush.linearGradient(*list.toTypedArray(), start = Offset(num(g["startX"]), num(g["startY"])), end = Offset(num(g["endX"]), num(g["endY"])))
                        if (gradTarget == "android:strokeColor") stroke = brush else fill = brush
                    }
                }
                "path" -> {
                    val d = pathData
                    if (d != null) b?.addPath(pathData = addPathNodes(d), fill = fill, stroke = stroke, strokeLineWidth = strokeW, strokeLineCap = cap)
                    pathData = null
                }
                "group" -> b?.clearGroup()
            }
        }
    }
    return (b ?: ImageVector.Builder(defaultWidth = 1.dp, defaultHeight = 1.dp, viewportWidth = 1f, viewportHeight = 1f)).build()
}

private fun ByteArray.inputStreamOf(): java.io.InputStream = java.io.ByteArrayInputStream(this)
