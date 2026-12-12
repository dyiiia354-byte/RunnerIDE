package com.runner.ide.ui.components

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale
import org.json.JSONObject
import kotlin.math.max

/** Тип встроенного графика в Rich-блоке ответа модели. */
enum class RichChartType {
    LINE,
    BAR,
    PIE
}

/** Разобранная спецификация графика из JSON-блока (`chart` / `json-chart`). */
data class RichChartSpec(
    val type: RichChartType,
    val title: String,
    val labels: List<String>,
    val values: List<Double>,
    val unit: String = ""
)

/**
 * Разбирает JSON-блок графика формата:
 * ```json
 * {
 *   "type": "bar", // "line" | "bar" | "pie"
 *   "title": "Продажи",
 *   "labels": ["Пн", "Вт", "Ср"],
 *   "values": [12, 19, 15],
 *   "unit": "шт"
 * }
 * ```
 * Также поддерживает формат `data: [{"label": "...", "value": 10}, ...]`.
 */
fun parseRichChartSpec(rawJson: String): RichChartSpec? {
    val trimmed = rawJson.trim()
    if (!trimmed.startsWith("{")) return null
    return try {
        val obj = JSONObject(trimmed)
        val typeStr = obj.optString("type").trim().lowercase()
        val type = when (typeStr) {
            "line" -> RichChartType.LINE
            "bar", "column" -> RichChartType.BAR
            "pie", "donut" -> RichChartType.PIE
            else -> return null
        }
        val title = obj.optString("title").trim()
        val unit = obj.optString("unit").trim()

        val labels = ArrayList<String>()
        val values = ArrayList<Double>()

        val dataArr = obj.optJSONArray("data")
        if (dataArr != null && dataArr.length() > 0) {
            for (i in 0 until dataArr.length()) {
                val item = dataArr.optJSONObject(i) ?: continue
                val v = item.optDouble("value", Double.NaN)
                if (v.isNaN() || v.isInfinite()) continue
                val lbl = item.optString("label").ifBlank { item.optString("name", "#${i + 1}") }
                labels.add(lbl)
                values.add(v)
            }
        } else {
            val labelsArr = obj.optJSONArray("labels")
            val valuesArr = obj.optJSONArray("values")
            if (valuesArr != null && valuesArr.length() > 0) {
                for (i in 0 until valuesArr.length()) {
                    val v = valuesArr.optDouble(i, Double.NaN)
                    if (v.isNaN() || v.isInfinite()) continue
                    val lbl = labelsArr?.optString(i)?.takeIf { it.isNotBlank() } ?: "#${i + 1}"
                    labels.add(lbl)
                    values.add(v)
                }
            }
        }

        if (values.isEmpty()) return null
        RichChartSpec(
            type = type,
            title = title.ifBlank {
                when (type) {
                    RichChartType.LINE -> "График (Line)"
                    RichChartType.BAR -> "Диаграмма (Bar)"
                    RichChartType.PIE -> "Круговая диаграмма (Pie)"
                }
            },
            labels = labels,
            values = values,
            unit = unit
        )
    } catch (_: Exception) {
        null
    }
}

private val CHART_PALETTE = listOf(
    Color(0xFF4F8FF7),
    Color(0xFF34C759),
    Color(0xFFFF9F0A),
    Color(0xFFAF52DE),
    Color(0xFFFF453A),
    Color(0xFF5AC8FA),
    Color(0xFFFFD60A)
)

/** Встроенная карточка графика (line / bar / pie) внутри MarkdownView. */
@Composable
fun RichChartBlockCard(
    spec: RichChartSpec,
    rawJson: String,
    modifier: Modifier = Modifier
) {
    var showRaw by remember { mutableStateOf(false) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

    Surface(
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = spec.title,
                    fontSize = TypeScale.label,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(onClick = { showRaw = !showRaw }) {
                    Text(if (showRaw) "График" else "JSON", fontSize = 11.sp)
                }
            }

            if (showRaw) {
                Text(
                    text = rawJson,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                when (spec.type) {
                    RichChartType.BAR -> BarChartCanvas(spec, primaryColor, gridColor)
                    RichChartType.LINE -> LineChartCanvas(spec, primaryColor, gridColor)
                    RichChartType.PIE -> PieChartCanvas(spec)
                }
            }
        }
    }
}

