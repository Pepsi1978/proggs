package de.frank.stacklabor.werftstudio.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.frank.stacklabor.werftstudio.ui.components.GlassHeader
import de.frank.stacklabor.werftstudio.ui.components.RaisedPanel
import de.frank.stacklabor.werftstudio.ui.components.WerftScreen
import de.frank.stacklabor.werftstudio.ui.model.DayLogGroupUi
import de.frank.stacklabor.werftstudio.ui.model.DayLogUi
import de.frank.stacklabor.werftstudio.ui.model.StackLaborCallbacks
import de.frank.stacklabor.werftstudio.ui.model.StackLaborUiState
import de.frank.stacklabor.werftstudio.ui.theme.StackLaborTheme

/** Einnahme-Protokoll: je Tag, was genommen wurde. Ein Tipp auf den Tag klappt die Mittel auf. */
@Composable
fun DayLogScreen(state: StackLaborUiState, callbacks: StackLaborCallbacks) {
    var openDay by rememberSaveable { mutableStateOf<String?>(null) }
    WerftScreen {
        Column(Modifier.fillMaxSize()) {
            GlassHeader(title = "Einnahme-Protokoll", subtitle = "Was du an welchem Tag genommen hast", onBack = callbacks.onBack)
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Text(
                        "Selbst erfasst: Es zählt nur, was du angehakt hast. Standard: Du hast nichts angehakt, dein Plan dieses Tages gilt als genommen.",
                        Modifier.padding(horizontal = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = StackLaborTheme.colors.textMuted,
                    )
                }
                items(state.dayLogs, key = { it.id }) { day ->
                    DayCard(day, open = openDay == day.id) { openDay = if (openDay == day.id) null else day.id }
                }
            }
        }
    }
}

@Composable
private fun DayCard(day: DayLogUi, open: Boolean, onClick: () -> Unit) {
    val colors = StackLaborTheme.colors
    val tint = if (day.edited) colors.accent else colors.textMuted
    RaisedPanel(Modifier.fillMaxWidth(), onClick = onClick) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (day.today) "Heute, ${day.title}" else day.title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                    Text(
                        when {
                            day.today && !day.edited -> "Noch nichts angehakt"
                            day.count == 1 -> "1 Mittel genommen"
                            else -> "${day.count} Mittel genommen"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    if (day.edited) "Selbst erfasst" else "Standard",
                    Modifier.clip(CircleShape).background(tint.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = tint,
                    maxLines = 1,
                )
            }
            if (open) {
                Groups(day.groups)
                if (day.skipped.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text(if (day.today) "Bisher nicht angehakt" else "Nicht genommen", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.red)
                    Groups(day.skipped)
                }
            }
        }
    }
}

@Composable
private fun Groups(groups: List<DayLogGroupUi>) {
    groups.forEach { group ->
        Spacer(Modifier.height(10.dp))
        Text(group.stack, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = StackLaborTheme.colors.accent)
        group.lines.forEach { line -> Text(line, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodySmall) }
    }
}
