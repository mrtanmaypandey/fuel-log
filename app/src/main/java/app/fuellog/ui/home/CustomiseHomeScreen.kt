package app.fuellog.ui.home

import app.fuellog.ui.theme.GlassCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.fuellog.R
import app.fuellog.ui.common.BackTopBar
import app.fuellog.ui.common.Centered
import app.fuellog.ui.common.repo

/** Show, hide, reorder and resize home tiles. Arrow buttons instead of drag, so it works with gloves and on car screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomiseHomeScreen(onBack: () -> Unit) {
    val prefs = repo().prefs
    val stored by prefs.homeTiles.collectAsStateWithLifecycle()
    val slots = HomeLayout.parse(stored)
    val haptics = app.fuellog.ui.common.rememberHaptics()
    fun save(l: List<TileSlot>) { haptics.detent(); prefs.setHomeTiles(HomeLayout.serialize(l)) }

    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, 
        topBar = {
            BackTopBar(stringResource(R.string.tile_customise), onBack)
        },
    ) { padding ->
        Centered(Modifier.padding(padding)) {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text(stringResource(R.string.tile_customise_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                itemsIndexed(slots, key = { _, s -> s.tile.name }) { i, s ->
                    val name = app.fuellog.domain.Units.swap(stringResource(s.tile.titleRes))
                    GlassCard(
                        Modifier.animateItem(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (s.visible) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface,
                        ),
                    ) {
                        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    name, style = MaterialTheme.typography.titleMedium,
                                    color = if (s.visible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (s.visible) {
                                    val half = stringResource(R.string.tile_half); val fullName = stringResource(R.string.tile_full)
                                    app.fuellog.ui.common.GlidePills(
                                        listOf(false, true), s.full, { if (it) fullName else half },
                                        { full -> save(slots.map { if (it.tile == s.tile) it.copy(full = full) else it }) },
                                        Modifier.padding(top = 8.dp), itemHeight = 40.dp, haptic = false,
                                    )
                                } else {
                                    Text(stringResource(R.string.tile_hidden), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            IconButton(onClick = { save(HomeLayout.move(slots, i, -1)) }, enabled = i > 0) {
                                Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.tile_move_up, name))
                            }
                            IconButton(onClick = { save(HomeLayout.move(slots, i, 1)) }, enabled = i < slots.lastIndex) {
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.tile_move_down, name))
                            }
                            Switch(
                                checked = s.visible,
                                onCheckedChange = { on -> save(slots.map { if (it.tile == s.tile) it.copy(visible = on) else it }) },
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                        }
                    }
                }
                if (stored != null) item {
                    app.fuellog.ui.common.HoldToConfirm(stringResource(R.string.tile_reset), { prefs.setHomeTiles(null) }, Modifier.fillMaxWidth().padding(top = 8.dp), tone = app.fuellog.ui.common.HoldTone.Glass)
                }
            }
        }
    }
}
