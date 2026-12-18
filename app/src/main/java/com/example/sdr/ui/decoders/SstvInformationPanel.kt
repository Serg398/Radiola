package com.example.sdr.ui.decoders

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.DemodulationMode
import com.example.sdr.R
import com.example.sdr.decoders.SstvControls
import com.example.sdr.decoders.sstv.SstvInformation
import com.example.sdr.decoders.sstv.SstvStatus
import com.example.sdr.receiver.SstvImage
import com.example.sdr.ui.theme.RadiolaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SstvInformationPanel(info: SstvInformation, decoder: SstvControls,
    transport: DemodulationMode, onTransport: (DemodulationMode) -> Unit, onExpand: () -> Unit) {
    var modeMenu by remember { mutableStateOf(false) }
    var transportMenu by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf<SstvImage?>(null) }
    var saveStatus by remember { mutableStateOf("") }
    val context = LocalContext.current
    val savedMessage = stringResource(R.string.ui_sstv_saved)
    val saveFailedMessage = stringResource(R.string.ui_save_png_failed)
    val scope = rememberCoroutineScope()
    val image = info.image
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val snapshot = saving; saving = null
        if (uri != null && snapshot != null) scope.launch {
            saveStatus = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri).use { stream ->
                        check(stream != null && snapshot.bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream))
                    }
                    savedMessage
                }.getOrElse { saveFailedMessage }
            }
        }
    }
    val status = stringResource(when (info.status) {
        SstvStatus.READY -> R.string.ui_ready
        SstvStatus.WAITING -> R.string.ui_sstv_waiting
        SstvStatus.RECEIVING -> R.string.ui_receiving
        SstvStatus.COMPLETE -> R.string.ui_complete
        SstvStatus.PAUSED -> R.string.ui_sstv_paused
        SstvStatus.STOPPED -> R.string.ui_stopped
        SstvStatus.AUDIO_GAP -> R.string.ui_sstv_audio_gap
        SstvStatus.UNSUPPORTED_RATE -> R.string.ui_sstv_low_rate
        SstvStatus.FAILED -> R.string.ui_sstv_failed
    })
    DecoderCardFrame(Modifier.fillMaxWidth().height(160.dp), sidebar = {
        DecoderSidebar("SSTV") {
            Box {
                Text((if (decoder.selectedMode == SstvControls.AUTO) stringResource(R.string.ui_auto) else decoder.selectedMode) + " ▾",
                    color = RadiolaColors.text, modifier = Modifier.clickable { modeMenu = true })
                DropdownMenu(modeMenu, { modeMenu = false }) {
                    SstvControls.MODES.forEach { mode ->
                        DropdownMenuItem(text = { Text(if (mode == SstvControls.AUTO) stringResource(R.string.ui_auto) else mode) },
                            onClick = { decoder.selectMode(mode); modeMenu = false; saveStatus = "" })
                    }
                }
            }
            Box {
                Text((if (transport == DemodulationMode.NFM) "FM" else transport.name) + " ▾",
                    color = RadiolaColors.secondaryText, modifier = Modifier.clickable { transportMenu = true })
                DropdownMenu(transportMenu, { transportMenu = false }) {
                    listOf(DemodulationMode.USB, DemodulationMode.LSB, DemodulationMode.NFM).forEach { value ->
                        DropdownMenuItem(text = { Text(if (value == DemodulationMode.NFM) "FM" else value.name) },
                            onClick = { transportMenu = false; onTransport(value) })
                    }
                }
            }
            if (image != null) Text(stringResource(R.string.ui_image_lines, image.lines, image.bitmap.height),
                color = RadiolaColors.secondaryText, fontSize = 11.sp)
        }
    }) {
        DecoderToolbar {
            Text(saveStatus.ifBlank { status }, color = RadiolaColors.secondaryText, style = DecoderToolbarText,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).alignByBaseline())
            DecoderAction("DECODE", checked = decoder.decoding) { decoder.enable(!decoder.decoding); saveStatus = "" }
            DecoderAction("CLEAR") { decoder.clear(); saveStatus = "" }
            DecoderAction("SAVE", enabled = image != null && image.lines > 0) {
                saving = image; save.launch("Radiola-SSTV-${System.currentTimeMillis()}.png")
            }
        }
        DecoderDivider()
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            if (image != null) {
                Image(image.bitmap.asImageBitmap(), stringResource(R.string.ui_sstv_image),
                    Modifier.fillMaxSize().clickable(enabled = image.lines > 0, onClick = onExpand), contentScale = ContentScale.Fit)
                Text(image.mode, Modifier.align(Alignment.BottomStart).background(RadiolaColors.surface.copy(alpha = .8f)).padding(3.dp),
                    color = RadiolaColors.secondaryText, fontSize = 10.sp)
            } else Text(stringResource(R.string.ui_sstv_waiting), color = RadiolaColors.secondaryText, fontSize = 12.sp)
            ExpandImageButton((image?.lines ?: 0) > 0, stringResource(R.string.ui_expand_sstv), onExpand)
        }
    }
}

@Composable
internal fun SstvImageViewer(info: SstvInformation, onClose: () -> Unit) {
    val image = info.image
    val lines = if (image == null) stringResource(R.string.ui_sstv_waiting)
        else stringResource(R.string.ui_image_lines, image.lines, image.bitmap.height)
    DecoderImageViewer("SSTV", image?.mode.orEmpty(), lines, onClose) {
        if (image != null) SstvPicture(image)
    }
}

@Composable
private fun SstvPicture(image: SstvImage) {
    val width = image.bitmap.width
    val height = image.bitmap.height
    // A new bitmap arrives with each preview. Keep the viewport across scan lines.
    var zoom by remember(width, height) { mutableFloatStateOf(1f) }
    var pan by remember(width, height) { mutableStateOf(Offset.Zero) }
    Image(image.bitmap.asImageBitmap(), stringResource(R.string.ui_sstv_image),
        modifier = Modifier.fillMaxSize().pointerInput(width, height) {
            detectTransformGestures { centroid, movement, factor, _ ->
                val fit = minOf(size.width.toFloat() / width, size.height.toFloat() / height)
                val next = (zoom * factor).coerceIn(1f, 12f)
                val focus = centroid - Offset(size.width / 2f, size.height / 2f)
                val candidate = (pan - focus) * (next / zoom) + focus + movement
                val limitX = maxOf(0f, (width * fit * next - size.width) / 2)
                val limitY = maxOf(0f, (height * fit * next - size.height) / 2)
                pan = Offset(candidate.x.coerceIn(-limitX, limitX), candidate.y.coerceIn(-limitY, limitY))
                zoom = next
            }
        }.graphicsLayer {
            scaleX = zoom
            scaleY = zoom
            translationX = pan.x
            translationY = pan.y
        },
        contentScale = ContentScale.Fit)
}
