package dev.xyzlab.mountpoint.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.xyzlab.mountpoint.BuildConfig
import dev.xyzlab.mountpoint.data.Settings
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.components.SectionLabel
import dev.xyzlab.mountpoint.ui.icons.MpIcons
import dev.xyzlab.mountpoint.ui.theme.Accent
import dev.xyzlab.mountpoint.ui.theme.ThemeMode
import dev.xyzlab.mountpoint.ui.theme.isDark
import androidx.compose.foundation.isSystemInDarkTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val settings by vm.settings.collectAsState()
    val s = settings ?: Settings()
    val a = s.appearance
    val dark = isDark(a.mode, isSystemInDarkTheme())

    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            SectionLabel("Theme")
            Card {
                ThemeMode.entries.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().selectable(a.mode == m, role = Role.RadioButton) { vm.updateSettings { it.copy(appearance = it.appearance.copy(mode = m)) } }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(a.mode == m, null)
                        Text(m.label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            SectionLabel("Colour")
            Card {
                SwitchRow("Dynamic colour", "Match your wallpaper", a.dynamicColor) { v -> vm.updateSettings { it.copy(appearance = it.appearance.copy(dynamicColor = v)) } }
                FlowRow(
                    Modifier.padding(16.dp).alpha(if (a.dynamicColor) 0.35f else 1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Accent.entries.forEach { acc ->
                        val selected = acc == a.accent && !a.dynamicColor
                        Box(
                            Modifier.size(40.dp).clip(CircleShape)
                                .then(if (selected) Modifier.border(BorderStroke(3.dp, acc.color(dark)), CircleShape).padding(5.dp).clip(CircleShape) else Modifier)
                                .background(acc.color(dark))
                                .clickable(enabled = !a.dynamicColor) { vm.updateSettings { it.copy(appearance = it.appearance.copy(accent = acc)) } }
                                .semantics { contentDescription = acc.label },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) Icon(MpIcons.Check, null, Modifier.size(18.dp), tint = acc.on(dark))
                        }
                    }
                }
            }
            Card {
                SwitchRow("Match app icon", "Use the accent colour for the icon", a.matchIcon) { v -> vm.updateSettings { it.copy(appearance = it.appearance.copy(matchIcon = v)) } }
            }
            SectionLabel("Files")
            Card {
                SwitchRow("Colour-coded file types", null, a.fileColors) { v -> vm.updateSettings { it.copy(appearance = it.appearance.copy(fileColors = v)) } }
                SwitchRow("Show hidden files", null, s.showHidden) { v -> vm.updateSettings { it.copy(showHidden = v) } }
            }
            SectionLabel("Music")
            Card {
                SwitchRow("Find lyrics online", "For songs without an .lrc file. Sends the title, artist, album and length to LRCLIB", s.lyricsOnline) { v -> vm.updateSettings { it.copy(lyricsOnline = v) } }
            }
            SectionLabel("About")
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text("Mountpoint ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge)
                    Text("Passwords are encrypted with a key kept in this phone's Keystore. They are never backed up.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) { content() }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}
