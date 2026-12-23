package com.example.sdr.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.ui.theme.RadiolaColors

private val heartStroke = Stroke(2f)
private val heart = Path().apply {
    moveTo(0f, 9f)
    cubicTo(-3f, 6f, -10f, 1f, -10f, -4f)
    cubicTo(-10f, -10f, -3f, -11f, 0f, -6f)
    cubicTo(3f, -11f, 10f, -10f, 10f, -4f)
    cubicTo(10f, 1f, 3f, 6f, 0f, 9f)
    close()
}

internal fun DrawScope.drawServerHeart(center: Offset, diameter: Float, color: Color, filled: Boolean) {
    val scale = diameter / 24f
    withTransform({
        translate(center.x, center.y)
        scale(scale, scale, pivot = Offset.Zero)
    }) {
        if (filled) drawPath(heart, color)
        drawPath(heart, color, style = heartStroke)
    }
}

@Composable
internal fun ServerHeart(active: Boolean, modifier: Modifier, count: Int? = null, onClick: () -> Unit) {
    val label = stringResource(if (count == null) R.string.server_favorite else R.string.server_favorites_only)
    val color = if (active) RadiolaColors.primary else RadiolaColors.secondaryText
    val button = modifier.toggleable(active, role = Role.Checkbox) { onClick() }
        .semantics { contentDescription = label }
    if (count == null) {
        Canvas(button) { drawServerHeart(center, 16.dp.toPx(), color, active) }
        return
    }
    Row(
        button,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        Canvas(Modifier.size(14.dp)) { drawServerHeart(center, size.minDimension, color, active) }
        Text(count.toString(), color = color, fontSize = 11.sp, lineHeight = 14.sp)
    }
}
