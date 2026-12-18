package com.example.sdr.ui.settings

import com.example.sdr.ui.localization.optionLabel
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
    tuningStep: TuningStep, onStepChange: (TuningStep) -> Unit,
    feedback: EncoderFeedback, onFeedbackChange: (EncoderFeedback) -> Unit,
    signalMeterInertia: SignalMeterInertia, onSignalMeterInertiaChange: (SignalMeterInertia) -> Unit,
    spectrumSmoothing: SpectrumSmoothing, onSpectrumSmoothingChange: (SpectrumSmoothing) -> Unit,
    analogSignalMeter: Boolean, onAnalogSignalMeterChange: (Boolean) -> Unit,
    screenAlwaysOn: Boolean, onScreenAlwaysOnChange: (Boolean) -> Unit,
    ignoreHeadsetPause: Boolean, onIgnoreHeadsetPauseChange: (Boolean) -> Unit,
    interfaceScalePercent: Int?, onInterfaceScaleChange: (Int?) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    waterfallTheme: WaterfallTheme = WaterfallTheme.CLASSIC, onWaterfallThemeChange: (WaterfallTheme) -> Unit = {},
    appLanguage: AppLanguage = AppLanguage.SYSTEM, onAppLanguageChange: (AppLanguage) -> Unit = {},
) {
    var path by rememberSaveable { mutableStateOf(listOf(SettingsPage.ROOT)) }
    val page = path.last()
    val scaleLimit = maxScalePercent(systemWindowWidthDp())
    val selectedScale = interfaceScalePercent?.coerceAtMost(scaleLimit)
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
                verticalArrangement = Arrangement.spacedBy(0.dp)) {
                when (page) {
                    SettingsPage.ROOT -> {
                        val language = if (appLanguage == AppLanguage.SYSTEM) {
                            if (LocalConfiguration.current.locales[0].language == "ru") AppLanguage.RUSSIAN else AppLanguage.ENGLISH
                        } else appLanguage
                        Section(SettingsPage.DISPLAY, "${optionLabel(RadiolaColors.selected.label)} · ${scaleLabel(selectedScale)}")
                        Section(SettingsPage.SPECTRUM, "${smoothingLabel(spectrumSmoothing)} · ${optionLabel(waterfallTheme.label)}")
                        Section(SettingsPage.SIGNAL_METER, "${meterTypeLabel(analogSignalMeter)} · ${optionLabel(signalMeterInertia.label)}")
                        Section(SettingsPage.ENCODER, "${stepLabel(tuningStep)} · ${feedbackLabel(feedback)}")
                        Section(SettingsPage.SOUND, stringResource(if (ignoreHeadsetPause)
                            R.string.ui_headset_continue_summary else R.string.ui_headset_stop_summary))
                        Section(SettingsPage.LANGUAGE, language.label)
                        Section(SettingsPage.ABOUT, BuildConfig.VERSION_NAME)
                    }
                    SettingsPage.SOUND -> {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 42.dp)
                                .toggleable(ignoreHeadsetPause, role = Role.Checkbox, onValueChange = onIgnoreHeadsetPauseChange)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(stringResource(R.string.ui_headset_continue), color = settingsIvory,
                                fontSize = 15.sp, modifier = Modifier.weight(1f))
                            Checkbox(
                                checked = ignoreHeadsetPause,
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
                    SettingsPage.LANGUAGE -> {
                        AppLanguage.entries.forEach { language ->
                            SettingsChoice(optionLabel(language.label), appLanguage == language) { onAppLanguageChange(language) }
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
                        Section(SettingsPage.BACKLIGHT, optionLabel(if (screenAlwaysOn) "Lock" else "Auto"))
                    }
                    SettingsPage.SCALE -> {
                        SettingsChoice(autoScaleLabel(), selectedScale == null) { onInterfaceScaleChange(null) }
                        val selectedRow = remember { BringIntoViewRequester() }
                        interfaceScalePercentages.forEach { percent ->
                            if (percent <= scaleLimit) {
                                val active = selectedScale == percent
                                SettingsChoice("$percent%", active,
                                    if (active) Modifier.bringIntoViewRequester(selectedRow) else Modifier
                                ) { onInterfaceScaleChange(percent) }
                            }
                        }
                        LaunchedEffect(selectedScale) {
                            if (selectedScale != null) selectedRow.bringIntoView()
                        }
                    }
                    SettingsPage.SPECTRUM -> {
                        Section(SettingsPage.SPECTRUM_SMOOTHING, smoothingLabel(spectrumSmoothing))
                        Section(SettingsPage.WATERFALL, optionLabel(waterfallTheme.label))
                    }
                    SettingsPage.WATERFALL -> {
                        WaterfallTheme.entries.forEach { option ->
                            SettingsChoice(option.label, waterfallTheme == option) { onWaterfallThemeChange(option) }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.ui_waterfall_help),
                            color = settingsMuted, fontSize = 13.sp)
                    }
                    SettingsPage.SPECTRUM_SMOOTHING -> {
                        SpectrumSmoothing.entries.forEach { option ->
                            SettingsChoice(smoothingLabel(option), spectrumSmoothing == option) {
                                onSpectrumSmoothingChange(option)
                            }
                        }
                    }
                    SettingsPage.SIGNAL_METER -> {
                        Section(SettingsPage.METER_TYPE, meterTypeLabel(analogSignalMeter))
                        Section(SettingsPage.METER_INERTIA, optionLabel(signalMeterInertia.label))
                    }
                    SettingsPage.METER_TYPE -> {
                        SettingsChoice("Digital", !analogSignalMeter) { onAnalogSignalMeterChange(false) }
                        SettingsChoice("Analog", analogSignalMeter) { onAnalogSignalMeterChange(true) }
                    }
                    SettingsPage.METER_INERTIA -> {
                        SignalMeterInertia.entries.forEach { option ->
                            SettingsChoice(option.label, option == signalMeterInertia) { onSignalMeterInertiaChange(option) }
                        }
                    }
                    SettingsPage.BACKLIGHT -> {
                        SettingsChoice("Auto", !screenAlwaysOn) { onScreenAlwaysOnChange(false) }
                        SettingsChoice("Lock", screenAlwaysOn) { onScreenAlwaysOnChange(true) }
                    }
                    SettingsPage.ENCODER -> {
                        Section(SettingsPage.STEP, stepLabel(tuningStep))
                        Section(SettingsPage.FEEDBACK, feedbackLabel(feedback))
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
                            SettingsChoice(feedbackLabel(option), option == feedback) { onFeedbackChange(option) }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.ui_feedback_help), color = settingsMuted, fontSize = 13.sp)
                    }
                    SettingsPage.ABOUT -> {
                        Text(stringResource(R.string.app_name), color = settingsWarm, fontSize = 30.sp, fontWeight = FontWeight.Light)
                        SettingsInfo("Version", BuildConfig.VERSION_NAME)
                        SettingsInfo("Developer", "Serg398")
                        SettingsInfo("Receiver", "RTL-SDR Blog V4")
                    }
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
private fun SettingsInfo(title: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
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
