package com.example.sdr.ui.components

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.window.PopupProperties
import com.example.sdr.platform.applyLegacyImmersiveMode

@Composable
internal fun RadiolaDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    shape: Shape = MenuDefaults.shape,
    containerColor: Color = MenuDefaults.containerColor,
    tonalElevation: Dp = MenuDefaults.TonalElevation,
    shadowElevation: Dp = MenuDefaults.ShadowElevation,
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val menu = rememberImmersiveMenu()
    DropdownMenu(
        properties = menu.properties,
        expanded = expanded, onDismissRequest = onDismissRequest, modifier = modifier,
        offset = offset, shape = shape, containerColor = containerColor,
        tonalElevation = tonalElevation, shadowElevation = shadowElevation, border = border,
    ) {
        menu.ApplyWindowFlags()
        content()
    }
}

// On Android 8-10 a focusable popup can clear the host's fullscreen flags.
// Let it take focus after its own window has the same flags.
@Composable
internal fun rememberImmersiveMenu() = remember { ImmersiveMenu() }

private val focusedMenu = PopupProperties(focusable = true)
private val initialMenu = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
    PopupProperties(focusable = false)
} else focusedMenu

internal class ImmersiveMenu {
    private val current = mutableStateOf(initialMenu)
    val properties get() = current.value

    @Composable
    fun ApplyWindowFlags() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            val popup = LocalView.current.rootView
            DisposableEffect(popup) {
                popup.applyLegacyImmersiveMode()
                current.value = focusedMenu
                onDispose { current.value = initialMenu }
            }
        }
    }
}
