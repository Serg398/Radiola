package com.example.sdr.ui.decoders

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.ui.components.RadiolaDropdownMenu
import com.example.sdr.ui.components.CompactMenuEntry
import com.example.sdr.ui.components.ToolbarMenuOffset
import com.example.sdr.ui.theme.RadiolaColors as C

private val SidebarWidth = 100.dp
internal val SidebarControlHeight = 25.dp
internal val SidebarControlShape = RoundedCornerShape(4.dp)

private val sidebarText = TextStyle(fontSize = 12.sp, lineHeight = 16.sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false))

@Composable
internal fun DecoderSidebar(label: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.width(SidebarWidth).fillMaxHeight().padding(top = 5.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = C.primary, fontSize = 17.sp, lineHeight = 22.sp,
            fontWeight = FontWeight.Medium, letterSpacing = .4.sp, style = sidebarText,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        ProvideTextStyle(sidebarText.copy(color = C.secondaryText)) { content() }
    }
}

@Composable
internal fun <T> SidebarMenu(
    value: T,
    options: List<T>,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    selectedLabel: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().heightIn(min = SidebarControlHeight)
            .background(if (open) C.primaryTint else C.plot, SidebarControlShape)
            .clickable(role = Role.Button) { open = true }
            .padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(selectedLabel ?: label(value), Modifier.weight(1f), color = C.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (open) "▴" else "▾", color = C.primary)
        }
        RadiolaDropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            offset = ToolbarMenuOffset,
            containerColor = C.surface,
            shape = SidebarControlShape,
            shadowElevation = 4.dp,
            tonalElevation = 0.dp,
        ) {
            // Keep the full SSTV list visible in landscape.
            val rows = if (options.size > 8) (options.size + 1) / 2 else options.size
            Row {
                options.chunked(rows.coerceAtLeast(1)).forEach { column ->
                    Column(Modifier.width(SidebarWidth)) {
                        column.forEach { option ->
                            CompactMenuEntry(label(option), selected = option == value, rowHeight = 26.dp) {
                                open = false
                                onSelect(option)
                            }
                        }
                    }
                }
            }
        }
    }
}
