package com.example.sdr.ui.settings

import com.example.sdr.ui.localization.optionLabel
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.BuildConfig
import com.example.sdr.R
import com.example.sdr.platform.SignalMeterInertia
import com.example.sdr.platform.SpectrumSmoothing
import com.example.sdr.platform.WaterfallTheme
import com.example.sdr.platform.AppLanguage
import androidx.compose.runtime.saveable.rememberSaveable
import com.example.sdr.platform.EncoderFeedback
import com.example.sdr.platform.interfaceScalePercentages
import com.example.sdr.receiver.TuningStep
import com.example.sdr.ui.receiver.ReceiverDisplayOptions
import com.example.sdr.ui.receiver.ReceiverSettingsActions
import com.example.sdr.ui.theme.RadiolaColors
import com.example.sdr.ui.theme.interfaceScale
import com.example.sdr.ui.theme.maxScalePercent
import com.example.sdr.ui.theme.systemWindowWidthDp
import kotlin.math.roundToInt

private val settingsEdge get() = RadiolaColors.border
private val settingsWarm get() = RadiolaColors.primary
private val settingsIvory get() = RadiolaColors.text
private val settingsMuted get() = RadiolaColors.secondaryText

private enum class SettingsPage(val title: String) {
    ROOT("Settings"),
    DISPLAY("Display"), THEME("Interface theme"), SCALE("Interface scale"), BACKLIGHT("Backlight"),
    SPECTRUM("Spectrum and waterfall"), SPECTRUM_SMOOTHING("Spectrum smoothing"), WATERFALL("Waterfall palette"),
    SIGNAL_METER("S-meter"), METER_TYPE("Type"), METER_INERTIA("Inertia"),
    ENCODER("Encoder"), STEP("Tuning step"), FEEDBACK("Tactile feedback"),
    SOUND("Sound"), LANGUAGE("Language"), ABOUT("About")
}