@Composable
private fun BarChartCanvas(
    spec: RichChartSpec,
    barColor: Color,
    gridColor: Color
) {
    val maxVal = max(spec.values.maxOrNull() ?: 1.0, 0.0001)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .padding(vertical = 6.dp)
    ) {
        val count = spec.values.size
        val slotW = size.width / count.coerceAtLeast(1)
        val barW = (slotW * 0.58f).coerceIn(10f, 56f)

        // 3 горизонтальных линии сетки
        for (i in 0..2) {
            val y = size.height * (i / 2f)
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }

        spec.values.forEachIndexed { idx, value ->
            val ratio = (value.coerceAtLeast(0.0) / maxVal).toFloat().coerceIn(0f, 1f)
            val barH = (size.height * ratio).coerceAtLeast(4f)
            val left = idx * slotW + (slotW - barW) / 2f
            val top = size.height - barH
            drawRoundRect(
                color = CHART_PALETTE[idx % CHART_PALETTE.size].takeIf { count <= 7 } ?: barColor,
                topLeft = Offset(left, top),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(6f, 6f)
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        spec.labels.forEachIndexed { idx, label ->
            val v = spec.values.getOrNull(idx) ?: 0.0
            val formatted = if (v == v.toLong().toDouble()) v.toLong().toString() else "%.1f".format(v)
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$formatted${if (spec.unit.isNotBlank()) " ${spec.unit}" else ""}",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun LineChartCanvas(
    spec: RichChartSpec,
    lineColor: Color,
    gridColor: Color
) {
    val minVal = spec.values.minOrNull() ?: 0.0
    val maxVal = spec.values.maxOrNull() ?: 1.0
    val span = max(maxVal - minVal, 0.0001)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .padding(vertical = 8.dp, horizontal = 8.dp)
    ) {
        for (i in 0..2) {
            val y = size.height * (i / 2f)
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }

        val count = spec.values.size
        val stepX = if (count > 1) size.width / (count - 1) else 0f
        val path = Path()
        val points = ArrayList<Offset>(count)

        spec.values.forEachIndexed { idx, v ->
            val x = if (count == 1) size.width / 2f else idx * stepX
            val norm = ((v - minVal) / span).toFloat().coerceIn(0f, 1f)
            val y = size.height - norm * (size.height - 16f) - 8f
            val pt = Offset(x, y)
            points.add(pt)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }

        if (points.size >= 2) {
            drawPath(
                path = path,
                color = lineColor,
                style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        points.forEach { pt ->
            drawCircle(color = lineColor, radius = 6f, center = pt)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        spec.labels.forEachIndexed { idx, label ->
            if (spec.labels.size <= 6 || idx == 0 || idx == spec.labels.lastIndex || idx == spec.labels.size / 2) {
                Text(
                    text = label,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun PieChartCanvas(spec: RichChartSpec) {
    val total = spec.values.sumOf { it.coerceAtLeast(0.0) }.coerceAtLeast(0.0001)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Canvas(modifier = Modifier.size(120.dp)) {
            var startAngle = -90f
            spec.values.forEachIndexed { idx, v ->
                val sweep = ((v.coerceAtLeast(0.0) / total) * 360.0).toFloat()
                drawArc(
                    color = CHART_PALETTE[idx % CHART_PALETTE.size],
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = true
                )
                startAngle += sweep
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            spec.labels.forEachIndexed { idx, label ->
                val v = spec.values.getOrNull(idx)?.coerceAtLeast(0.0) ?: 0.0
                val pct = (v / total * 100.0).toInt()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(CHART_PALETTE[idx % CHART_PALETTE.size])
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "$label — $pct%",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** Встроенный рендер SVG-иллюстрации внутри ответа модели. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InlineSvgBlockCard(
    svgMarkup: String,
    modifier: Modifier = Modifier
) {
    var showCode by remember { mutableStateOf(false) }
    val htmlDoc = remember(svgMarkup) {
        """
        <!DOCTYPE html>
        <html><head>
        <meta name="viewport" content="width=device-width, initial-scale=1.0">
        <style>
          html, body { margin: 0; padding: 8px; background: transparent; display: flex; justify-content: center; align-items: center; }
          svg { max-width: 100%; max-height: 220px; width: auto; height: auto; }
        </style>
        </head><body>$svgMarkup</body></html>
        """.trimIndent()
    }

    Surface(
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "SVG-иллюстрация",
                    fontSize = TypeScale.label,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { showCode = !showCode }) {
                    Text(if (showCode) "Превью" else "Код", fontSize = 11.sp)
                }
            }
            if (showCode) {
                Text(
                    text = svgMarkup,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            settings.javaScriptEnabled = false
                            settings.allowFileAccess = false
                            settings.loadWithOverviewMode = true
                            settings.useWideViewPort = true
                            loadDataWithBaseURL(null, htmlDoc, "text/html", "UTF-8", null)
                        }
                    },
                    update = { view ->
                        view.loadDataWithBaseURL(null, htmlDoc, "text/html", "UTF-8", null)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                )
            }
        }
    }
}
