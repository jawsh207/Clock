package app.time.clock.ui.worldclock

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.time.clock.R
import app.time.clock.data.zoneCityName
import app.time.clock.data.zoneIds
import app.time.clock.ui.components.SEGMENT_GAP
import app.time.clock.ui.components.SectionHeader
import app.time.clock.ui.components.segmentShape
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * The Clock tab: the time where the phone is, then the places the user keeps, made from the
 * phone's own time zone ids. Times move on each minute.
 */
@Composable
fun ClockTab(
    places: List<String>,
    use24: Boolean,
    contentPadding: PaddingValues,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    // One update at each new minute, which is as often as a clock needs.
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            value = System.currentTimeMillis()
        }
    }
    var adding by rememberSaveable { mutableStateOf(false) }
    val home = ZoneId.systemDefault()
    // A saved place can be gone after a time zone update: skip it rather than crash.
    val shown = places.mapNotNull { id -> runCatching { ZoneId.of(id) }.getOrNull() }

    Column(Modifier.fillMaxSize().padding(contentPadding).verticalScroll(rememberScrollState())) {
        SectionHeader(stringResource(R.string.your_time))
        Column(Modifier.padding(horizontal = 16.dp)) {
            ZoneCard(zone = home, now = now, home = home, use24 = use24, shape = segmentShape(0, 1))
        }

        SectionHeader(stringResource(R.string.places))
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (shown.isEmpty()) {
                Text(
                    stringResource(R.string.no_places_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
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
        Spacer(Modifier.height(96.dp))
    }

    if (adding) {
        AddPlaceDialog(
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

/** One place: its name, how far it is from GMT, the time there, and a remove button. */
@Composable
private fun ZoneCard(
    zone: ZoneId,
    now: Long,
    home: ZoneId,
    use24: Boolean,
    shape: Shape,
    onRemove: (() -> Unit)? = null,
) {
    val day = dayDifference(now, zone, home)
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceBright, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(zoneCityName(zone.id), style = MaterialTheme.typography.titleMedium)
                Text(
                    offsetLabel(zone, now),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(timeText(now, zone, use24), style = MaterialTheme.typography.headlineMedium)
                if (day != 0) {
                    Text(
                        stringResource(if (day > 0) R.string.day_ahead else R.string.day_behind),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.delete))
                }
            }
        }
    }
}

/** Picks a place from the phone's own time zone ids, with a search box. */
@Composable
private fun AddPlaceDialog(
    existing: List<String>,
    now: Long,
    use24: Boolean,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val all = remember { zoneIds() }
    val shown = remember(query, existing) {
        val text = query.trim()
        all.filter { id ->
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
                LazyColumn(Modifier.heightIn(max = 360.dp).padding(top = 8.dp)) {
                    items(shown) { id ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { onPick(id) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(zoneCityName(id), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    offsetLabel(ZoneId.of(id), now),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                timeText(now, ZoneId.of(id), use24),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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

/** "14:05" or "2:05 PM". */
private fun timeText(now: Long, zone: ZoneId, use24: Boolean): String {
    val pattern = if (use24) "HH:mm" else "h:mm a"
    return DateTimeFormatter.ofPattern(pattern, Locale.getDefault())
        .format(Instant.ofEpochMilli(now).atZone(zone))
}

/** "GMT", "GMT+05:30" or "GMT-08:00" for the zone at [now]. */
private fun offsetLabel(zone: ZoneId, now: Long): String {
    val offset: ZoneOffset = zone.rules.getOffset(Instant.ofEpochMilli(now))
    return if (offset.totalSeconds == 0) "GMT" else "GMT" + offset.id
}

/** 1 when the place is a day ahead of the phone, -1 when a day behind, 0 on the same day. */
private fun dayDifference(now: Long, zone: ZoneId, home: ZoneId): Int {
    val there = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val here = Instant.ofEpochMilli(now).atZone(home).toLocalDate()
    return there.compareTo(here).coerceIn(-1, 1)
}
