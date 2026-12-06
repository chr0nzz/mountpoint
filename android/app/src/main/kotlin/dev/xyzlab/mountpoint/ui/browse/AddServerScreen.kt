package dev.xyzlab.mountpoint.ui.browse

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.xyzlab.mountpoint.data.Server
import dev.xyzlab.mountpoint.smb.ShareEntry
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.Status
import dev.xyzlab.mountpoint.ui.components.SectionLabel
import dev.xyzlab.mountpoint.ui.components.Tile
import dev.xyzlab.mountpoint.ui.icons.MpIcons
import dev.xyzlab.mountpoint.ui.icons.ServerIcon
import kotlinx.coroutines.launch

object LocalNetwork {
    val permission: String? = if (android.os.Build.VERSION.SDK_INT >= 37) "android.permission.ACCESS_LOCAL_NETWORK" else null

    fun granted(context: android.content.Context): Boolean =
        permission == null || context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
}

object ServerForm {
    fun validate(name: String, host: String, port: String): String? = when {
        host.isBlank() -> "Enter an address"
        host.trim().contains(' ') || host.trim().contains('/') || host.trim().contains('\\') -> "Enter just the address, without slashes or a share"
        port.toIntOrNull()?.let { it in 1..65535 } != true -> "Port must be between 1 and 65535"
        name.length > 60 -> "Name is too long"
        else -> null
    }

    fun cleanHost(input: String) = input.trim().removePrefix("smb://").trimEnd('/')
}

