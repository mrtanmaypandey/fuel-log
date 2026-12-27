package app.fuellog.ui.settings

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
    Scaffold(topBar = { BackTopBar(stringResource(R.string.settings_title), ::saveAndBack) }) { padding ->
        Centered(Modifier.padding(padding)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Section(stringResource(R.string.settings_section_device))
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text(stringResource(R.string.settings_device_name)) },
                    supportingText = { Text(stringResource(R.string.settings_device_name_hint)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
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
                val activity = androidx.activity.compose.LocalActivity.current
                Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.labelLarge)
                ChoiceRow(listOf("" to phoneSetting, "en" to "English", "hi" to "हिन्दी"), prefs.language) {
                    if (it != prefs.language) { prefs.setDeviceName(name); prefs.setCurrency(currency); prefs.language = it; activity?.recreate() }
                }

                Section(stringResource(R.string.settings_section_archived))
                if (archived.isEmpty()) {
                    Text(stringResource(R.string.settings_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                archived.forEach { v ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ColorDot(vehicleColor(v.colorIndex))
                        Spacer(Modifier.size(12.dp))
                        Text(v.name, modifier = Modifier.weight(1f))
                        TextButton(onClick = { scope.launch { repository.setArchived(v, false) } }) { Text(stringResource(R.string.settings_restore)) }
                    }
                }

                DataSection(onSync = onSync, onImport = onImport) { Section(it) }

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
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            androidx.compose.material3.FilterChip(
                selected = value == selected, onClick = { onSelect(value) },
                label = { Text(label) }, modifier = Modifier.height(48.dp),
            )
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.semantics { heading() },
    )
}