@Composable
internal fun SettingsPanel(
    display: ReceiverDisplayOptions,
    actions: ReceiverSettingsActions,
    tuningStep: TuningStep,
    onStepChange: (TuningStep) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var path by rememberSaveable { mutableStateOf(listOf(SettingsPage.ROOT)) }
    val page = path.last()
    val scaleLimit = maxScalePercent(systemWindowWidthDp())
    val selectedScale = display.interfaceScalePercent?.coerceAtMost(scaleLimit)
    fun back() { if (path.size > 1) path = path.dropLast(1) else onClose() }
    @Composable
    fun Section(next: SettingsPage, value: String) {
        SettingsEntry(next.title, value) { path = path + next }
    }
    BackHandler { back() }
    Column(modifier.fillMaxSize().border(1.dp, settingsEdge, RoundedCornerShape(6.dp))
        .background(RadiolaColors.surface, RoundedCornerShape(6.dp)).padding(12.dp)) {
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val backDescription = if (path.size > 1) stringResource(R.string.ui_back_to, optionLabel(path[path.lastIndex - 1].title)) else stringResource(R.string.ui_back_receiver)
            val arrowColor = settingsMuted
            Box(Modifier.size(48.dp).semantics { contentDescription = backDescription }
                .clickable(role = Role.Button, onClick = ::back), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(22.dp)) {
                    val stroke = 1.8.dp.toPx()
                    drawLine(arrowColor, Offset(size.width * .8f, size.height * .5f), Offset(size.width * .2f, size.height * .5f), stroke, StrokeCap.Round)
                    drawLine(arrowColor, Offset(size.width * .2f, size.height * .5f), Offset(size.width * .5f, size.height * .2f), stroke, StrokeCap.Round)
                    drawLine(arrowColor, Offset(size.width * .2f, size.height * .5f), Offset(size.width * .5f, size.height * .8f), stroke, StrokeCap.Round)
                }
            }
            Text(optionLabel(page.title), color = settingsIvory, fontSize = 22.sp, fontWeight = FontWeight.Normal)
        }
        Spacer(Modifier.height(8.dp))
        key(page) {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = if (page == SettingsPage.ABOUT) Arrangement.Center else Arrangement.Top) {
                when (page) {
                    SettingsPage.ROOT -> {
                        val language = if (display.appLanguage == AppLanguage.SYSTEM) {
                            if (LocalConfiguration.current.locales[0].language == "ru") AppLanguage.RUSSIAN else AppLanguage.ENGLISH
                        } else display.appLanguage
                        Section(SettingsPage.DISPLAY, "${optionLabel(RadiolaColors.selected.label)} · ${scaleLabel(selectedScale)}")
                        Section(SettingsPage.SPECTRUM, "${smoothingLabel(display.spectrumSmoothing)} · ${optionLabel(display.waterfallTheme.label)}")
                        Section(SettingsPage.SIGNAL_METER, "${meterTypeLabel(display.analogSignalMeter)} · ${optionLabel(display.signalMeterInertia.label)}")
                        Section(SettingsPage.ENCODER, "${stepLabel(tuningStep)} · ${feedbackLabel(display.encoderFeedback)}")
                        Section(SettingsPage.SOUND, stringResource(if (display.ignoreHeadsetPause)
                            R.string.ui_headset_continue_summary else R.string.ui_headset_stop_summary))
                        Section(SettingsPage.LANGUAGE, language.label)
                        Section(SettingsPage.ABOUT, BuildConfig.VERSION_NAME)
                    }
                    SettingsPage.SOUND -> {
                        SettingsCheckbox(stringResource(R.string.ui_headset_continue),
                            display.ignoreHeadsetPause, actions.onIgnoreHeadsetPauseChange)
                    }
                    SettingsPage.LANGUAGE -> {
                        AppLanguage.entries.forEach { language ->
                            SettingsChoice(language.label, display.appLanguage == language) { actions.onAppLanguageChange(language) }
                        }
                    }
                    SettingsPage.THEME -> {
                        val themeContext = LocalContext.current
                        RadiolaColors.Theme.entries.forEach { theme ->
                            SettingsChoice(theme.label, RadiolaColors.selected == theme) { RadiolaColors.select(theme, themeContext) }
                        }
                    }
                    SettingsPage.DISPLAY -> {
                        Section(SettingsPage.THEME, optionLabel(RadiolaColors.selected.label))
                        Section(SettingsPage.SCALE, scaleLabel(selectedScale))
                        Section(SettingsPage.BACKLIGHT, optionLabel(if (display.screenAlwaysOn) "Lock" else "Auto"))
                    }
                    SettingsPage.SCALE -> {
                        SettingsChoice(autoScaleLabel(), selectedScale == null) { actions.onInterfaceScaleChange(null) }
                        val selectedRow = remember { BringIntoViewRequester() }
                        interfaceScalePercentages.forEach { percent ->
                            if (percent <= scaleLimit) {
                                val active = selectedScale == percent
                                SettingsChoice("$percent%", active,
                                    if (active) Modifier.bringIntoViewRequester(selectedRow) else Modifier
                                ) { actions.onInterfaceScaleChange(percent) }
                            }
                        }
                        LaunchedEffect(selectedScale) {
                            if (selectedScale != null) selectedRow.bringIntoView()
                        }
                    }
                    SettingsPage.SPECTRUM -> {
                        Section(SettingsPage.SPECTRUM_SMOOTHING, smoothingLabel(display.spectrumSmoothing))
                        Section(SettingsPage.WATERFALL, optionLabel(display.waterfallTheme.label))
                    }
                    SettingsPage.WATERFALL -> {
                        WaterfallTheme.entries.forEach { option ->
                            SettingsChoice(option.label, display.waterfallTheme == option) { actions.onWaterfallThemeChange(option) }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.ui_waterfall_help),
                            color = settingsMuted, fontSize = 13.sp)
                    }
                    SettingsPage.SPECTRUM_SMOOTHING -> {
                        SpectrumSmoothing.entries.forEach { option ->
                            SettingsChoice(smoothingLabel(option), display.spectrumSmoothing == option) {
                                actions.onSpectrumSmoothingChange(option)
                            }
                        }
                    }
                    SettingsPage.SIGNAL_METER -> {
                        Section(SettingsPage.METER_TYPE, meterTypeLabel(display.analogSignalMeter))
                        Section(SettingsPage.METER_INERTIA, optionLabel(display.signalMeterInertia.label))
                    }
                    SettingsPage.METER_TYPE -> {
                        SettingsChoice("Digital", !display.analogSignalMeter) { actions.onAnalogSignalMeterChange(false) }
                        SettingsChoice("Analog", display.analogSignalMeter) { actions.onAnalogSignalMeterChange(true) }
                    }
                    SettingsPage.METER_INERTIA -> {
                        SignalMeterInertia.entries.forEach { option ->
                            SettingsChoice(option.label, option == display.signalMeterInertia) { actions.onSignalMeterInertiaChange(option) }
                        }
                    }
                    SettingsPage.BACKLIGHT -> {
                        SettingsChoice("Auto", !display.screenAlwaysOn) { actions.onScreenAlwaysOnChange(false) }
                        SettingsChoice("Lock", display.screenAlwaysOn) { actions.onScreenAlwaysOnChange(true) }
                    }
                    SettingsPage.ENCODER -> {
                        Section(SettingsPage.STEP, stepLabel(tuningStep))
                        Section(SettingsPage.FEEDBACK, feedbackLabel(display.encoderFeedback))
                    }
                    SettingsPage.STEP -> {
                        TuningStep.entries.forEach { option ->
                            SettingsChoice(stepLabel(option), option == tuningStep) { onStepChange(option) }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.ui_step_help), color = settingsMuted, fontSize = 13.sp)
                    }
                    SettingsPage.FEEDBACK -> {
                        EncoderFeedback.entries.forEach { option ->
                            SettingsChoice(feedbackLabel(option), option == display.encoderFeedback) { actions.onEncoderFeedbackChange(option) }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.ui_feedback_help), color = settingsMuted, fontSize = 13.sp)
                    }
                    SettingsPage.ABOUT -> AboutPanel()
                }
            }
        }
    }
}

