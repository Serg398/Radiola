package com.example.sdr.ui.receiver

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.sdr.R
import com.example.sdr.audio.RadioRecording
import com.example.sdr.ui.theme.RadiolaColors

@Composable
internal fun RecordButton(receiving: Boolean, hz: Long, mode: String, outerPadding: Dp, rowHeight: Dp) {
    val context = LocalContext.current
    val active = RadioRecording.active
    val enabled = active || (receiving && !RadioRecording.saving)
    val description = stringResource(if (active) R.string.record_stop else R.string.record_start)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && receiving) RadioRecording.start(context, hz, mode)
        else if (!granted) Toast.makeText(context, R.string.record_permission, Toast.LENGTH_SHORT).show()
    }
    val pulse = if (active) rememberInfiniteTransition(label = "record").animateFloat(
        initialValue = .55f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "indicator"
    ) else null
    val color = if (active) Color(0xFFFF4848) else RadiolaColors.secondaryText.copy(alpha = if (enabled) 1f else .4f)
    Box(Modifier.fillMaxWidth().semantics { contentDescription = description }
        .clickable(enabled = enabled, role = Role.Button) {
            val storage = Manifest.permission.WRITE_EXTERNAL_STORAGE
            when {
                active -> RadioRecording.stop()
                Build.VERSION.SDK_INT < 29 && context.checkSelfPermission(storage) != PackageManager.PERMISSION_GRANTED ->
                    permission.launch(storage)
                else -> RadioRecording.start(context, hz, mode)
            }
        }.padding(bottom = outerPadding).height(rowHeight), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(22.dp, 11.dp)) {
            val stroke = 1.3.dp.toPx()
            drawRoundRect(color, Offset(stroke / 2, stroke / 2),
                Size(size.width - stroke, size.height - stroke),
                CornerRadius(3.dp.toPx()), style = Stroke(stroke))
            val marker = 5.dp.toPx()
            if (pulse == null) drawCircle(color, marker / 2)
            else drawRoundRect(color, center - Offset(marker / 2, marker / 2), Size(marker, marker),
                CornerRadius(1.dp.toPx()), alpha = pulse.value)
        }
    }
}
