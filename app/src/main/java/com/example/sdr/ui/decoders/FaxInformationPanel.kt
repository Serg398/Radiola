package com.example.sdr.ui.decoders

import com.example.sdr.ui.localization.receiverMessage
import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.core.graphics.createBitmap
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.decoders.FaxControls
import com.example.sdr.decoders.fax.FaxInformation
import com.example.sdr.ui.theme.RadiolaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun FaxInformationPanel(info: FaxInformation, decoder: FaxControls, onExpand: () -> Unit = {}) {
    var formatMenu by remember { mutableStateOf(false) }
    var saveStatus by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf<FaxInformation?>(null) }
    val expandDescription = stringResource(R.string.ui_expand_fax)
    val resources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val image = saving; saving = null
        if (uri != null && image != null) scope.launch {
            saveStatus = withContext(Dispatchers.IO) {
                runCatching {
                    val bitmap = createBitmap(image.width, image.lines, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = android.graphics.Canvas(bitmap)
                        var y = 0f
                        image.pages.forEach { canvas.drawBitmap(it, 0f, y, null); y += it.height }
                        context.contentResolver.openOutputStream(uri).use { stream ->
                            check(stream != null && bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { resources.getString(R.string.ui_save_png_failed) }
                        }
                    } finally { bitmap.recycle() }
                    "Saved"
                }.getOrElse { resources.getString(R.string.ui_save_failed, it.message.orEmpty()) }
            }
        }
    }
    fun saveImage() {
        if (info.lines > 0) { saving = info; save.launch("Radiola-FAX-${System.currentTimeMillis()}.png") }
    }
    DecoderCardFrame(modifier = Modifier.fillMaxWidth().height(160.dp), sidebar = {
        DecoderSidebar("FAX") {
            Text(stringResource(R.string.ui_usb_3khz), color = RadiolaColors.secondaryText)
            Box {
                Text("${info.lpm} / ${info.ioc} \u25be", color = RadiolaColors.text,
                    fontSize = 13.sp, lineHeight = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    modifier = Modifier.clickable { formatMenu = true })
                DropdownMenu(formatMenu, { formatMenu = false }) {
                    for (ioc in listOf(576, 288)) for (lpm in listOf(120, 60, 90, 240)) {
                        DropdownMenuItem(text = { Text("$lpm LPM / IOC $ioc") },
                            onClick = { formatMenu = false; decoder.format(lpm, ioc) })
                    }
                }
            }
            Text(stringResource(R.string.ui_line_count, info.lines), color = RadiolaColors.secondaryText)
        }
    }) {
            DecoderToolbar {
                Text(receiverMessage(saveStatus.ifBlank { info.status }).uppercase(java.util.Locale.ROOT), color = RadiolaColors.secondaryText,
                    style = DecoderToolbarText, maxLines = 1, modifier = Modifier.weight(1f).alignByBaseline(),
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                DecoderAction("DECODE", checked = decoder.decoding) { decoder.enable(!decoder.decoding) }
                DecoderAction("CLEAR") { decoder.clear(); saveStatus = "" }
                DecoderAction("SAVE", enabled = info.lines > 0) { saveImage() }
            }
            DecoderDivider()
            Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                if (info.lines > 0) FaxPicture(info, Modifier.fillMaxSize(), interactive = true)
                ExpandImageButton(info.lines > 0, expandDescription, onExpand)
            }
    }
}

@Composable
internal fun FaxImageViewer(info: FaxInformation, onClose: () -> Unit) {
    DecoderImageViewer("FAX", "${info.lpm} / ${info.ioc}",
        stringResource(R.string.ui_line_count, info.lines), onClose) {
        FaxPicture(info, Modifier.fillMaxSize(), interactive = true)
    }
}

@Composable
private fun FaxPicture(info: FaxInformation, modifier: Modifier, interactive: Boolean = false) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var followLatest by remember { mutableStateOf(true) }
    val currentInfo by rememberUpdatedState(info)
    val images = remember(info.revision) { info.pages.map { it.asImageBitmap() } }
    Canvas(modifier.clipToBounds().then(if (interactive) Modifier.pointerInput(Unit) {
        detectTransformGestures { centroid, movement, factor, _ ->
            // The displayed position may have advanced with incoming rows since
            // the last gesture. Start dragging from that position, without a jump.
            val oldHeight = size.width.toFloat() / currentInfo.width * zoom * currentInfo.lines
            val displayedPan = if (followLatest) pan.copy(y = -maxOf(0f, oldHeight - size.height)) else pan
            val old = zoom; zoom = (zoom * factor).coerceIn(1f, 12f)
            val candidate = (displayedPan - centroid) * (zoom / old) + centroid + movement
            val height = size.width.toFloat() / currentInfo.width * zoom * currentInfo.lines
            val overflow = maxOf(0f, height - size.height)
            pan = Offset(candidate.x.coerceIn(size.width * (1 - zoom), 0f),
                candidate.y.coerceIn(-overflow, 0f))
            followLatest = overflow == 0f || (movement.y <= 0f && factor == 1f && pan.y <= -overflow + 2f)
        }
    } else Modifier)) {
        if (info.lines == 0) return@Canvas
        val scale = size.width / info.width * zoom
        val width = info.width * scale; val height = info.lines * scale
        val x = pan.x.coerceIn(minOf(0f, size.width - width), 0f)
        val overflow = maxOf(0f, height - size.height)
        var y = if (followLatest) -overflow else pan.y.coerceIn(-overflow, 0f)
        for (image in images) {
            val bottom = y + image.height * scale
            drawImage(image, dstOffset = IntOffset(x.roundToInt(), y.roundToInt()),
                dstSize = IntSize(width.roundToInt().coerceAtLeast(1), (bottom.roundToInt() - y.roundToInt()).coerceAtLeast(1)))
            y = bottom
        }
    }
}
