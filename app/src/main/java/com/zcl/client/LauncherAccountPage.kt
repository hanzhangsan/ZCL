package com.zcl.client

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

@Composable
internal fun AccountRoute(launcher: LauncherState) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    val selected = launcher.accounts.firstOrNull { it.id == selectedId }
    BackHandler(enabled = selected != null) { selectedId = null }
    if (selected != null) {
        Text(selected.name, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (selected.online) "Microsoft 在线账户" else "离线账户")
                Text(selected.uuid, fontFamily = FontFamily.Monospace)
                if (selected.online) Text("访问令牌过期时间 " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(selected.expiresAt)))
                Button(onClick = { launcher.selectAccount(selected.id); selectedId = null }, enabled = selected.id != launcher.activeAccount?.id && !launcher.authRunning) { Text(if (selected.id == launcher.activeAccount?.id) "当前使用的账户" else "切换到此账户") }
                OutlinedButton(onClick = { removing = true }, enabled = !launcher.authRunning) { Text("移除账户") }
                TextButton(onClick = { selectedId = null }) { Text("返回账户列表") }
            }
        }
        if (removing) AlertDialog(onDismissRequest = { removing = false }, title = { Text("移除 ${selected.name}？") },
            confirmButton = { TextButton(onClick = { launcher.removeAccount(selected.id); selectedId = null; removing = false }) { Text("确认移除") } },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("取消") } })
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("账户管理", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            FilledTonalButton(onClick = { adding = true }) { Icon(Icons.Default.Add, null); Text("添加账户") }
        }
        Spacer(Modifier.height(12.dp))
        if (launcher.accounts.isEmpty()) Text("请添加离线账户或登录 Microsoft。")
        launcher.accounts.forEach { account ->
            Card(onClick = { selectedId = account.id }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                ListItem(headlineContent = { Text(account.name) },
                    supportingContent = { Text(if (account.online) "Microsoft 在线账户" else "离线账户") },
                    trailingContent = { if (account.id == launcher.activeAccount?.id) Icon(Icons.Default.Check, "当前账户") else Icon(Icons.Default.ChevronRight, null) })
            }
        }
        if (launcher.authStatus.isNotBlank()) Text(launcher.authStatus, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (adding) AddAccountDialog(launcher) { adding = false }
}

@Composable
internal fun AddAccountDialog(launcher: LauncherState, onDismiss: () -> Unit) {
    val initialIds = remember { launcher.accounts.map { it.id }.toSet() }
    val uri = LocalUriHandler.current
    var name by rememberSaveable { mutableStateOf("") }
    var browserError by remember { mutableStateOf(false) }
    LaunchedEffect(launcher.accounts.map { it.id }) {
        if (launcher.accounts.any { it.id !in initialIds }) onDismiss()
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("添加账户") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Microsoft 在线账户", style = MaterialTheme.typography.titleMedium)
            Button(onClick = launcher::signIn, enabled = !launcher.authRunning) { Text(if (launcher.authRunning) "等待授权…" else "使用 Microsoft 登录") }
            launcher.deviceCode?.let { code ->
                Text("在授权页输入代码")
                Text(code.userCode, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace)
                TextButton(onClick = { browserError = runCatching { uri.openUri(code.verificationUri.toString()) }.isFailure }) { Text("打开 Microsoft 授权页") }
                if (browserError) Text(code.verificationUri.toString())
            }
            HorizontalDivider()
            Text("离线账户", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(value = name, onValueChange = { name = it.take(16) }, label = { Text("用户名（最多 16 字符）") }, singleLine = true)
            FilledTonalButton(onClick = { launcher.addOfflineAccount(name) }, enabled = name.isNotBlank() && !launcher.authRunning) { Text("添加并使用") }
            if (launcher.authStatus.isNotBlank()) Text(launcher.authStatus, style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

@Composable
internal fun AccountSwitcher(l: LauncherState, dismiss: () -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("切换账户") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            l.accounts.forEach { account ->
                ListItem(headlineContent = { Text(account.name) },
                    supportingContent = { Text(if (account.online) "Microsoft 在线账户" else "离线账户") },
                    trailingContent = {
                        if (account.id == l.activeAccount?.id) Icon(Icons.Default.Check, "当前账户")
                        else TextButton(onClick = { l.selectAccount(account.id); dismiss() }) { Text("切换") }
                    })
            }
            FilledTonalButton(onClick = { adding = true }) { Icon(Icons.Default.Add, null); Text("添加账户") }
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } })
    if (adding) AddAccountDialog(l) { adding = false }
}

@Composable
internal fun AccountChoices(l: LauncherState) {
    var offline by rememberSaveable { mutableStateOf(false) }
    var browserError by remember { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    GroupedList {
        ActionRow("添加 Microsoft 账户", "使用设备码授权", Glyph.ShieldCheck) { l.signIn() }
        ActionRow("添加离线账户", "仅需一个玩家名称", Glyph.UserPlus) { offline = true }
    }
    l.deviceCode?.let { code ->
        Text("在授权页输入代码")
        Text(code.userCode, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace)
        TextButton(onClick = { browserError = runCatching { uri.openUri(code.verificationUri.toString()) }.isFailure }) { Text("打开 Microsoft 授权页") }
        if (browserError) Text(code.verificationUri.toString())
    }
    if (l.authStatus.isNotBlank()) Text(l.authStatus)
    if (offline) {
        var name by rememberSaveable { mutableStateOf("") }
        AdaptiveDialog("添加离线账户", { offline = false }) {
            OutlinedTextField(name, { name = it.take(16) }, label = { Text("用户名") }, singleLine = true)
            Button(onClick = { l.addOfflineAccount(name); offline = false }, enabled = name.isNotBlank() && !l.authRunning) { Text("添加并使用") }
        }
    }
}

@Composable
internal fun CurrentUserRow(l: LauncherState, open: () -> Unit) {
    ActionRow(l.activeAccount?.name ?: "添加账户",
        l.activeAccount?.let { if (it.online) "Microsoft 正版账户" else "离线账户" } ?: "选择游戏账户",
        Glyph.User, open)
}
