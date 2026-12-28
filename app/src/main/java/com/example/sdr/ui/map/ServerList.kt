package com.example.sdr.ui.map

import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.ui.components.RadiolaDropdownMenu
import com.example.sdr.R
import com.example.sdr.sources.InternetServer
import com.example.sdr.ui.theme.RadiolaColors

// The row has two fixed-height text lines. Share metrics across all visible rows.
private class ServerText(private val scale: Density, titleColor: Color, secondary: Color) {
    private fun font(size: Int, color: Color, align: Paint.Align = Paint.Align.LEFT) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = with(scale) { size.sp.toPx() }
            textAlign = align
            this.color = color.toArgb()
        }

    val title = font(12, titleColor)
    val protocol = font(10, secondary)
    val number = font(11, secondary, Paint.Align.CENTER)
    val count = font(11, secondary)
    val countWidth = count.measureText("88/88")
    val tint = ColorFilter.tint(secondary)
    val centeredTitleBaseline = title.baselineOffset()
    val titleBaseline = centeredTitleBaseline - with(scale) { 6.5.dp.toPx() }
    val detailBaseline = protocol.baselineOffset() + with(scale) { 8.dp.toPx() }
    val protocolBaseline = protocol.baselineOffset()
    val numberBaseline = number.baselineOffset()
    private fun Paint.baselineOffset() = -(ascent() + descent()) / 2f
}

private fun TextPaint.fit(value: String, width: Float): String =
    if (measureText(value) <= width) value
    else TextUtils.ellipsize(value, this, width, TextUtils.TruncateAt.END).toString()

private fun Modifier.serverInfo(
    receiver: InternetServer,
    number: String,
    details: String?,
    text: ServerText,
    detailPaint: TextPaint,
    listeners: Painter,
    selection: Color?,
) = drawWithCache {
    val gap = 10.dp.toPx()
    val stripe = 3.dp.toPx()
    val numberWidth = 26.dp.toPx()
    val numberX = stripe + gap + numberWidth / 2
    val left = stripe + gap * 2 + numberWidth
    val iconSize = 14.dp.toPx()
    val countX = size.width - text.countWidth
    val usersX = countX - 5.dp.toPx() - iconSize
    val protocolX = usersX - gap - 68.dp.toPx()
    val available = (protocolX - gap - left).coerceAtLeast(0f)
    val name = text.title.fit(receiver.name, available)
    val subtitle = details?.let { detailPaint.fit(it, available) }
    val count = receiver.occupancy
    onDrawBehind {
        if (selection != null) drawRect(selection, size = Size(stripe, size.height))
        val canvas = drawContext.canvas.nativeCanvas
        val middle = center.y
        canvas.drawText(number, numberX, middle + text.numberBaseline, text.number)
        val baseline = if (subtitle == null) text.centeredTitleBaseline else text.titleBaseline
        canvas.drawText(name, left, middle + baseline, text.title)
        if (subtitle != null) canvas.drawText(subtitle, left, middle + text.detailBaseline, detailPaint)
        canvas.drawText(receiver.source.storedValue, protocolX, middle + text.protocolBaseline, text.protocol)
        if (count != null) {
            translate(usersX, middle - iconSize / 2) {
                with(listeners) { draw(Size(iconSize, iconSize), colorFilter = text.tint) }
            }
            canvas.drawText(count, countX, middle + text.numberBaseline, text.count)
        }
    }
}

