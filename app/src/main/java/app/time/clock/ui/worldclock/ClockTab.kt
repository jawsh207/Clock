package app.time.clock.ui.worldclock

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.time.clock.R
import app.time.clock.data.awayHomeZone
import app.time.clock.data.dateText
import app.time.clock.data.dayDifference
import app.time.clock.data.offsetLabel
import app.time.clock.data.timeText
import app.time.clock.data.zoneCityName
import app.time.clock.ui.components.EmptyState
import app.time.clock.ui.components.SEGMENT_GAP
import app.time.clock.ui.components.SectionHeader
import app.time.clock.ui.components.segmentShape
import java.time.ZoneId

/**
 * The Clock tab: the time where the phone is, then the places the user keeps, made from the
 * phone's own time zone ids. [now] comes from the app's one clock, a minute at a time.
 */
@Composable
fun ClockTab(
    places: List<String>,
    offeredZones: List<String>,
    now: Long,
    use24: Boolean,
    autoHomeClock: Boolean,
    homeZone: String?,
    contentPadding: PaddingValues,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    val home = ZoneId.systemDefault()
    // Away from home, home's time shows under the phone's own, as on the system's clock app.
    val away = awayHomeZone(autoHomeClock, homeZone, home, now)
    val shown = places.mapNotNull { id -> runCatching { ZoneId.of(id) }.getOrNull() }

    Column(Modifier.fillMaxSize().padding(contentPadding).verticalScroll(rememberScrollState())) {
        SectionHeader(stringResource(R.string.your_time))
        HomeClock(now = now, zone = home, use24 = use24)

        if (away != null) {
            SectionHeader(stringResource(R.string.home_time))
            Column(Modifier.padding(horizontal = 16.dp)) {
                ZoneCard(
                    zone = away,
                    now = now,
                    home = home,
                    use24 = use24,
                    shape = segmentShape(0, 1),
                    onRemove = null,
                )
            }
        }

        SectionHeader(stringResource(R.string.places))
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (shown.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.Public,
                    title = stringResource(R.string.no_places),
                    body = stringResource(R.string.no_places_body),
                    action = {
                        OutlinedButton(onClick = { adding = true }) {
                            Text(stringResource(R.string.add_place))
                        }
                    },
                )
            } else {
                shown.forEachIndexed { index, zone ->
                    if (index > 0) Spacer(Modifier.height(SEGMENT_GAP))
                    ZoneCard(
                        zone = zone,
                        now = now,
                        home = home,
                        use24 = use24,
                        shape = segmentShape(index, shown.size),
                        onRemove = { onRemove(zone.id) },
                    )
                }
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.add_place))
                }
            }
        }
        Spacer(Modifier.height(96.dp))
    }

    if (adding) {
        AddPlaceDialog(
            offered = offeredZones,
            existing = places,
            now = now,
            use24 = use24,
            onPick = { id ->
                onAdd(id)
                adding = false
            },
            onDismiss = { adding = false },
        )
    }
}

/**
 * The phone's own time, large, with the place, the time zone and the date under it.
 * It has no card of its own: only the places below it are cards.
 */
@Composable
private fun HomeClock(now: Long, zone: ZoneId, use24: Boolean) {
    val city = zoneCityName(zone.id)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(timeText(now, zone, use24), style = MaterialTheme.typography.displayLarge)
        Spacer(Modifier.height(4.dp))
        Text(city, style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.zone_line, zone.id, offsetLabel(zone, now)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            dateText(now, zone),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One place: its name, how far it is from GMT, the time there, and a remove button. */
@Composable
private fun ZoneCard(
    zone: ZoneId,
    now: Long,
    home: ZoneId,
    use24: Boolean,
    shape: Shape,
    onRemove: (() -> Unit)?,
) {
    val city = zoneCityName(zone.id)
    val day = dayDifference(now, zone, home)
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceBright, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .padding(start = 20.dp, end = if (onRemove == null) 20.dp else 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The two text columns are read as one item each. The remove button stays outside
            // them, so a screen reader can reach it on its own.
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(city, style = MaterialTheme.typography.titleMedium)
                Text(
                    offsetLabel(zone, now),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(Modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.End) {
                Text(timeText(now, zone, use24), style = MaterialTheme.typography.headlineMedium)
                if (day != 0) {
                    Text(
                        stringResource(if (day > 0) R.string.day_ahead else R.string.day_behind),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            // The home clock comes and goes by itself, so it has no remove button.
            if (onRemove != null) {
                IconButton(onClick = onRemove) {
                    Icon(
                        Icons.Rounded.Close,
                        stringResource(R.string.delete_place, city),
                    )
                }
            }
        }
    }
}

/** Picks a place from the phone's own time zone ids, with a search box. */
@Composable
private fun AddPlaceDialog(
    offered: List<String>,
    existing: List<String>,
    now: Long,
    use24: Boolean,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val zones = remember(offered) { offered.map { id -> id to ZoneId.of(id) } }
    val shown = remember(query, zones, existing) {
        val text = query.trim()
        zones.filter { (id, _) ->
            id !in existing && (text.isEmpty() || zoneCityName(id).contains(text, true) || id.contains(text, true))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_place)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.search_places)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (zones.isEmpty()) {
                    CircularProgressIndicator(Modifier.padding(top = 24.dp).size(24.dp))
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp).padding(top = 8.dp)) {
                        items(shown, key = { (id, _) -> id }) { (id, zone) ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable { onPick(id) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(zoneCityName(id), style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        offsetLabel(zone, now),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    timeText(now, zone, use24),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
