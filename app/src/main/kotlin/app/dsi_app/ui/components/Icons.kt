package app.dsi_app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Stroke icons drawn from the mockup SVGs (24x24 grid, round caps); tinted by the caller. */
private fun icon(name: String, width: Float = 1.9f, block: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block,
        )
    }.build()

object DsiIcons {
    val Back = icon("back", 2f) { moveTo(15f, 6f); lineTo(9f, 12f); lineTo(15f, 18f) }
    val Close = icon("close", 2f) { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) }
    val Plus = icon("plus", 2.2f) { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) }
    val ChevronDown = icon("chevronDown", 2f) { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }
    val ChevronRight = icon("chevronRight", 2f) { moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f) }
    val Check = icon("check", 3f) { moveTo(5f, 12f); lineTo(10f, 17f); lineTo(19f, 7f) }
    val Search = icon("search", 2f) {
        moveTo(18f, 11f); arcTo(7f, 7f, 0f, true, true, 4f, 11f); arcTo(7f, 7f, 0f, true, true, 18f, 11f)
        moveTo(20f, 20f); lineTo(16.5f, 16.5f)
    }
    val Refresh = icon("refresh", 1.8f) {
        moveTo(20f, 11f); arcTo(8f, 8f, 0f, false, false, 5.7f, 6.1f); lineTo(4f, 8f)
        moveTo(4f, 4f); lineTo(4f, 8f); lineTo(8f, 8f)
        moveTo(4f, 13f); arcTo(8f, 8f, 0f, false, false, 18.3f, 17.9f); lineTo(20f, 16f)
        moveTo(20f, 20f); lineTo(20f, 16f); lineTo(16f, 16f)
    }
    val Settings = icon("settings", 1.8f) {
        moveTo(4f, 7f); lineTo(14f, 7f); moveTo(18f, 7f); lineTo(20f, 7f)
        moveTo(4f, 17f); lineTo(8f, 17f); moveTo(12f, 17f); lineTo(20f, 17f)
        moveTo(18f, 7f); arcTo(2f, 2f, 0f, true, true, 14f, 7f); arcTo(2f, 2f, 0f, true, true, 18f, 7f)
        moveTo(12f, 17f); arcTo(2f, 2f, 0f, true, true, 8f, 17f); arcTo(2f, 2f, 0f, true, true, 12f, 17f)
    }
    val Edit = icon("edit", 1.8f) { moveTo(4f, 20f); lineTo(8f, 20f); lineTo(19f, 9f); lineTo(15f, 5f); lineTo(4f, 16f); close() }
    val File = icon("file", 1.8f) {
        moveTo(6f, 3f); lineTo(14f, 3f); lineTo(19f, 8f); lineTo(19f, 21f); lineTo(6f, 21f); close()
        moveTo(14f, 3f); lineTo(14f, 8f); lineTo(19f, 8f)
    }
    val Camera = icon("camera", 1.8f) {
        moveTo(4f, 8f); lineTo(7f, 8f); lineTo(9f, 5f); lineTo(15f, 5f); lineTo(17f, 8f); lineTo(20f, 8f); lineTo(20f, 19f); lineTo(4f, 19f); close()
        moveTo(15.5f, 13f); arcTo(3.5f, 3.5f, 0f, true, true, 8.5f, 13f); arcTo(3.5f, 3.5f, 0f, true, true, 15.5f, 13f)
    }
    val Trash = icon("trash", 1.8f) {
        moveTo(4f, 7f); lineTo(20f, 7f); moveTo(9f, 7f); lineTo(9f, 4f); lineTo(15f, 4f); lineTo(15f, 7f)
        moveTo(6f, 7f); lineTo(7f, 20f); lineTo(17f, 20f); lineTo(18f, 7f)
    }
    val Key = icon("key", 2f) {
        moveTo(11f, 8f); arcTo(4f, 4f, 0f, true, true, 3f, 8f); arcTo(4f, 4f, 0f, true, true, 11f, 8f)
        moveTo(10f, 11f); lineTo(20f, 21f); moveTo(16f, 17f); lineTo(19f, 14f)
    }
    val Warning = icon("warning", 2f) {
        moveTo(12f, 3.5f); lineTo(21.5f, 20f); lineTo(2.5f, 20f); close()
        moveTo(12f, 10f); lineTo(12f, 14.5f); moveTo(12f, 17.2f); lineTo(12f, 17.21f)
    }
    val Qr = icon("qr", 2f) {
        moveTo(4f, 4f); lineTo(10f, 4f); lineTo(10f, 10f); lineTo(4f, 10f); close()
        moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 10f); lineTo(14f, 10f); close()
        moveTo(4f, 14f); lineTo(10f, 14f); lineTo(10f, 20f); lineTo(4f, 20f); close()
        moveTo(14f, 14f); lineTo(14f, 14.01f); moveTo(20f, 14f); lineTo(20f, 14.01f); moveTo(17f, 17f); lineTo(17f, 17.01f); moveTo(14f, 20f); lineTo(20f, 20f)
    }
    val More = icon("more", 3f) { moveTo(12f, 5f); lineTo(12f, 5.01f); moveTo(12f, 12f); lineTo(12f, 12.01f); moveTo(12f, 19f); lineTo(12f, 19.01f) }
    val Lines = icon("lines", 2f) { moveTo(4f, 6f); lineTo(20f, 6f); moveTo(4f, 12f); lineTo(20f, 12f); moveTo(4f, 18f); lineTo(14f, 18f) }
    val People = icon("people", 2f) {
        moveTo(12.5f, 8f); arcTo(3.5f, 3.5f, 0f, true, true, 5.5f, 8f); arcTo(3.5f, 3.5f, 0f, true, true, 12.5f, 8f)
        moveTo(2.5f, 20f); curveTo(3.3f, 16.5f, 5.9f, 14.5f, 9f, 14.5f); curveTo(12.1f, 14.5f, 14.7f, 16.5f, 15.5f, 20f)
    }
}
