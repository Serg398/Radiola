package com.example.sdr.ui.decoders

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.ui.theme.RadiolaColors

@Composable
internal fun BoxScope.ExpandImageButton(enabled: Boolean, expandDescription: String, onExpand: () -> Unit) {
    DecoderExpandButton(enabled, expandDescription, onExpand,
        Modifier.align(Alignment.TopEnd).padding(7.dp).size(32.dp))
}

@Composable
internal fun DecoderExpandButton(
    enabled: Boolean,
    expandDescription: String,
    onExpand: () -> Unit,
    modifier: Modifier,
) {
    Box(modifier
        .clip(RoundedCornerShape(10.dp))
        .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(
            RadiolaColors.surface.copy(alpha = .78f), RadiolaColors.surface.copy(alpha = .48f))))
        .border(.5.dp, RadiolaColors.border.copy(alpha = .45f), RoundedCornerShape(10.dp))
        .semantics { contentDescription = expandDescription }
        .clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onExpand),
        contentAlignment = Alignment.Center) {
        val color = RadiolaColors.primary.copy(alpha = if (enabled) .85f else .3f)
        Canvas(Modifier.size(14.dp)) {
            val inset = 1.dp.toPx(); val arm = 4.5.dp.toPx()
            for (right in listOf(false, true)) for (bottom in listOf(false, true)) {
                val x = if (right) size.width - inset else inset
                val y = if (bottom) size.height - inset else inset
                drawLine(color, Offset(x, y), Offset(x + if (right) -arm else arm, y),
                    1.25.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(color, Offset(x, y), Offset(x, y + if (bottom) -arm else arm),
                    1.25.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    }
}

/** In-place viewer hosted by the receiver's plot/card area, leaving tuning controls visible. */
@Composable
internal fun DecoderImageViewer(
    title: String,
    mode: String,
    lines: String,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().clipToBounds()
        .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null, onClick = {})
        .background(RadiolaColors.surface, RoundedCornerShape(6.dp))
        .border(1.dp, RadiolaColors.border, RoundedCornerShape(6.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(30.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = RadiolaColors.primary, fontSize = 18.sp)
            Text(mode, color = RadiolaColors.secondaryText, fontSize = 11.sp)
            Text(lines, color = RadiolaColors.secondaryText, fontSize = 10.sp)
            Spacer(Modifier.weight(1f))
            DecoderCloseButton(onClose)
        }
        Box(Modifier.fillMaxWidth().weight(1f)
            .border(.5.dp, RadiolaColors.border, RoundedCornerShape(3.dp)).padding(1.dp).clipToBounds()) {
            content()
        }
    }
}

@Composable
internal fun DecoderCloseButton(onClose: () -> Unit) {
    val color = RadiolaColors.primary
    val closeLabel = stringResource(R.string.ui_close)
    Box(Modifier.size(30.dp).clip(RoundedCornerShape(50))
        .semantics { contentDescription = closeLabel }
        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClose),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(14.dp)) {
            val inset = 1.dp.toPx()
            drawLine(color, Offset(inset, inset), Offset(size.width - inset, size.height - inset),
                1.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(color, Offset(size.width - inset, inset), Offset(inset, size.height - inset),
                1.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}
