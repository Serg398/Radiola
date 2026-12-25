package com.example.sdr.ui.receiver

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.sdr.R
import com.example.sdr.audio.ReceiverVolume
import com.example.sdr.audio.Recording
import com.example.sdr.audio.RecordingPlayer
import com.example.sdr.audio.deleteRecording
import com.example.sdr.audio.recordings
import com.example.sdr.ui.components.DeleteConfirmation
import com.example.sdr.ui.theme.RadiolaColors as C
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

@Composable
internal fun rememberRecordingPlayer(receiverHasFocus: Boolean): RecordingPlayer {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember(context, scope) { RecordingPlayer(context.applicationContext, scope) }
    LaunchedEffect(player, receiverHasFocus) { player.receiverFocusChanged(receiverHasFocus) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.close()
        }
    }
    val volume = ReceiverVolume.percent
    LaunchedEffect(player, volume) { player.updateVolume(volume) }
    return player
}

@Composable
internal fun RecordingsPanel(player: RecordingPlayer) {
    val context = LocalContext.current
    val permission = Manifest.permission.READ_EXTERNAL_STORAGE
    var allowed by remember { mutableStateOf(Build.VERSION.SDK_INT >= 29 ||
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    var error by remember { mutableStateOf(false) }
    val entries by produceState<List<Recording>?>(null, allowed) {
        if (allowed) context.contentResolver.recordings().catch { error = true }.collect { value = it }
    }
    LaunchedEffect(entries, player) {
        val current = player.selected
        if (current != null && entries?.none { it.uri == current } == true) player.close()
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.ui_recordings), color = C.text, fontSize = 16.sp,
                fontWeight = FontWeight.Medium)
            entries?.let {
                Text(it.size.toString(), Modifier.background(C.primaryTint, RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp), color = C.primary, fontSize = 11.sp,
                    lineHeight = 14.sp)
            }
        }
        val list = entries
        if (!allowed || error || list.isNullOrEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when {
                    !allowed -> Text(stringResource(R.string.record_access),
                        Modifier.clickable { request.launch(permission) }.padding(12.dp), color = C.primary)
                    error -> Text(stringResource(R.string.record_list_error), color = C.secondaryText)
                    list != null -> Text(stringResource(R.string.record_empty), color = C.secondaryText, fontSize = 13.sp)
                }
            }
        } else {
            RecordingList(list, player)
        }
    }
}

@Composable
private fun RecordingList(entries: List<Recording>, player: RecordingPlayer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var deleteTarget by remember { mutableStateOf<Recording?>(null) }
    deleteTarget?.let { entry ->
        ConfirmRecordingDeletion(entry, onDismiss = { deleteTarget = null }) {
            deleteTarget = null
            scope.launch {
                if (!context.contentResolver.deleteRecording(entry)) {
                    Toast.makeText(context, R.string.record_delete_error, Toast.LENGTH_SHORT).show()
                } else if (player.selected == entry.uri) {
                    player.close()
                }
            }
        }
    }
    val listState = rememberLazyListState()
    val newest = entries.first().uri
    LaunchedEffect(newest) {
        // A keyed lazy list otherwise keeps the previous first visible recording anchored.
        listState.requestScrollToItem(0)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < 490.dp + DeleteSize - RowInset
        Column {
            if (!compact) {
                Row(Modifier.fillMaxWidth().height(26.dp).padding(start = RowInset, end = DeleteSize),
                    verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(PlaySize + PlayGap))
                    RecordingColumns(null)
                }
            }
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                items(entries, key = { it.uri }) { entry ->
                    RecordingRow(entry, player, player.selected == entry.uri, compact) { deleteTarget = entry }
                }
            }
        }
    }
}

private val RowInset = 14.dp
private val PlaySize = 28.dp
private val PlayGap = 12.dp
private val DeleteSize = 48.dp

