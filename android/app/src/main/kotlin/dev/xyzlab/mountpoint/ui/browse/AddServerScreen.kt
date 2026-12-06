package dev.xyzlab.mountpoint.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import dev.xyzlab.mountpoint.ui.icons.ServerIcon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.xyzlab.mountpoint.data.Server
import dev.xyzlab.mountpoint.ui.AppViewModel
import dev.xyzlab.mountpoint.ui.icons.MpIcons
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddServerScreen(vm: AppViewModel, editId: String?, onDone: (String) -> Unit, onClose: () -> Unit) {
    val existing = editId?.let { vm.server(it) }
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var host by rememberSaveable { mutableStateOf(existing?.host ?: "") }
    var user by rememberSaveable { mutableStateOf(existing?.username ?: "") }
    var password by rememberSaveable { mutableStateOf("") }
    var share by rememberSaveable { mutableStateOf(existing?.share ?: "") }
    var alt by rememberSaveable { mutableStateOf(existing?.altHost ?: "") }
    var port by rememberSaveable { mutableStateOf((existing?.port ?: 445).toString()) }
    var domain by rememberSaveable { mutableStateOf(existing?.domain ?: "") }
    var icon by rememberSaveable { mutableStateOf(ServerIcon.of(existing?.icon)) }
    var encrypt by rememberSaveable { mutableStateOf(existing?.encrypt ?: false) }
    var advanced by rememberSaveable { mutableStateOf(existing?.let { it.altHost.isNotEmpty() || it.port != 445 || it.domain.isNotEmpty() || it.encrypt } ?: false) }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by rememberSaveable { mutableStateOf(false) }
    val nearby by vm.nearby.collectAsState()
    val scope = rememberCoroutineScope()
    val keepsPassword = existing != null && vm.hasPassword(existing.id)

    val context = androidx.compose.ui.platform.LocalContext.current
    var canScan by remember { mutableStateOf(LocalNetwork.granted(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { canScan = it }
    LaunchedEffect(Unit) { if (existing == null && !canScan) LocalNetwork.permission?.let { ask.launch(it) } }
    DisposableEffect(canScan, existing) {
        if (existing == null && canScan) vm.startDiscovery()
        onDispose { vm.stopDiscovery() }
    }

    fun build() = Server(
        id = existing?.id ?: "",
        name = name.trim().ifEmpty { ServerForm.cleanHost(host) },
        host = ServerForm.cleanHost(host),
        altHost = ServerForm.cleanHost(alt),
        port = port.toIntOrNull() ?: 445,
        username = user.trim(),
        domain = domain.trim(),
        share = share.trim().trim('/', '\\'),
        encrypt = encrypt,
        icon = icon.name.lowercase(),
        createdAt = existing?.createdAt ?: System.currentTimeMillis(),
    )

    fun secret() = password.ifEmpty { null } ?: if (keepsPassword) null else ""

    fun save() {
        val error = ServerForm.validate(name, host, port)
        if (error != null) { message = error; return }
        vm.save(build(), secret()) { onDone(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "Add server" else "Edit server") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(MpIcons.Close, "Close") } },
                actions = { TextButton(onClick = ::save) { Text("Save", fontWeight = FontWeight.SemiBold) } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (nearby.isNotEmpty()) {
                Text("Found nearby", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    nearby.forEach { n ->
                        AssistChip(
                            onClick = { host = n.host; port = n.port.toString(); if (name.isBlank()) name = n.name },
                            label = { Text(n.name) },
                            leadingIcon = { Icon(MpIcons.Server, null, Modifier.size(18.dp)) },
                        )
                    }
                }
            }
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
            Text("Icon", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ServerIcon.entries.forEach { option ->
                    val on = option == icon
                    Column(
                        Modifier.width(64.dp).clip(RoundedCornerShape(16.dp))
                            .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                            .selectable(on, role = Role.RadioButton) { icon = option }
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(option.vector, null, tint = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(option.label, style = MaterialTheme.typography.labelSmall, color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            OutlinedTextField(
                host, { host = it }, Modifier.fillMaxWidth(),
                label = { Text("Address") },
                supportingText = { Text("Local name, IP or Tailscale name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            )
            OutlinedTextField(
                user, { user = it }, Modifier.fillMaxWidth(),
                label = { Text("Username") },
                supportingText = { Text("Leave empty for guest access") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            )
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth(),
                label = { Text("Password") },
                placeholder = { if (keepsPassword) Text("Unchanged") },
                singleLine = true,
                enabled = user.isNotBlank(),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                trailingIcon = { IconButton(onClick = { showPassword = !showPassword }) { Icon(if (showPassword) MpIcons.EyeOff else MpIcons.Eye, if (showPassword) "Hide password" else "Show password") } },
            )
            OutlinedTextField(
                share, { share = it }, Modifier.fillMaxWidth(),
                label = { Text("Share") },
                supportingText = { Text("Optional. Opens this share straight away") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            )
            Row(
                Modifier.fillMaxWidth().clickable { advanced = !advanced }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Advanced", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Icon(MpIcons.Down, null)
            }
            if (advanced) {
                OutlinedTextField(
                    alt, { alt = it }, Modifier.fillMaxWidth(),
                    label = { Text("Alternate address") },
                    supportingText = { Text("Used when the main address can't be reached") },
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
            message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        val error = ServerForm.validate(name, host, port)
                        if (error != null) { message = error; return@OutlinedButton }
                        busy = true
                        message = "Connecting"
                        scope.launch {
                            val s = build()
                            val result = vm.test(s, password.ifEmpty { if (keepsPassword) null else "" })
                            message = result.fold({ "Connected through $it" }, { it.message ?: "Could not connect" })
                            busy = false
                        }
                    },
                ) { Text("Test connection") }
                Spacer(Modifier.weight(1f))
                Button(onClick = ::save, enabled = !busy) { Text("Connect") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
