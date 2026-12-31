package vn.deadline.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import vn.deadline.app.core.GrowthStage

/** Số cánh, độ rộng và độ dài cánh của mỗi loài, theo mockup. */
private val species = mapOf("school" to Triple(5, 7f, 11f), "study" to Triple(8, 4f, 12f), "project" to Triple(6, 6f, 13f),
    "work" to Triple(4, 8f, 10f), "health" to Triple(10, 3f, 11f), "personal" to Triple(5, 9f, 9f))
private val tops = listOf(84, 66, 48, 30, 26)

private fun leaf(y: Int, d: Int, k: Float) = "M50 ${y}q${d * 6 * k} ${-13 * k} ${d * 22 * k} ${-11 * k}q${-d * 4 * k} ${14 * k} ${-d * 22 * k} ${11 * k}z"
private fun parse(d: String) = PathParser().parsePathString(d).toPath()

@Composable
fun Plant(key: String?, stage: GrowthStage, modifier: Modifier) {
    val k = colors
    val st = stage.ordinal
    val (n, rx, ry) = species[key] ?: species.getValue("personal")
    val stem = remember(st) { parse("M50 90Q47 ${(90 + tops[st]) / 2} 50 ${tops[st]}") }
    val leaves = remember(st) {
        buildList {
            if (st == 1) { add(leaf(68, 1, .6f)); add(leaf(68, -1, .6f)) }
            if (st >= 2) { add(leaf(78, 1, 1f)); add(leaf(74, -1, .9f)); add(leaf(62, 1, .8f)); add(leaf(56, -1, .7f)) }
        }.map(::parse)
    }
    val green = k.cat("health").strong
    val petal = k.cat(key).strong
    Canvas(modifier) {
        scale(size.minDimension / 100f, Offset.Zero) {
            fun DrawScope.oval(x: Float, y: Float, a: Float, b: Float, c: androidx.compose.ui.graphics.Color) = drawOval(c, Offset(x - a, y - b), Size(a * 2, b * 2))
            oval(50f, 91f, 24f, 4f, k.line)
            if (st == 0) { oval(50f, 87f, 5f, 4f, k.muted); return@scale }
            drawPath(stem, green, style = Stroke(3.5f, cap = StrokeCap.Round))
            leaves.forEach { drawPath(it, green) }
            if (st == 3) oval(50f, 27f, 7f, 10f, petal)
            if (st == 4) {
                val y = 26 - ry * .8f
                for (i in 0 until n) rotate(360f / n * i, Offset(50f, 26f)) {
                    oval(50f, y, rx, ry, petal)
                    drawOval(k.background, Offset(50 - rx, y - ry), Size(rx * 2, ry * 2), style = Stroke(1f))
                }
                oval(50f, 26f, 5f, 5f, k.surface)
            }
        }
    }
}