@Composable
internal fun ServerList(
    receivers: List<InternetServer>,
    selected: String?,
    state: LazyListState,
    favoriteKeys: Set<String>,
    personalKeys: Set<String>,
    onEdit: (InternetServer) -> Unit,
    onRemove: (InternetServer) -> Unit,
    onToggleFavorite: (InternetServer) -> Unit,
    onSelect: (InternetServer) -> Unit,
    modifier: Modifier,
) {
    val muted = RadiolaColors.secondaryText
    val accent = RadiolaColors.primary
    val listeners = painterResource(R.drawable.ic_listeners)
    val density = LocalDensity.current
    val normal = RadiolaColors.text
    val regular = remember(density, normal, muted) { ServerText(density, normal, muted) }
    val highlighted = remember(density, accent) { ServerText(density, accent, accent) }
    LazyColumn(
        modifier = modifier.background(RadiolaColors.border.copy(alpha = .45f)),
        state = state,
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        if (receivers.isEmpty()) item {
            Text(stringResource(R.string.ui_no_receivers), color = muted, modifier = Modifier.padding(16.dp))
        }
        itemsIndexed(receivers, key = { _, receiver -> receiver.key }) { index, receiver ->
            val active = receiver.key == selected
            val name = receiver.name
            val details = remember(receiver.location, receiver.url, name) {
                val location = receiver.location
                val address = receiver.url.substringAfter("://").trimEnd('/')
                when {
                    location.isNotBlank() && !location.equals(name, ignoreCase = true) -> "$location  ·  $address"
                    address.equals(name, ignoreCase = true) -> null
                    else -> address
                }
            }
            val number = (index + 1).toString()
            val protocol = receiver.source.storedValue
            val audience = if (receiver.maxUsers != null) receiver.occupancy else receiver.users?.let { stringResource(R.string.ui_listener_count, it) }
            Row(
                Modifier.fillMaxWidth().height(40.dp)
                    .background(if (active) RadiolaColors.primaryTint else RadiolaColors.background)
                    .selectable(selected = active, onClick = { onSelect(receiver) })
                    .padding(end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Spacer(Modifier.weight(1f).fillMaxHeight()
                    .semantics {
                        contentDescription = listOfNotNull(number, name, details, protocol, audience).joinToString(", ")
                    }
                    .serverInfo(receiver, number, details, if (active) highlighted else regular,
                        regular.protocol, listeners, if (active) accent else null))
                ServerHeart(receiver.key in favoriteKeys, Modifier.size(40.dp)) { onToggleFavorite(receiver) }
                if (receiver.key in personalKeys) {
                    ServerActions(name, receiver.url, { onEdit(receiver) }, { onRemove(receiver) })
                } else if (personalKeys.isNotEmpty()) Spacer(Modifier.width(32.dp))
            }
        }
    }
}

@Composable
private fun ServerActions(name: String, url: String, onEdit: () -> Unit, onRemove: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    val description = stringResource(R.string.ui_actions_for, name)
    Box {
        Text("⋮", color = if (expanded) RadiolaColors.primary else RadiolaColors.secondaryText, fontSize = 18.sp,
            modifier = Modifier.size(32.dp, 40.dp).semantics { contentDescription = description }
                .clickable(role = Role.Button) { expanded = true }.wrapContentSize())
        RadiolaDropdownMenu(
            expanded = expanded, onDismissRequest = { expanded = false },
            modifier = Modifier.width(124.dp), shape = RoundedCornerShape(6.dp),
            containerColor = RadiolaColors.surface, tonalElevation = 0.dp, shadowElevation = 3.dp,
            border = BorderStroke(.5.dp, RadiolaColors.border),
        ) {
            ServerMenuItem(stringResource(R.string.server_edit), RadiolaColors.text) {
                expanded = false
                onEdit()
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(.5.dp).background(RadiolaColors.border))
            ServerMenuItem(stringResource(R.string.ui_delete), RadiolaColors.warning) {
                expanded = false
                confirming = true
            }
        }
    }
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text(stringResource(R.string.server_delete_question)) },
        text = { Text("$name\n$url") },
        confirmButton = {
            TextButton(onClick = { confirming = false; onRemove() }) {
                Text(stringResource(R.string.ui_delete), color = RadiolaColors.warning)
            }
        },
        dismissButton = {
            TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.ui_cancel)) }
        },
    )
}

@Composable
private fun ServerMenuItem(label: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(28.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(label, color = color, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1)
    }
}