@Composable
private fun meterTypeLabel(analog: Boolean) = stringResource(if (analog) R.string.ui_analog else R.string.ui_digital)

@Composable
private fun stepLabel(step: TuningStep) =
    if (step == TuningStep.AUTO) stringResource(R.string.ui_auto) else optionLabel(step.label)

@Composable
private fun feedbackLabel(feedback: EncoderFeedback) = stringResource(
    when (feedback) {
        EncoderFeedback.OFF -> R.string.ui_feedback_off
        EncoderFeedback.LIGHT -> R.string.ui_feedback_light
        EncoderFeedback.MEDIUM -> R.string.ui_feedback_medium
    }
)

@Composable
private fun scaleLabel(selected: Int?) = selected?.let { "$it%" } ?: autoScaleLabel()

@Composable
private fun smoothingLabel(option: SpectrumSmoothing): String = stringResource(
    when (option) {
        SpectrumSmoothing.DISABLED -> R.string.ui_smoothing_disabled
        SpectrumSmoothing.LOW -> R.string.ui_smoothing_low
        SpectrumSmoothing.MEDIUM -> R.string.ui_smoothing_medium
        SpectrumSmoothing.HIGH -> R.string.ui_smoothing_high
    }
)

@Composable
private fun autoScaleLabel(): String {
    val percent = (interfaceScale(systemWindowWidthDp()) * 100).roundToInt()
    return "${stringResource(R.string.ui_auto)} ($percent%)"
}

@Composable
private fun SettingsCheckbox(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 42.dp)
            .toggleable(checked, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(label, color = settingsIvory,
            fontSize = 15.sp, modifier = Modifier.weight(1f))
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            colors = CheckboxDefaults.colors(
                checkedColor = settingsWarm,
                uncheckedColor = settingsMuted,
                checkmarkColor = RadiolaColors.surface
            )
        )
    }
    HorizontalDivider(color = settingsEdge.copy(alpha = .5f), thickness = .5.dp)
}

@Composable
private fun SettingsEntry(title: String, subtitle: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(optionLabel(title), color = settingsIvory, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(subtitle, color = settingsMuted, fontSize = 12.sp, modifier = Modifier.weight(1.4f),
                textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("\u203a", color = settingsMuted, fontSize = 18.sp)
        }
        HorizontalDivider(color = settingsEdge.copy(alpha = 0.5f), thickness = 0.5.dp)
    }
}

@Composable
private fun AboutPanel() {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        if (maxWidth >= 500.dp) {
            Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { AppDetails() }
                VerticalDivider(color = settingsEdge)
                Column(Modifier.weight(1f)) { ReceiverDirectories() }
            }
        } else {
            Column(Modifier.widthIn(max = 320.dp).fillMaxWidth()) {
                AppDetails()
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = settingsEdge)
                ReceiverDirectories()
            }
        }
    }
}

@Composable
private fun AppDetails() {
    Row(Modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.app_name), color = settingsIvory, fontSize = 22.sp, fontWeight = FontWeight.Medium)
        Text(BuildConfig.VERSION_NAME, color = settingsWarm, fontSize = 12.sp,
            modifier = Modifier.background(settingsWarm.copy(alpha = .10f), RoundedCornerShape(5.dp))
                .padding(horizontal = 7.dp, vertical = 3.dp))
    }
    Spacer(Modifier.height(4.dp))
    SettingsInfo("Developer", "Serg398")
    SettingsInfo("Receiver", "RTL-SDR Blog V4")
}

@Composable
private fun ReceiverDirectories() {
    Box(Modifier.heightIn(min = 32.dp), contentAlignment = Alignment.CenterStart) {
        Text(stringResource(R.string.ui_receiver_directories), color = settingsMuted, fontSize = 14.sp)
    }
    Spacer(Modifier.height(4.dp))
    DirectoryLink("HamRU", "https://hamru.ru/o-radio/websdr")
    DirectoryLink("RX-WebSDR (SRR-76)", "https://srr-76.ru/listsdr.html")
}

@Composable
private fun DirectoryLink(name: String, url: String) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val error = stringResource(R.string.ui_cannot_open_link)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 42.dp).clickable(role = Role.Button) {
            try {
                uriHandler.openUri(url)
            } catch (_: IllegalArgumentException) {
                Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
            }
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, color = settingsWarm, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text("↗", color = settingsWarm, fontSize = 18.sp)
    }
}

@Composable
private fun SettingsInfo(title: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 42.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text(optionLabel(title), color = settingsMuted, fontSize = 14.sp)
        Text(optionLabel(value), color = settingsIvory, fontSize = 14.sp)
    }
}

@Composable
private fun SettingsChoice(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(42.dp).clickable(onClick = onClick).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(optionLabel(label), color = if (active) settingsWarm else settingsIvory, fontSize = 15.sp, modifier = Modifier.weight(1f))
            if (active) Text("\u2713", color = settingsWarm, fontSize = 17.sp)
        }
        HorizontalDivider(color = settingsEdge.copy(alpha = 0.5f), thickness = 0.5.dp)
    }
}
