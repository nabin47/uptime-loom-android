package io.github.nabin47.uptimeloom.ui

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import io.github.nabin47.uptimeloom.BuildConfig
import io.github.nabin47.uptimeloom.R
import io.github.nabin47.uptimeloom.data.ThemeMode
import io.github.nabin47.uptimeloom.stats.fmtClock
import io.github.nabin47.uptimeloom.tracking.TrackingMode
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

const val WEBSITE = "https://nabin47.github.io/uptime-loom-android/"

@Composable
fun SettingsScreen(state: UiState, vm: MainViewModel) {
    val s = state.settings
    val context = LocalContext.current
    val use24h = Fmt.is24h(context)
    var showEvents by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<Uri?>(null) }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.backup(uri) { ok -> Toast.makeText(context, if (ok) "Backup saved" else "Backup failed", Toast.LENGTH_SHORT).show() }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> pendingRestore = uri }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.exportCsv(uri) { ok -> Toast.makeText(context, if (ok) "Exported" else "Export failed", Toast.LENGTH_SHORT).show() }
    }
    var targetText by remember(s.weeklyTargetH) { mutableStateOf(trimFloat(s.weeklyTargetH)) }
    val days = (0 until 7).map { s.weekStart.plus(it.toLong()) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)

        SectionCard(title = "Your week") {
            Label("Week starts on")
            ChipRow(DayOfWeek.values().map { it to it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }, selected = { it == s.weekStart }) { d ->
                vm.updateSettings { it.copy(weekStart = d) }
            }
            Label("Weekend days (not workdays)")
            ChipRow(days.map { it to it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }, selected = { it in s.weekend }) { d ->
                vm.updateSettings { it.copy(weekend = if (d in it.weekend) it.weekend - d else it.weekend + d) }
            }
            Label("Weekly target (hours, 0 = off)")
            OutlinedTextField(
                value = targetText, singleLine = true,
                onValueChange = { v ->
                    targetText = v
                    v.replace(',', '.').toFloatOrNull()?.takeIf { it in 0f..168f }?.let { h -> vm.updateSettings { it.copy(weeklyTargetH = h) } }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = { if (s.dailyTargetMs > 0) Text("= ${io.github.nabin47.uptimeloom.stats.fmtHM(s.dailyTargetMs)} per workday") },
            )
            Label("Work hours (for \"on time\" and \"left early\")")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TimeButton(s.workStartMin, use24h) { m -> vm.updateSettings { it.copy(workStartMin = m) } }
                Text("to")
                TimeButton(s.workEndMin, use24h) { m -> vm.updateSettings { it.copy(workEndMin = m) } }
            }
            Text("15 minutes of leeway either side.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row {
                TextButton(onClick = { vm.updateSettings { it.copy(workStartMin = null, workEndMin = null) } }) { Text("Turn off") }
                TextButton(onClick = { vm.updateSettings { it.copy(workStartMin = 9 * 60, workEndMin = 17 * 60) } }) { Text("Reset to 9–5") }
            }
        }

        SectionCard(title = "Arriving and leaving") {
            Label("How counting starts and stops")
            ModeOption(
                selected = !s.trackOnOpenOnly,
                title = "Automatically (recommended)",
                detail = "Starts when you arrive and stops when you leave, even when the app is closed. Needs location \"Allow all the time\".",
            ) { vm.updateSettings { it.copy(trackOnOpenOnly = false) } }
            ModeOption(
                selected = s.trackOnOpenOnly,
                title = "When I open the app",
                detail = "No background location. Open the app when you arrive and again after you leave; it counts the time in between.",
            ) { vm.updateSettings { it.copy(trackOnOpenOnly = true) } }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            var arrive by remember(s.arriveDelayMin) { mutableStateOf(s.arriveDelayMin.toFloat()) }
            var leave by remember(s.leaveDelayMin) { mutableStateOf(s.leaveDelayMin.toFloat()) }
            Label("Count as arrived after ${arrive.toInt()} min inside an area")
            Slider(value = arrive, onValueChange = { arrive = it }, valueRange = 1f..10f, steps = 8,
                onValueChangeFinished = { vm.updateSettings { it.copy(arriveDelayMin = arrive.toInt()) } })
            Label("Count as left after ${leave.toInt()} min outside all areas")
            Slider(value = leave, onValueChange = { leave = it }, valueRange = 0f..15f, steps = 14,
                onValueChangeFinished = { vm.updateSettings { it.copy(leaveDelayMin = leave.toInt()) } })
            Text(
                if (leave.toInt() == 0) "Every time you leave an area, counting stops (after Android notices, usually 1-3 minutes)."
                else "Trips out shorter than about ${leave.toInt() + arrive.toInt() + 5} minutes (tea, car park) still count as work. Set the leaving time to 0 to stop counting on every exit.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SwitchRow("Notify when tracking starts and stops", s.notifications) { v -> vm.updateSettings { it.copy(notifications = v) } }
            Text(
                if (state.mode == TrackingMode.GEOFENCING) "Tracking: Android geofencing (Google Play services) — uses almost no battery."
                else "Tracking: 15-minute checks (this phone has no Google Play services).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }) { Text("Battery optimisation settings") }
            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://dontkillmyapp.com/"))) }) {
                Text("Tips for your phone brand (dontkillmyapp.com)")
            }
            TextButton(onClick = { showEvents = true }) { Text("Activity log (what the tracker received)") }
        }

        SectionCard(title = "Appearance") {
            ChipRow(ThemeMode.entries.map { it to it.name.lowercase().replaceFirstChar(Char::uppercase) }, selected = { it == s.theme }) { m ->
                vm.updateSettings { it.copy(theme = m) }
            }
            SwitchRow("Use colours from your wallpaper", s.dynamicColor) { v -> vm.updateSettings { it.copy(dynamicColor = v) } }
        }

        SectionCard(title = "Your data", subtitle = "Everything stays on this phone. Keep a copy, move to a new phone, or open it in a spreadsheet.") {
            DataRow(Icons.Outlined.Backup, "Back up everything",
                "Areas, sessions, days off and settings in one file") {
                backupLauncher.launch("uptime-loom-backup-${java.time.LocalDate.now()}.json")
            }
            DataRow(Icons.Outlined.Restore, "Restore from a backup",
                "A backup file, or a spreadsheet exported from the app") {
                restoreLauncher.launch(arrayOf("application/json", "text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream"))
            }
            DataRow(Icons.Outlined.TableChart, "Export as spreadsheet (CSV)",
                "Every session and day off, for Excel or Google Sheets") {
                csvLauncher.launch("uptime-loom-${java.time.LocalDate.now()}.csv")
            }
        }

        SectionCard(title = "About") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painterResource(R.drawable.ic_launcher_foreground_full), contentDescription = null,
                    modifier = Modifier.size(48.dp),
                )
                Column(Modifier.padding(start = 12.dp)) {
                    Text("Uptime Loom", style = MaterialTheme.typography.titleMedium)
                    Text("Version ${BuildConfig.VERSION_NAME} · free and open source",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("Developer", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(DEVELOPER_NAME, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
            Text("Made Uptime Loom for Windows and Android to track work hours without effort.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinkRow(Icons.Outlined.Person, "GitHub: @nabin47", DEVELOPER_GITHUB)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            LinkRow(Icons.Outlined.Language, "Website and updates", WEBSITE)
            LinkRow(Icons.Outlined.Code, "Source code", "https://github.com/nabin47/uptime-loom-android")
            LinkRow(Icons.Outlined.Computer, "Uptime Loom for Windows", "https://github.com/nabin47/uptime-loom")
            LinkRow(Icons.Outlined.PrivacyTip, "Privacy policy", WEBSITE + "privacy.html")
        }
    }

    pendingRestore?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Replace your data?") },
            text = { Text("Restoring replaces the sessions and days off on this phone (and areas and settings, for a full backup) with the ones in the file. Back up first if you want to keep the current data.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestore = null
                    vm.restore(uri) { msg -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } },
        )
    }

    if (showEvents) {
        val events by vm.events.collectAsStateWithLifecycle()
        AlertDialog(
            onDismissRequest = { showEvents = false },
            title = { Text("Activity log") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    if (events.isEmpty()) item { Text("Nothing yet.") }
                    items(events, key = { it.id }) { e ->
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text("${Fmt.dayShort(Fmt.date(e.time))} ${Fmt.time(context, e.time)} · ${e.kind}", style = MaterialTheme.typography.labelMedium)
                            Text(e.detail, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showEvents = false }) { Text("Close") } },
        )
    }
}

const val DEVELOPER_NAME = "Jubair Ahmed Nabin"
const val DEVELOPER_GITHUB = "https://github.com/nabin47"

@Composable
private fun DataRow(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.padding(start = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LinkRow(icon: ImageVector, title: String, url: String) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 16.dp))
    }
}

@Composable
private fun ModeOption(selected: Boolean, title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.padding(top = 12.dp, start = 4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
}

@Composable
private fun <T> ChipRow(options: List<Pair<T, String>>, selected: (T) -> Boolean, onClick: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (v, label) -> FilterChip(selected = selected(v), onClick = { onClick(v) }, label = { Text(label) }) }
    }
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun TimeButton(minutes: Int?, use24h: Boolean, onPicked: (Int) -> Unit) {
    val context = LocalContext.current
    TextButton(onClick = {
        val m = minutes ?: (9 * 60)
        TimePickerDialog(context, { _, h, mm -> onPicked(h * 60 + mm) }, m / 60, m % 60, use24h).show()
    }) { Text(if (minutes == null) "Off" else fmtClock(minutes, use24h), style = MaterialTheme.typography.titleMedium) }
}

private fun trimFloat(f: Float) = if (f % 1f == 0f) f.toInt().toString() else f.toString()
