package app.fuellog.ui.settings

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.widthIn
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.height
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.fuellog.R
import app.fuellog.ui.common.BackTopBar
import app.fuellog.ui.common.Centered
import app.fuellog.ui.common.ColorDot
import app.fuellog.ui.common.repo
import app.fuellog.ui.theme.vehicleColor
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit, onSync: () -> Unit = {}, onImport: () -> Unit = {}) {
    val repository = repo()
    val prefs = repository.prefs
    val savedName by prefs.deviceName.collectAsStateWithLifecycle()
    val savedCurrency by prefs.currency.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf(savedName) }
    var currency by remember { mutableStateOf(savedCurrency) }
    val vehicles by repository.vehicles().collectAsStateWithLifecycle(initialValue = emptyList())
    val archived = vehicles.filter { it.archived }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
    }

    fun saveAndBack() {
        prefs.setDeviceName(name)
        prefs.setCurrency(currency)
        onBack()
    }

    BackHandler { saveAndBack() }
    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, topBar = { BackTopBar(stringResource(R.string.settings_title), ::saveAndBack) }) { padding ->
        Centered(Modifier.padding(padding)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Section(stringResource(R.string.settings_section_device))
                OutlinedTextField(
                    colors = app.fuellog.ui.theme.glassFieldColors(),
                    value = name, onValueChange = { name = it },
                    label = { Text(stringResource(R.string.settings_device_name)) },
                    supportingText = { Text(stringResource(R.string.settings_device_name_hint)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    colors = app.fuellog.ui.theme.glassFieldColors(),
                    value = currency, onValueChange = { if (it.length <= 4) currency = it },
                    label = { Text(stringResource(R.string.settings_currency)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )

                Section(stringResource(R.string.settings_section_appearance))
                val theme by prefs.theme.collectAsStateWithLifecycle()
                Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.labelLarge)
                val phoneSetting = stringResource(R.string.settings_phone_setting)
                ChoiceRow(
                    listOf("system" to phoneSetting, "light" to stringResource(R.string.settings_theme_light), "dark" to stringResource(R.string.settings_theme_dark)),
                    theme, prefs::setTheme,
                )
                val glassOn by prefs.glass.collectAsStateWithLifecycle()
                val ambientOn by prefs.ambient.collectAsStateWithLifecycle()
                SwitchRow(stringResource(R.string.settings_glass), stringResource(R.string.settings_glass_desc), glassOn, prefs::setGlass)
                SwitchRow(stringResource(R.string.settings_ambient), stringResource(R.string.settings_ambient_desc), ambientOn, prefs::setAmbient)
                val activity = androidx.activity.compose.LocalActivity.current
                Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.labelLarge)
                ChoiceRow(listOf("" to phoneSetting, "en" to "English", "hi" to "हिन्दी"), prefs.language) {
                    if (it != prefs.language) { prefs.setDeviceName(name); prefs.setCurrency(currency); prefs.language = it; activity?.recreate() }
                }

                Section(stringResource(R.string.settings_section_units))
                // Switching units changes every number on every screen, so it's never one tap:
                // the current units are shown here, and changing them goes through a dialog with a preview and a hold.
                val miles by prefs.miles.collectAsStateWithLifecycle()
                val volume by prefs.volume.collectAsStateWithLifecycle()
                var changingUnits by remember { mutableStateOf(false) }
                Text(unitsSummary(miles, volume), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.settings_units_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                app.fuellog.ui.theme.GlassButton(onClick = { changingUnits = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text(stringResource(R.string.settings_change_units))
                }
                if (changingUnits) UnitsDialog(miles, volume, onDismiss = { changingUnits = false }) { m, v ->
                    prefs.setVolume(v); prefs.setMiles(m); changingUnits = false
                }

                Section(stringResource(R.string.settings_section_archived))
                if (archived.isEmpty()) {
                    Text(stringResource(R.string.settings_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                archived.forEach { v ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ColorDot(vehicleColor(v.colorIndex))
                        Spacer(Modifier.size(16.dp))
                        Text(v.name, modifier = Modifier.weight(1f))
                        app.fuellog.ui.common.HoldToConfirm(stringResource(R.string.settings_restore), { scope.launch { repository.setArchived(v, false) } }, Modifier.widthIn(min = 144.dp), tone = app.fuellog.ui.common.HoldTone.Glass)
                    }
                }

                DataSection(onSync = onSync, onImport = onImport) { Section(it) }

                Section(stringResource(R.string.update_section))
                app.fuellog.update.UpdateSection { t, d, c, f -> SwitchRow(t, d, c, f) }

                Section(stringResource(R.string.settings_section_about))
                Text(
                    stringResource(R.string.settings_about_text, version),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ChoiceRow(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    val labels = options.toMap()
    app.fuellog.ui.common.GlidePills(
        options.map { it.first }, selected, { labels.getValue(it) }, onSelect,
        Modifier.fillMaxWidth(), fillWidth = true,
    )
}

/** A setting that is on or off: title, a line of explanation, and a switch. The whole row toggles. */
@Composable
private fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.size(16.dp))
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title, style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(top = 16.dp).semantics { heading() },
    )
}

@Composable
private fun unitsSummary(miles: Boolean, volume: app.fuellog.domain.Units.Volume): String {
    val dist = stringResource(if (miles) R.string.settings_miles else R.string.settings_km)
    val vol = stringResource(
        when {
            !miles || volume == app.fuellog.domain.Units.Volume.LITRE -> R.string.settings_litres
            volume == app.fuellog.domain.Units.Volume.US_GALLON -> R.string.settings_us_gal
            else -> R.string.settings_uk_gal
        },
    )
    return "$dist · $vol"
}

/** Pick units, see what changes, then hold to switch. Nothing changes until the hold completes. */
@Composable
private fun UnitsDialog(miles: Boolean, volume: app.fuellog.domain.Units.Volume, onDismiss: () -> Unit, onConfirm: (Boolean, app.fuellog.domain.Units.Volume) -> Unit) {
    var m by remember { mutableStateOf(miles) }
    var v by remember { mutableStateOf(volume) }
    val effectiveVol = if (m) v else app.fuellog.domain.Units.Volume.LITRE
    val changed = m != miles || effectiveVol != (if (miles) volume else app.fuellog.domain.Units.Volume.LITRE)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_change_units)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.settings_distance), style = MaterialTheme.typography.labelLarge)
                ChoiceRow(listOf("km" to stringResource(R.string.settings_km), "mi" to stringResource(R.string.settings_miles)), if (m) "mi" else "km") { m = it == "mi" }
                androidx.compose.animation.AnimatedVisibility(m) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(stringResource(R.string.settings_volume), style = MaterialTheme.typography.labelLarge)
                        ChoiceRow(
                            listOf(app.fuellog.domain.Units.Volume.LITRE.name to stringResource(R.string.settings_litres), app.fuellog.domain.Units.Volume.US_GALLON.name to stringResource(R.string.settings_us_gal_short), app.fuellog.domain.Units.Volume.UK_GALLON.name to stringResource(R.string.settings_uk_gal_short)),
                            v.name,
                        ) { n -> v = app.fuellog.domain.Units.Volume.valueOf(n) }
                    }
                }
                // A worked example in the chosen units, so the change is clear before it happens.
                val now = example(miles, if (miles) volume else app.fuellog.domain.Units.Volume.LITRE)
                val next = example(m, effectiveVol)
                Text(
                    if (changed) stringResource(R.string.settings_units_preview, now.first, next.first, now.second, next.second) else stringResource(R.string.settings_units_same),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (m && effectiveVol != app.fuellog.domain.Units.Volume.LITRE) Text(stringResource(R.string.settings_volume_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            app.fuellog.ui.common.HoldToConfirm(
                stringResource(R.string.settings_switch_units), { onConfirm(m, v) },
                Modifier.widthIn(min = 176.dp), enabled = changed,
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** The same 100 km and 16 km/l, written in the given units. */
private fun example(miles: Boolean, volume: app.fuellog.domain.Units.Volume): Pair<String, String> {
    val df = java.text.DecimalFormat("#,##0.#", java.text.DecimalFormatSymbols(java.util.Locale.US))
    val k = if (miles) app.fuellog.domain.Units.KM_PER_MILE else 1.0
    val dist = df.format(100 / k) + if (miles) " mi" else " km"
    val gallons = miles && volume != app.fuellog.domain.Units.Volume.LITRE
    val eff = df.format(16.0 / k * (if (gallons) volume.litres else 1.0)) + when { gallons -> " mpg"; miles -> " mi/l"; else -> " km/l" }
    return dist to eff
}
