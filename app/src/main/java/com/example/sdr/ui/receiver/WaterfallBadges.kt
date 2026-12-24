package com.example.sdr.ui.receiver

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import android.os.SystemClock
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.DemodulationMode
import com.example.sdr.RdsInformation
import com.example.sdr.ui.theme.RadiolaColors

internal fun RdsInformation.forWaterfall(tunedHz: Long, receiving: Boolean, mode: DemodulationMode) =
    takeIf {
        receiving && mode == DemodulationMode.WFM && frequencyHz == tunedHz && synchronized &&
            (station.isNotBlank() || text.isNotBlank())
    }

private val badgeStyle = TextStyle(
    color = Color.White.copy(alpha = .9f), fontSize = 9.sp, lineHeight = 11.sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)
private val stationSize = TextAutoSize.StepBased(7.sp, 9.sp, .5.sp)
private val badgeInset = 3.dp
private val badgeShape = RoundedCornerShape(4.dp)
private val badge = Modifier
    .background(Color(0xA6111D30), badgeShape)
    .border(.5.dp, Color.White.copy(alpha = .15f), badgeShape)
    .padding(horizontal = 6.dp, vertical = 3.dp)

@Composable
private fun waterfallFps(draws: WaterfallDrawCounter): Int {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val fps by produceState(0, draws, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            value = 0
            draws.reset(SystemClock.elapsedRealtime())
            while (true) {
                delay(1000)
                value = draws.sample(SystemClock.elapsedRealtime())
            }
        }
    }
    return fps
}

@Composable
internal fun BoxScope.WaterfallBadges(draws: WaterfallDrawCounter?, rds: RdsInformation?) {
    val fps = if (draws == null) 0 else waterfallFps(draws)
    Text("$fps FPS", Modifier.align(Alignment.BottomEnd).padding(end = badgeInset, bottom = badgeInset).then(badge), style = badgeStyle)
    if (rds == null) return
    Row(
        Modifier.align(Alignment.BottomStart)
            .padding(start = ReceiverPlotGeometry.frequencyInset + badgeInset, bottom = badgeInset, end = badgeInset)
            // Cap the available width before taking half, independent of the transmitted text.
            .widthIn(max = 640.dp).fillMaxWidth(.5f).then(badge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (rds.station.isNotBlank()) {
            Text(rds.station, Modifier.width(58.dp), style = badgeStyle, maxLines = 1,
                color = if (RadiolaColors.dark) RadiolaColors.primary else Color(0xFF94C6FF),
                fontWeight = FontWeight.SemiBold, autoSize = stationSize, softWrap = false)
            if (rds.text.isNotBlank()) {
                Spacer(Modifier.width(.5.dp).height(9.dp).background(Color.White.copy(alpha = .35f)))
                Spacer(Modifier.width(6.dp))
            }
        }
        if (rds.text.isNotBlank()) key(rds.frequencyHz, rds.text) {
            Text(rds.text, Modifier.weight(1f).basicMarquee(
                iterations = Int.MAX_VALUE, repeatDelayMillis = 1800, velocity = 28.dp,
            ), style = badgeStyle, maxLines = 1, softWrap = false)
        }
    }
}