@Composable
private fun ConfirmRecordingDeletion(entry: Recording, onDismiss: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onDelete() else {
            onDismiss()
            Toast.makeText(context, R.string.record_delete_permission, Toast.LENGTH_SHORT).show()
        }
    }
    DeleteConfirmation(stringResource(R.string.record_delete_question), entry.description(), onDismiss) {
        if (Build.VERSION.SDK_INT < 29 && context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            request.launch(permission)
        } else onDelete()
    }
}

@Composable
private fun Recording.description(): String = if (mode == null) title else
    "$title ${stringResource(R.string.ui_mhz)} · $mode\n$date · $time"

@Composable
private fun RecordingRow(entry: Recording, player: RecordingPlayer, selected: Boolean, compact: Boolean,
    onDelete: () -> Unit) {
    val playing = selected && player.playing
    val action = stringResource(if (playing) R.string.record_pause else R.string.record_play)
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.fillMaxWidth().clip(shape)
        .background(if (selected) C.primaryTint else C.surface)
        .border(1.dp, if (selected) C.primary.copy(alpha = .36f) else C.border.copy(alpha = .45f), shape)) {
        Row(Modifier.fillMaxWidth().height(if (compact) 58.dp else 48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).fillMaxHeight()
                .clickable(role = Role.Button, onClickLabel = action) { player.toggle(entry.uri) }
                .padding(start = RowInset), verticalAlignment = Alignment.CenterVertically) {
                PlayIcon(playing, selected)
                Spacer(Modifier.width(PlayGap))
                if (compact) RecordingSummary(entry, selected) else RecordingColumns(entry, selected)
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(DeleteSize)) {
                Icon(painterResource(R.drawable.ic_delete),
                    contentDescription = stringResource(R.string.record_delete, entry.description()),
                    tint = C.secondaryText)
            }
        }
        val expanded = selected && player.duration > 0
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(220), expandFrom = Alignment.Top) +
                fadeIn(tween(150, delayMillis = 60)),
            exit = shrinkVertically(tween(200), shrinkTowards = Alignment.Top) +
                fadeOut(tween(100)),
        ) {
            PlaybackProgress(player, expanded)
        }
    }
}

@Composable
private fun RowScope.RecordingSummary(entry: Recording, selected: Boolean) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RecordingTitle(entry, Modifier.weight(1f, fill = false), selected)
            entry.mode?.let { ModeLabel(it, Modifier.padding(start = 8.dp)) }
        }
        if (entry.date.isNotEmpty()) {
            Text("${entry.date}   ${entry.time}", color = C.secondaryText, fontSize = 11.sp, maxLines = 1)
        }
    }
    Text(recordingTime(entry.durationMs), color = C.text, fontSize = 12.sp)
}

@Composable
private fun RowScope.RecordingColumns(entry: Recording?, selected: Boolean = false) {
    // Use the same cells for labels and values so all rows share their column edges.
    val frequency = Modifier.weight(1.5f).padding(end = 8.dp)
    val mode = Modifier.weight(1f)
    val date = Modifier.weight(1.1f)
    val time = Modifier.weight(.9f)
    val duration = Modifier.width(78.dp)
    if (entry == null) {
        Text(stringResource(R.string.ui_frequency), frequency, color = C.secondaryText, fontSize = 11.sp)
        Text(stringResource(R.string.ui_modulation_column), mode, color = C.secondaryText, fontSize = 11.sp)
        Text(stringResource(R.string.record_date), date, color = C.secondaryText, fontSize = 11.sp)
        Text(stringResource(R.string.record_time), time, color = C.secondaryText, fontSize = 11.sp)
        Text(stringResource(R.string.record_duration), duration, color = C.secondaryText, fontSize = 11.sp,
            textAlign = TextAlign.End)
    } else {
        RecordingTitle(entry, frequency, selected)
        Box(mode) { entry.mode?.let { ModeLabel(it) } }
        Text(entry.date, date, color = C.secondaryText, fontSize = 12.sp, maxLines = 1)
        Text(entry.time, time, color = C.secondaryText, fontSize = 12.sp, maxLines = 1)
        Text(recordingTime(entry.durationMs), duration, color = C.text, fontSize = 13.sp, textAlign = TextAlign.End)
    }
}