@Composable
fun AddServerScreen(vm: AppViewModel, editId: String?, onDone: (String) -> Unit, onClose: () -> Unit, onRemoved: () -> Unit = onClose) {
    val existing = editId?.let { vm.server(it) }
    var step by rememberSaveable { mutableStateOf(if (existing != null) 1 else 0) }
    var foundName by rememberSaveable { mutableStateOf("") }
    var foundHost by rememberSaveable { mutableStateOf("") }
    var foundPort by rememberSaveable { mutableStateOf(445) }
    if (step == 0) {
        ServerStart(
            vm,
            onClose = onClose,
            onPick = { name, host, port -> foundName = name; foundHost = host; foundPort = port; step = 1 },
            onManual = { foundName = ""; foundHost = ""; foundPort = 445; step = 1 },
        )
    } else {
        androidx.activity.compose.BackHandler(existing == null) { step = 0 }
        ServerEditor(vm, existing, foundName, foundHost, foundPort, onBack = { if (existing == null) step = 0 else onClose() }, onDone = onDone, onRemoved = onRemoved)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ServerStart(vm: AppViewModel, onClose: () -> Unit, onPick: (String, String, Int) -> Unit, onManual: () -> Unit) {
    val context = LocalContext.current
    val nearby by vm.nearby.collectAsState()
    var canScan by remember { mutableStateOf(LocalNetwork.granted(context)) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { canScan = it; asked = true }
    LaunchedEffect(Unit) { if (!canScan && !asked) LocalNetwork.permission?.let { ask.launch(it) } }
    DisposableEffect(canScan) {
        if (canScan) vm.startDiscovery()
        onDispose { vm.stopDiscovery() }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add server") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(MpIcons.Close, "Close") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("On this network")
            if (!canScan) {
                Card {
                    Text("Find servers on your Wi-Fi", style = MaterialTheme.typography.titleSmall)
                    Text("Mountpoint needs access to devices on your local network to find them.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = { LocalNetwork.permission?.let { ask.launch(it) } }) { Text("Allow") }
                }
            } else if (nearby.isEmpty()) {
                Card {
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text("Looking for servers. They show up here when they're on the same Wi-Fi as this phone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
                    nearby.forEach { n ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(n.name, n.host, n.port) }.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Tile(MpIcons.Nas, MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Text(n.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${n.host} · Found nearby", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(MpIcons.Forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            SectionLabel("Somewhere else")
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onManual).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Tile(MpIcons.Plus, MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text("Enter an address", style = MaterialTheme.typography.bodyLarge)
                    Text("IP address, local name or Tailscale name", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(MpIcons.Forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ServerEditor(
    vm: AppViewModel,
    existing: Server?,
    foundName: String,
    foundHost: String,
    foundPort: Int,
    onBack: () -> Unit,
    onDone: (String) -> Unit,
    onRemoved: () -> Unit,
) {
    val found = existing == null && foundHost.isNotEmpty()
    var name by rememberSaveable { mutableStateOf(existing?.name ?: foundName) }
    var host by rememberSaveable { mutableStateOf(existing?.host ?: foundHost) }
    var guest by rememberSaveable { mutableStateOf(existing?.guest ?: false) }
    var user by rememberSaveable { mutableStateOf(existing?.username ?: "") }
    var password by rememberSaveable { mutableStateOf("") }
    var share by rememberSaveable { mutableStateOf(existing?.share ?: "") }
    var alt by rememberSaveable { mutableStateOf(existing?.altHost ?: "") }
    var port by rememberSaveable { mutableStateOf((existing?.port ?: foundPort).toString()) }
    var domain by rememberSaveable { mutableStateOf(existing?.domain ?: "") }
    var icon by rememberSaveable { mutableStateOf(ServerIcon.of(existing?.icon)) }
    var encrypt by rememberSaveable { mutableStateOf(existing?.encrypt ?: false) }
    var advanced by rememberSaveable { mutableStateOf(existing?.let { it.altHost.isNotEmpty() || it.port != 445 || it.domain.isNotEmpty() || it.encrypt } ?: false) }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var iconSheet by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val status by vm.status.collectAsState()
    val scope = rememberCoroutineScope()
    val keepsPassword = existing != null && vm.hasPassword(existing.id)

    fun build() = Server(
        id = existing?.id ?: "",
        name = name.trim().ifEmpty { ServerForm.cleanHost(host) },
        host = ServerForm.cleanHost(host),
        altHost = ServerForm.cleanHost(alt),
        port = port.toIntOrNull() ?: 445,
        username = if (guest) "" else user.trim(),
        domain = domain.trim(),
        share = share.trim().trim('/', '\\'),
        encrypt = encrypt,
        icon = icon.name.lowercase(),
        createdAt = existing?.createdAt ?: System.currentTimeMillis(),
    )

    fun secret(): String? = if (guest) "" else password.ifEmpty { null } ?: if (keepsPassword) null else ""

    fun problem(): String? = ServerForm.validate(name, host, port) ?: if (!guest && user.isBlank()) "Enter a username, or choose Guest" else null

    fun save() {
        problem()?.let { result = false to it; return }
        vm.save(build(), secret()) { onDone(it) }
    }

    val subtitle = when {
        existing != null -> when (val s = status[existing.id]) {
            is Status.Online -> "Connected via ${s.address}" + (s.space?.let { sp -> " · ${dev.xyzlab.mountpoint.data.Listing.size(sp.free)} free" } ?: "")
            is Status.Offline -> s.reason
            else -> existing.host
        }
        found -> "Found on this network"
        else -> "New server"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "Add server" else "Edit server") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(if (existing == null) MpIcons.Back else MpIcons.Close, if (existing == null) "Back" else "Close") } },
                actions = { TextButton(onClick = ::save) { Text("Save", fontWeight = FontWeight.SemiBold) } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.clip(RoundedCornerShape(18.dp)).clickable { iconSheet = true }) { Tile(icon.vector, MaterialTheme.colorScheme.primary, 56.dp, 28.dp) }
                Column(Modifier.weight(1f)) {
                    Text(name.ifBlank { ServerForm.cleanHost(host).ifBlank { "New server" } }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = { iconSheet = true }) { Text("Icon") }
            }

            SectionLabel("Server")
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
            OutlinedTextField(
                host, { host = it; result = null }, Modifier.fillMaxWidth(),
                label = { Text("Address") },
                supportingText = { Text("Local name, IP or Tailscale name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            )

            SectionLabel("Sign in")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(selected = !guest, onClick = { guest = false; result = null }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Account") }
                SegmentedButton(selected = guest, onClick = { guest = true; result = null }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Guest") }
            }
            if (!guest) {
                OutlinedTextField(user, { user = it; result = null }, Modifier.fillMaxWidth(), label = { Text("Username") }, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                OutlinedTextField(
                    password, { password = it; result = null }, Modifier.fillMaxWidth(),
                    label = { Text("Password") },
                    placeholder = { if (keepsPassword) Text("Unchanged") },
                    supportingText = { Text("Kept encrypted on this phone") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    trailingIcon = { IconButton(onClick = { showPassword = !showPassword }) { Icon(if (showPassword) MpIcons.EyeOff else MpIcons.Eye, if (showPassword) "Hide password" else "Show password") } },
                )
            } else {
                Text("Opens shares that allow guest access, without a password.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            SectionLabel("Share")
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable {
                    problem()?.let { result = false to it } ?: run { picking = true }
                }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(share.ifBlank { "All shares" }, style = MaterialTheme.typography.bodyLarge)
                    Text(if (share.isBlank()) "Shows every share this login can open" else "Opens this share straight away", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("Browse shares", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }

            FilledTonalButton(
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                onClick = {
                    problem()?.let { result = false to it; return@FilledTonalButton }
                    busy = true
                    result = null
                    scope.launch {
                        val r = vm.test(build(), secret())
                        result = r.fold({ true to "Connected via $it" }, { false to (it.message ?: "Could not connect") })
                        busy = false
                    }
                },
            ) { Text(if (busy) "Connecting" else "Test connection") }
            result?.let { (ok, text) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(if (ok) MpIcons.Check else MpIcons.Close, null, Modifier.size(18.dp), tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                }
            }

            Row(Modifier.fillMaxWidth().clickable { advanced = !advanced }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Advanced", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Icon(if (advanced) MpIcons.Down else MpIcons.Forward, null)
            }
            if (advanced) {
                OutlinedTextField(
                    alt, { alt = it }, Modifier.fillMaxWidth(),
                    label = { Text("Alternate address") },
                    supportingText = { Text("Used when the main address can't be reached, for example a Tailscale name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                )
                OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(), label = { Text("Port") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(domain, { domain = it }, Modifier.fillMaxWidth(), label = { Text("Domain") }, supportingText = { Text("Usually empty") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Require encryption", style = MaterialTheme.typography.bodyLarge)
                        Text("SMB3 only", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(encrypt, { encrypt = it })
                }
            }

            if (existing == null) {
                Button(onClick = ::save, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Add server") }
            } else {
                OutlinedButton(onClick = { confirmRemove = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text("Remove server", color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(32.dp).navigationBarsPadding())
        }
    }

    if (picking) {
        SharePicker(vm, build(), secret(), current = share, onPick = { share = it; picking = false }, onDismiss = { picking = false })
    }

    if (iconSheet) {
        ModalBottomSheet(onDismissRequest = { iconSheet = false }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Icon", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ServerIcon.entries.forEach { option ->
                        val on = option == icon
                        Column(
                            Modifier.width(72.dp).clip(RoundedCornerShape(16.dp))
                                .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                                .selectable(on, role = Role.RadioButton) { icon = option; iconSheet = false }
                                .padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(option.vector, null, tint = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(option.label, style = MaterialTheme.typography.labelSmall, color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    if (confirmRemove && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${existing.name}?") },
            text = { Text("Its favourites, recent items and offline files on this phone are removed too. Nothing is deleted from the server.") },
            confirmButton = { TextButton(onClick = { confirmRemove = false; vm.delete(existing.id); onRemoved() }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SharePicker(vm: AppViewModel, server: Server, secret: String?, current: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var shares by remember { mutableStateOf<Result<List<ShareEntry>>?>(null) }
    LaunchedEffect(Unit) { shares = vm.sharesFor(server.copy(share = ""), secret) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(bottom = 28.dp).verticalScroll(rememberScrollState())) {
            Text("Choose a share", Modifier.padding(horizontal = 24.dp, vertical = 6.dp), style = MaterialTheme.typography.titleMedium)
            val r = shares
            when {
                r == null -> LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(24.dp))
                r.isFailure -> Text(r.exceptionOrNull()?.message ?: "Could not list shares", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error)
                else -> {
                    PickRow("All shares", "Show every share this login can open", current.isBlank()) { onPick("") }
                    r.getOrDefault(emptyList()).forEach { s -> PickRow(s.name, s.remark.ifBlank { null }, s.name.equals(current, ignoreCase = true)) { onPick(s.name) } }
                }
            }
        }
    }
}

@Composable
private fun PickRow(title: String, subtitle: String?, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Tile(MpIcons.Folder, MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (on) Icon(MpIcons.Check, null, tint = MaterialTheme.colorScheme.primary)
    }
}
