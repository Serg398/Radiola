package com.example.sdr.ui.receiver

import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.ui.theme.RadiolaColors
import com.example.sdr.ui.components.ToolbarCaptionStyle
import com.example.sdr.ui.components.ToolbarValueStyle
import com.example.sdr.ui.components.toolbarButtonSurface

@Composable
internal fun StereoToggle(available: Boolean, enabled: Boolean, locked: Boolean, onChange: (Boolean) -> Unit) {
    val active = available && enabled
    val receivingStereo = active && locked
    val color = if (active) RadiolaColors.primary else RadiolaColors.secondaryText
    val status = when {
        !active -> R.string.ui_off
        receivingStereo -> R.string.ui_pilot_lock
        else -> R.string.ui_auto_short
    }
    Column(
        Modifier.width(60.dp).height(28.dp)
            .toolbarButtonSurface(active)
            .toggleable(value = active, enabled = available, role = Role.Switch, onValueChange = onChange),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Text(stringResource(R.string.ui_stereo), Modifier.height(10.dp), color = color,
            fontSize = 8.sp, style = ToolbarCaptionStyle, maxLines = 1)
        Row(Modifier.height(13.dp).wrapContentHeight(Alignment.Top),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (receivingStereo) Box(Modifier.size(5.dp).background(RadiolaColors.success, CircleShape))
            Text(stringResource(status), color = color, fontSize = 11.sp, style = ToolbarValueStyle, maxLines = 1)
        }
    }
}