@Composable
private fun RecordingTitle(entry: Recording, modifier: Modifier, selected: Boolean) {
    val title = if (entry.mode == null) entry.title else entry.title + " " + stringResource(R.string.ui_mhz)
    Text(title, modifier, color = if (selected) C.primary else C.text,
        fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ModeLabel(mode: String, modifier: Modifier = Modifier) {
    Text(mode, modifier.background(C.primary.copy(alpha = .10f), RoundedCornerShape(4.dp))
        .padding(horizontal = 7.dp, vertical = 2.dp), color = C.primary,
        fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
}

@Composable
private fun PlayIcon(playing: Boolean, selected: Boolean) {
    val tint = if (selected) C.primary else C.text
    Canvas(Modifier.size(PlaySize).background(tint.copy(alpha = .10f), CircleShape)) {
        val u = size.width / 28
        if (playing) {
            drawLine(tint, Offset(11*u, 9*u), Offset(11*u, 19*u), 2.5f*u, StrokeCap.Round)
            drawLine(tint, Offset(17*u, 9*u), Offset(17*u, 19*u), 2.5f*u, StrokeCap.Round)
        } else drawPath(Path().apply {
            moveTo(11*u, 8*u)
            lineTo(20*u, 14*u)
            lineTo(11*u, 20*u)
            close()
        }, tint)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackProgress(player: RecordingPlayer, expanded: Boolean) {
    // Keep the outgoing row on its own timeline while the next file starts.
    val duration = remember { player.duration }
    var position by remember { mutableIntStateOf(player.position) }
    var drawPosition by remember { mutableFloatStateOf(position.toFloat()) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val playing = expanded && player.playing
    LaunchedEffect(player, expanded, playing, drag != null) {
        if (!expanded || drag != null) return@LaunchedEffect
        position = player.position
        drawPosition = position.toFloat()
        if (!playing) return@LaunchedEffect
        val clock = PlaybackClock(position)
        while (isActive) {
            withFrameMillis { now ->
                if (clock.needsSample(now)) {
                    player.updatePosition()
                    position = player.position
                    clock.sync(now, position)
                }
                drawPosition = clock.positionAt(now).coerceAtMost(duration.toFloat())
            }
        }
    }
    val current = drag ?: position.toFloat()
    val elapsed = recordingTime(current.toLong())
    val thumbSize = 10.dp
    Row(Modifier.fillMaxWidth().padding(end = RowInset, bottom = 6.dp).height(28.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val timeWidth = if (duration >= 3_600_000) 72.dp else RowInset + PlaySize + PlayGap
        Text(elapsed, Modifier.width(timeWidth), color = C.primary, fontSize = 12.sp,
            textAlign = TextAlign.Center, maxLines = 1)
        Slider(value = current, valueRange = 0f..duration.toFloat(), enabled = expanded,
            onValueChange = { drag = it },
            onValueChangeFinished = {
                if (expanded) drag?.let {
                    position = it.toInt()
                    player.seek(position)
                }
                drag = null
            },
            // Let Slider handle gestures and semantics. Draw all three parts on one axis.
            thumb = { Spacer(Modifier.size(thumbSize)) },
            track = { _ ->
                Canvas(Modifier.fillMaxWidth().height(thumbSize)) {
                    val fraction = ((drag ?: drawPosition) / duration).coerceIn(0f, 1f)
                    val start = Offset(0f, center.y)
                    val end = Offset(size.width, center.y)
                    val handle = Offset(size.width * fraction, center.y)
                    val stroke = 3.dp.toPx()
                    drawLine(C.border, start, end, stroke, StrokeCap.Round)
                    drawLine(C.primary, start, handle, stroke, StrokeCap.Round)
                    drawCircle(C.primary, size.height / 2, handle)
                }
            })
    }
}

private fun recordingTime(ms: Long): String {
    val seconds = ms / 1000
    val hours = seconds / 3600
    val minutes = (seconds / 60 % 60).toString().padStart(2, '0')
    val clock = minutes + ":" + (seconds % 60).toString().padStart(2, '0')
    return if (hours > 0) "$hours:$clock" else clock
}
