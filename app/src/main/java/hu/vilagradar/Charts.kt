package hu.vilagradar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun Gauge(value: Double, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.semantics { contentDescription = pct(value) }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val thickness = 10.dp.toPx()
            val inset = thickness * 0.8f
            val ring = Size(size.width - 2 * inset, size.height - 2 * inset)
            drawCircle(Line.copy(alpha = 0.6f), radius = size.minDimension / 2 - 1.dp.toPx(), style = Stroke(1.dp.toPx()))
            drawCircle(Line.copy(alpha = 0.6f), radius = size.minDimension * 0.31f, style = Stroke(1.dp.toPx()))
            drawArc(Track, 138f, 264f, false, Offset(inset, inset), ring, style = Stroke(thickness, cap = StrokeCap.Round))
            drawArc(color, 138f, 264f * (value.coerceIn(0.0, 100.0) / 100).toFloat(),
                false, Offset(inset, inset), ring, style = Stroke(thickness, cap = StrokeCap.Round))
        }
        NumberText(pct(value), color, large = true)
    }
}

@Composable
internal fun RiskScale(value: Double?, personal: Double?, settings: Settings, modifier: Modifier) {
    Canvas(modifier) {
        val center = size.height / 2
        val yellow = size.width * settings.yellow / 100
        val red = size.width * settings.red / 100
        val width = size.height.coerceAtMost(9.dp.toPx())
        drawLine(Green.copy(alpha = 0.50f), Offset(0f, center), Offset(yellow, center), width)
        drawLine(Yellow.copy(alpha = 0.55f), Offset(yellow, center), Offset(red, center), width)
        drawLine(Red.copy(alpha = 0.50f), Offset(red, center), Offset(size.width, center), width)
        value?.let { drawCircle(Yellow, width * 0.45f, Offset(size.width * it.toFloat() / 100, center)) }
        personal?.let {
            val x = size.width * it.toFloat() / 100
            drawLine(Foreground, Offset(x, center), Offset(x, size.height), 1.5.dp.toPx())
        }
    }
}

@Composable
internal fun Bar(value: Double, color: Color, modifier: Modifier = Modifier.fillMaxWidth()) {
    val fraction = (value / 100.0).coerceIn(0.0, 1.0).toFloat()
    Box(modifier.height(6.dp).background(Track, RoundedCornerShape(6.dp))) {
        if (fraction > 0) Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(color, RoundedCornerShape(6.dp)))
    }
}

@Composable
internal fun HistoryChart(points: List<HistoryPoint>, settings: Settings, alerts: List<Alert>) {
    if (points.isEmpty()) return
    val first = points.first().time.toEpochMilli()
    val last = points.last().time.toEpochMilli()
    val span = (last - first).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.height(152.dp), verticalArrangement = Arrangement.SpaceBetween) {
            listOf("100", "75", "50", "25", "0").forEach { Caption(it) }
        }
        Canvas(Modifier.weight(1f).height(152.dp).padding(vertical = 6.dp)
            .semantics { contentDescription = "Globális és személyes trend, ${points.size} mérés" }) {
            fun x(time: Long) = if (first == last) size.width / 2 else size.width * ((time - first).toDouble() / span).toFloat()
            fun y(value: Double) = size.height * (1f - (value / 100).toFloat())
            val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
            for (step in 0..4) {
                val value = y(step * 25.0)
                drawLine(Line, Offset(0f, value), Offset(size.width, value), 1.dp.toPx(), pathEffect = dash)
            }
            listOf(settings.yellow to Yellow, settings.red to Red).forEach { (limit, color) ->
                drawLine(color.copy(alpha = 0.75f), Offset(0f, y(limit.toDouble())),
                    Offset(size.width, y(limit.toDouble())), 1.dp.toPx(), pathEffect = dash)
            }
            val global = points.map { Offset(x(it.time.toEpochMilli()), y(it.global)) }
            val personal = points.map { Offset(x(it.time.toEpochMilli()), y(it.personal)) }
            if (points.size > 1) {
                val fill = Path().apply {
                    moveTo(global.first().x, size.height)
                    global.forEach { lineTo(it.x, it.y) }
                    lineTo(global.last().x, size.height)
                    close()
                }
                drawPath(fill, Green.copy(alpha = 0.13f))
                global.zipWithNext().forEach { (a, b) -> drawLine(Green, a, b, 2.dp.toPx()) }
                personal.zipWithNext().forEach { (a, b) -> drawLine(Muted, a, b, 1.dp.toPx(), pathEffect = dash) }
            }
            drawCircle(Green, 3.dp.toPx(), global.last())
            drawCircle(Muted, 2.dp.toPx(), personal.last())
            alerts.filter { it.time.toEpochMilli() in first..last }.forEach { alert ->
                drawCircle(if (alert.red) Red else Yellow, 4.dp.toPx(), Offset(x(alert.time.toEpochMilli()), y(alert.value)))
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Caption(date(points.first().time))
        if (first != last) Caption(date(points.last().time))
    }
}

@Composable
internal fun PillarRadar(values: List<Int>) {
    Box(Modifier.fillMaxWidth().height(192.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(154.dp).semantics { contentDescription = "Pillérdiagram: ${values.joinToString()}" }) {
            val radius = size.minDimension / 2 - 3.dp.toPx()
            fun point(index: Int, magnitude: Float): Offset {
                val angle = -PI / 2 + index * 2 * PI / 5
                return center + Offset((cos(angle) * radius * magnitude).toFloat(), (sin(angle) * radius * magnitude).toFloat())
            }
            fun polygon(points: List<Offset>): Path = Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
                close()
            }
            for (ring in 1..4) drawPath(polygon((0..4).map { point(it, ring / 4f) }), Line, style = Stroke(1.dp.toPx()))
            for (index in 0..4) drawLine(Line, center, point(index, 1f), 1.dp.toPx())
            val points = values.mapIndexed { index, value -> point(index, value / 100f) }
            drawPath(polygon(points), Green.copy(alpha = 0.22f))
            drawPath(polygon(points), Green, style = Stroke(2.dp.toPx()))
            points.forEach { drawCircle(Green, 3.dp.toPx(), it) }
        }
        Caption("Nagyhatalom", modifier = Modifier.align(Alignment.TopCenter))
        Caption("Diplomácia", modifier = Modifier.align(Alignment.CenterStart))
        Caption("Konfliktus", modifier = Modifier.align(Alignment.CenterEnd))
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.70f), horizontalArrangement = Arrangement.SpaceBetween) {
            Caption("Gazdaság")
            Caption("Katonai")
        }
    }
}

@Composable
internal fun Sparkline(values: List<Int>, color: Color) {
    if (values.size < 2) return
    Canvas(Modifier.size(46.dp, 16.dp)) {
        val min = values.min()
        val max = values.max()
        val span = (max - min).coerceAtLeast(4)
        val points = values.mapIndexed { index, value ->
            Offset(size.width * index / values.lastIndex, size.height * (0.8f - 0.6f * (value - min) / span))
        }
        points.zipWithNext().forEach { (a, b) -> drawLine(color, a, b, 1.dp.toPx()) }
        drawCircle(color, 2.dp.toPx(), points.last())
    }
}
