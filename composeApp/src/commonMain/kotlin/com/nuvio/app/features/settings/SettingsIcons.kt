package com.nuvio.app.features.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Thin line icons, drawn on a 24 by 24 grid with one stroke width so that a column of them looks even. */
internal object SettingsIcons {
    val Account by lineIcon(circle(12f, 8.2f, 3.6f), "M4.8 20A7.2 7.2 0 0 1 19.2 20")
    val Advanced by lineIcon("M4 8H12.6M17.4 8H20M4 16H6.6M11.4 16H20", circle(15f, 8f, 2.4f), circle(9f, 16f, 2.4f))
    val Alarm by lineIcon(circle(12f, 13f, 7.2f), "M12 9V13L14.6 14.6M4 5.6L6.8 3.4M20 5.6L17.2 3.4")
    val Alert by lineIcon("M12 4.4L20.6 19H3.4ZM12 10V14M12 16.6V16.65")
    val Appearance by lineIcon("M12 3.6C8.6 7.8 6 10.9 6 14.2A6 6 0 0 0 18 14.2C18 10.9 15.4 7.8 12 3.6Z", "M9 14.6A3 3 0 0 0 11.6 17.4")
    val AppIcon by lineIcon(roundRect(4f, 4f, 20f, 20f, 4.6f), "M10 8.8L15 12L10 15.2Z")
    val Audio by lineIcon("M4 9.6H8L12.4 6V18L8 14.4H4Z", "M15.6 9A4.4 4.4 0 0 1 15.6 15M18 6.8A7.6 7.6 0 0 1 18 17.2")
    val AutoPlay by lineIcon("M13 3.6L5.4 13.4H11.2L10.4 20.4L18.6 10.2H12.4Z")
    val Bell by lineIcon("M6 16.5V11A6 6 0 0 1 18 11V16.5L19.6 18H4.4L6 16.5", "M10 21H14")
    val Book by lineIcon("M12 7C9.6 5.4 7 5 4 5V18C7 18 9.6 18.4 12 20C14.4 18.4 17 18 20 18V5C17 5 14.4 5.4 12 7V20")
    val Buffer by lineIcon("M5 6.6C5 5 8.1 4 12 4S19 5 19 6.6S15.9 9.2 12 9.2S5 8.2 5 6.6Z", "M5 6.6V17.4C5 19 8.1 20 12 20S19 19 19 17.4V6.6M5 12C5 13.6 8.1 14.6 12 14.6S19 13.6 19 12")
    val Bug by lineIcon("M8 10.4A4 4 0 0 1 16 10.4V15A4 4 0 0 1 8 15Z", "M9.4 6.8L7.8 4.6M14.6 6.8L16.2 4.6M8 12.6H4M16 12.6H20M8 16L4.8 18.4M16 16L19.2 18.4M12 11V19")
    val Card by lineIcon(roundRect(6f, 3.6f, 18f, 20.4f, 2.2f), "M9 16.6H15")
    val Collections by lineIcon("M7 7.4H17A1.6 1.6 0 0 1 18.6 9V20.4L12 16.6L5.4 20.4V9A1.6 1.6 0 0 1 7 7.4Z", "M7.6 4H16.4")
    val Compass by lineIcon(circle(12f, 12f, 8.2f), "M15.6 8.4L13.6 13.6L8.4 15.6L10.4 10.4Z")
    val ChevronDown by lineIcon("M6.4 9.4L12 15L17.6 9.4")
    val DataSaver by lineIcon("M6 19V13.5M12 19V5M18 19V9.5")
    val DetailPage by lineIcon(roundRect(4f, 4f, 20f, 20f, 2f), "M4 12.4H20M7.4 15.4H16.6M7.4 17.4H12")
    val Download by lineIcon("M12 4V15.4M7 10.5L12 15.5L17 10.5M5 20H19")
    val Edit by lineIcon("M4.6 19.4L5.4 15.6L15.6 5.4A2.1 2.1 0 0 1 18.6 8.4L8.4 18.6Z", "M13.6 7.4L16.6 10.4")
    val Extension by lineIcon("M5 8H9.4V6.8A2.1 2.1 0 0 1 13.6 6.8V8H17V12H18.2A2.1 2.1 0 0 1 18.2 16.2H17V20H5V16.2H5.8A2.1 2.1 0 0 0 5.8 12H5Z")
    val File by lineIcon("M13.6 3.6H7.4A1.8 1.8 0 0 0 5.6 5.4V18.6A1.8 1.8 0 0 0 7.4 20.4H16.6A1.8 1.8 0 0 0 18.4 18.6V8.4Z", "M13.6 3.6V8.4H18.4M8.8 12.6H15.2M8.8 16H13")
    val Film by lineIcon(roundRect(3.6f, 5f, 20.4f, 19f, 2f), "M8 5V19M16 5V19M3.6 9.6H8M3.6 14.4H8M16 9.6H20.4M16 14.4H20.4")
    val Globe by lineIcon(circle(12f, 12f, 8.2f), "M3.8 12H20.2M12 3.8C14.4 6 15.6 8.8 15.6 12S14.4 18 12 20.2C9.6 18 8.4 15.2 8.4 12S9.6 6 12 3.8Z")
    val Heart by lineIcon("M12 19.6C6.6 15.6 4 12.8 4 9.4A4.2 4.2 0 0 1 12 7.4A4.2 4.2 0 0 1 20 9.4C20 12.8 17.4 15.6 12 19.6Z")
    val History by lineIcon("M4.6 9.4A8 8 0 1 1 4 12.6", "M4.2 5V9.6H8.8M12 8V12.4L15 14.2")
    val Home by lineIcon("M4.4 11L12 4.4L19.6 11M6.4 9.4V19.4H17.6V9.4", "M10 19.4V14.4H14V19.4")
    val Incognito by lineIcon("M3 12C5.4 8 8.4 6 12 6S18.6 8 21 12C18.6 16 15.6 18 12 18S5.4 16 3 12Z", "M5 19.5L19 4.5")
    val Info by lineIcon(circle(12f, 12f, 8.2f), "M12 11.2V16M12 8V8.05")
    val Key by lineIcon(circle(8.4f, 15.6f, 3.9f), "M11.2 12.8L19.4 4.6M16 8L18.8 10.8M13.6 10.4L15.4 12.2")
    val Layout by lineIcon(roundRect(4f, 4f, 10.3f, 20f, 1.6f), roundRect(14f, 4f, 20f, 10.5f, 1.6f), roundRect(14f, 14.2f, 20f, 20f, 1.6f))
    val Link by lineIcon("M10 14A4 4 0 0 0 15.7 14L18.7 11A4 4 0 0 0 13 5.3L11.8 6.5", "M14 10A4 4 0 0 0 8.3 10L5.3 13A4 4 0 0 0 11 18.7L12.2 17.5")
    val Moon by lineIcon("M19.4 14.2A7.8 7.8 0 1 1 9.8 4.6A6.2 6.2 0 0 0 19.4 14.2Z")
    val NavigationBar by lineIcon(roundRect(6f, 3.4f, 18f, 20.6f, 2.4f), "M6 16.4H18M9.2 18.5V18.55M12 18.5V18.55M14.8 18.5V18.55")
    val Party by lineIcon(circle(9f, 8.6f, 3.2f), "M3.4 19A5.6 5.6 0 0 1 14.6 19M15.6 5.8A3.1 3.1 0 0 1 15.6 11.6M17.4 14.2A5.6 5.6 0 0 1 20.8 19")
    val Play by lineIcon("M8 5.4L18.4 12L8 18.6Z")
    val Screen by lineIcon(roundRect(3.6f, 5f, 20.4f, 16f, 2f), "M9 20H15")
    val Search by lineIcon(circle(11f, 11f, 6.4f), "M15.8 15.8L20 20")
    val Server by lineIcon(roundRect(4f, 4.6f, 20f, 11f, 1.8f), roundRect(4f, 13f, 20f, 19.4f, 1.8f), "M7.4 7.8V7.85M7.4 16.2V16.25")
    val Share by lineIcon(circle(17f, 6f, 2.4f), circle(7f, 12f, 2.4f), circle(17f, 18f, 2.4f), "M9.1 10.8L14.9 7.2M9.1 13.2L14.9 16.8")
    val Shield by lineIcon("M12 3.8L18.8 6.4V11.4C18.8 15.8 16 18.8 12 20.4C8 18.8 5.2 15.8 5.2 11.4V6.4Z", "M9.2 12L11.2 14L15 9.8")
    val Skip by lineIcon("M6 6L14 12L6 18ZM18 6V18")
    val Star by lineIcon("M12 4.2L14.4 9.1L19.8 9.9L15.9 13.7L16.8 19.1L12 16.5L7.2 19.1L8.1 13.7L4.2 9.9L9.6 9.1Z")
    val Streams by lineIcon("M4 6.4H4.05M4 12H4.05M4 17.6H4.05M8 6.4H20M8 12H20M8 17.6H15")
    val Subtitles by lineIcon(roundRect(3.6f, 5.4f, 20.4f, 18.6f, 2.4f), "M7.4 14.6H11.4M14 14.6H16.6")
    val Swap by lineIcon("M7.5 19V5.4M4 9L7.5 5.2L11 9M16.5 5V18.6M13 15L16.5 18.8L20 15")
    val Test by lineIcon("M4.4 11.6L19.6 4.6L13.6 19.8L11.2 13.2Z", "M11.2 13.2L19.6 4.6")
    val Tracking by lineIcon(circle(12f, 12f, 8.2f), "M8.4 12.3L11 14.8L15.8 9.6")
    val Trash by lineIcon("M4.6 6.8H19.4M9.4 6.8V4.4H14.6V6.8M6.6 6.8L7.4 19.6H16.6L17.4 6.8M10.4 10.6V16M13.6 10.6V16")
    val UpNext by lineIcon("M4.4 6.4L11 12L4.4 17.6ZM12.4 6.4L19 12L12.4 17.6Z")
    val Update by lineIcon("M19.4 11A7.6 7.6 0 0 0 5.6 8M4.6 13A7.6 7.6 0 0 0 18.4 16", "M5.2 4.2V8.2H9.2M18.8 19.8V15.8H14.8")
}

private const val STROKE_WIDTH = 1.75f

private fun lineIcon(vararg paths: String): Lazy<ImageVector> = lazy {
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        paths.forEach { path ->
            addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = STROKE_WIDTH,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()
}

private fun circle(x: Float, y: Float, radius: Float): String =
    "M${x - radius} ${y}A$radius $radius 0 1 1 ${x + radius} ${y}A$radius $radius 0 1 1 ${x - radius} ${y}Z"

private fun roundRect(left: Float, top: Float, right: Float, bottom: Float, radius: Float): String {
    val arc = "A$radius $radius 0 0 1"
    return "M${left + radius} ${top}H${right - radius}$arc $right ${top + radius}V${bottom - radius}$arc ${right - radius} $bottom" +
        "H${left + radius}$arc $left ${bottom - radius}V${top + radius}$arc ${left + radius} ${top}Z"
}
