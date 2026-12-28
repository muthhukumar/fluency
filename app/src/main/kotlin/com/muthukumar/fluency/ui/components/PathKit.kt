package com.muthukumar.fluency.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muthukumar.fluency.design.Sefira
import com.muthukumar.fluency.domain.TopicState
import com.muthukumar.fluency.domain.TopicProgress

/** What a topic's state is called on every screen. */
val TopicState.label: String
    get() = when (this) {
        TopicState.UNTESTED -> "Not asked yet"
        TopicState.GAP -> "Gap"
        TopicState.GROWING -> "Right so far"
        TopicState.SOLID -> "Solid"
    }

val TopicState.color: Color
    get() = when (this) {
        TopicState.UNTESTED -> Sefira.SurfaceHighest
        TopicState.GAP -> Sefira.Rose
        TopicState.GROWING -> Sefira.Green.copy(alpha = 0.4f)
        TopicState.SOLID -> Sefira.Green
    }

@Composable
fun TopicDot(state: TopicState, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.36f)).background(state.color))
}

/** One dot for every topic of a level, in the order of the path. */
@Composable
fun TopicDots(topics: List<TopicProgress>, modifier: Modifier = Modifier) {
    val said = TopicState.entries.reversed().mapNotNull { s -> topics.count { it.state == s }.takeIf { it > 0 }?.let { "$it ${s.label.lowercase()}" } }
    FlowRow(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = said.joinToString(", ") },
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp),
    ) { topics.forEach { TopicDot(it.state) } }
}

/** What the colours of the dots mean. */
@Composable
fun TopicLegend(modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TopicState.entries.reversed().forEach { Legend(it.color, it.label) }
    }
}

@Composable
fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = Sefira.TextDim)
    }
}

/**
 * One small square for each of [ids]: green when it was right last time, red when it was wrong, dark when it
 * hasn't come up yet. Drawn on one canvas, because a level can have thousands.
 */
@Composable
fun Squares(ids: List<Int>, seen: Map<Int, Boolean>, modifier: Modifier = Modifier, width: Dp) {
    val cell = if (ids.size > 600) 7.dp else 9.dp
    val gap = 2.dp
    val perRow = (width / cell).toInt().coerceAtLeast(1)
    val rows = (ids.size + perRow - 1) / perRow
    val right = ids.count { seen[it] == true }
    val wrong = ids.count { seen[it] == false }
    val step = with(LocalDensity.current) { cell.toPx() }
    Spacer(
        modifier.width(width).height(cell * rows)
            .semantics { contentDescription = "$right right, $wrong wrong, ${ids.size - right - wrong} still to come" }
            .drawWithCache {
                val side = step - gap.toPx()
                val corner = CornerRadius(side * 0.25f)
                onDrawBehind {
                    ids.forEachIndexed { i, id ->
                        val color = when (seen[id]) { true -> Sefira.Green; false -> Sefira.Rose; null -> Sefira.SurfaceHighest }
                        drawRoundRect(color, Offset(i % perRow * step, i / perRow * step), Size(side, side), corner)
                    }
                }
            },
    )
}
