package app.fuellog.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import app.fuellog.FuelLogApp
import app.fuellog.R
import app.fuellog.data.FuelEntry
import app.fuellog.data.FuelType
import app.fuellog.data.Vehicle
import app.fuellog.data.Repository

@Composable
fun repo(): Repository = (LocalContext.current.applicationContext as FuelLogApp).repo

/** Keeps content readable on wide screens (tablets, car head units in landscape). */
@Composable
fun Centered(modifier: Modifier = Modifier, maxWidth: androidx.compose.ui.unit.Dp = 720.dp, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = maxWidth).fillMaxWidth(), content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
        },
        actions = { actions() },
        colors = clearTopBar(),
    )
}

@Composable
fun NumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    suffix: String? = null,
    prefix: String? = null,
    supporting: String? = null,
    isError: Boolean = false,
    highlighted: Boolean = false,
) {
    OutlinedTextField(
        colors = app.fuellog.ui.theme.glassFieldColors(),
        value = value,
        onValueChange = { new -> if (new.count { it == '.' || it == ',' } <= 1 && new.all { it.isDigit() || it == '.' || it == ',' }) onValueChange(new) },
        label = { Text(label) },
        prefix = prefix?.let { { Text(it) } },
        suffix = suffix?.let { { Text(it) } },
        supportingText = supporting?.let { { Text(it) } },
        isError = isError,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        textStyle = if (highlighted) MaterialTheme.typography.bodyLarge.copy(
            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold,
        ) else MaterialTheme.typography.bodyLarge,
        modifier = modifier,
    )
}

@Composable
fun ColorDot(color: Color, size: Int = 12) {
    Box(Modifier.size(size.dp).background(color, CircleShape))
}

@Composable
fun Tag(text: String, container: Color = MaterialTheme.colorScheme.secondaryContainer, content: Color = MaterialTheme.colorScheme.onSecondaryContainer) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = content,
        modifier = Modifier.background(container, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/** One refuel in a list. Used on the home screen and in history. */
@Composable
fun EntryRow(entry: FuelEntry, vehicle: Vehicle, currency: String, showDistance: Double?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val fuel = entry.fuelFor(vehicle)
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(Fmt.shortDate(entry.dateTime) + if (vehicle.isDual) "  ·  " + stringResource(fuel.labelRes) else "", style = MaterialTheme.typography.titleSmall)
            Text(
                "${Fmt.km(entry.odometer)}" + (showDistance?.takeIf { it > 0 || !vehicle.isDual }?.let { "  ·  +${Fmt.km(it)}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.main_entry_by, entry.enteredByName),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (entry.isTankFull) Tag(stringResource(if (fuel == FuelType.CNG) R.string.dual_tag_full else R.string.main_tag_tank_full))
                if (entry.isFuelLightOn) Tag(stringResource(R.string.main_tag_light_on))
            }
        }
        Spacer(Modifier.size(16.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.money(currency, entry.amount), style = MaterialTheme.typography.titleMedium)
            Text(
                "${Fmt.quantity(entry.litres, fuel)} @ ${Fmt.price(currency, entry.pricePerUnit, fuel)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** "Petrol", or "Petrol + CNG" for a vehicle that takes both. */
@Composable
fun fuelLabel(fuel: FuelType, second: FuelType?): String =
    stringResource(fuel.labelRes) + (second?.let { " + " + stringResource(it.labelRes) } ?: "")

/** Distance driven since the previous refuel, keyed by entry id. Entries are newest first. */
fun distancesSincePrevious(newestFirst: List<FuelEntry>): Map<String, Double> {
    val map = HashMap<String, Double>()
    newestFirst.zipWithNext { newer, older -> map[newer.id] = newer.odometer - older.odometer }
    return map
}

/** Top bars are clear: the ambient light and the glass below show through. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun clearTopBar() = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
    containerColor = androidx.compose.ui.graphics.Color.Transparent,
    scrolledContainerColor = androidx.compose.ui.graphics.Color.Transparent,
)
