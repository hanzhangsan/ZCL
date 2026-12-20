package com.zcl.client

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

@Composable
internal fun AccountRoute(l: LauncherState) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    val selected = l.accounts.firstOrNull { it.id == selectedId }
    BackHandler(selected != null) { selectedId = null }
    if (selected != null) {
        Text(selected.name, style = MaterialTheme.typography.headlineSmall)
        Text(if (selected.online) "Microsoft 在线账户" else "离线账户")
        Text(selected.uuid, fontFamily = FontFamily.Monospace)
        if (selected.online) Text("访问令牌过期时间 " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(selected.expiresAt)))
        GroupedList {
            ActionRow(if (selected.id == l.activeAccount?.id) "当前使用的账户" else "切换到此账户", "", Glyph.User) {
                if (!l.authRunning && selected.id != l.activeAccount?.id) { l.selectAccount(selected.id); selectedId = null }
            }
            ActionRow("移除账户", "", Glyph.User) { if (!l.authRunning) removing = true }
        }
        if (removing) AdaptiveDialog("移除 ${selected.name}？", { removing = false }) {
            Text("移除后可以重新添加此账户。")
            Button(onClick = { l.removeAccount(selected.id); selectedId = null; removing = false }) { Text("确认移除") }
            TextButton(onClick = { removing = false }) { Text("取消") }
        }
    } else {
        Text("账户管理", style = MaterialTheme.typography.headlineSmall)
        if (l.accounts.isEmpty()) Text("请添加离线账户或登录 Microsoft。")
        GroupedList {
            l.accounts.forEach { account ->
                ActionRow(account.name, if (account.id == l.activeAccount?.id) "当前账户" else if (account.online) "Microsoft 在线账户" else "离线账户", Glyph.User) { selectedId = account.id }
            }
        }
        AccountChoices(l)
    }
}

@Composable
internal fun AccountChoices(l: LauncherState) {
    var kind by rememberSaveable { mutableStateOf("") }
    GroupedList {
        ActionRow("添加 Microsoft 账户", "使用设备码授权", Glyph.ShieldCheck) { kind = "online" }
        ActionRow("添加离线账户", "仅需一个玩家名称", Glyph.UserPlus) { kind = "offline" }
    }
    if (kind.isNotEmpty()) AddAccountDialog(l, kind) { kind = "" }
}

@Composable
internal fun AddAccountDialog(l: LauncherState, initialKind: String = "", onDismiss: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf(initialKind) }
    var name by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var browserError by remember { mutableStateOf(false) }
    val initialIds = remember { l.accounts.map { it.id }.toSet() }
    val uri = LocalUriHandler.current
    LaunchedEffect(l.accounts, l.authRunning) {
        if (l.accounts.any { it.id !in initialIds } || (submitted && !l.authRunning && l.authStatus.startsWith("已登录为"))) onDismiss()
    }
    AdaptiveDialog(if (kind == "online") "Microsoft 在线账户" else if (kind == "offline") "添加离线账户" else "添加账户", onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (kind) {
                "online" -> {
                    Text("使用设备码登录 Microsoft 正版账户。")
                    l.deviceCode?.let { code ->
                        Text("在授权页输入代码")
                        Text(code.userCode, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace)
                        TextButton(onClick = { browserError = runCatching { uri.openUri(code.verificationUri.toString()) }.isFailure }) { Text("打开 Microsoft 授权页") }
                        if (browserError) Text(code.verificationUri.toString())
                    }
                    if (submitted && l.authStatus.isNotBlank()) Text(l.authStatus)
                    Button(onClick = { submitted = true; l.signIn() }, enabled = !l.authRunning) { Text(if (l.authRunning) "等待授权…" else if (submitted) "重试登录" else "使用 Microsoft 登录") }
                }
                "offline" -> {
                    OutlinedTextField(name, { name = it.take(16) }, label = { Text("用户名（最多 16 字符）") }, singleLine = true)
                    if (submitted && !l.authRunning && l.authStatus.isNotBlank()) Text(l.authStatus)
                    Button(onClick = { submitted = true; l.addOfflineAccount(name) }, enabled = name.isNotBlank() && !l.authRunning) { Text("添加并使用") }
                }
                else -> GroupedList {
                    ActionRow("添加 Microsoft 账户", "使用设备码授权", Glyph.ShieldCheck) { kind = "online" }
                    ActionRow("添加离线账户", "仅需一个玩家名称", Glyph.UserPlus) { kind = "offline" }
                }
            }
        }
    }
}

@Composable
internal fun CurrentUserRow(l: LauncherState, open: () -> Unit) {
    val account = l.activeAccount
    Surface(onClick = open, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Text(account?.name?.take(1)?.uppercase() ?: "?", style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.weight(1f)) {
                Text(account?.name ?: "添加账户", style = MaterialTheme.typography.titleMedium)
                Text(if (account == null) "选择游戏账户" else if (account.online) "Microsoft 正版账户" else "离线账户", style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.Default.ChevronRight, null)
        }
    }
}

@Composable
internal fun AccountSwitcher(l: LauncherState, dismiss: () -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    AdaptiveDialog("切换账户", dismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GroupedList {
                l.accounts.forEach { account ->
                    ActionRow(account.name, if (account.id == l.activeAccount?.id) "当前账户" else if (account.online) "Microsoft 在线账户" else "离线账户", Glyph.User) {
                        if (!l.authRunning) { l.selectAccount(account.id); dismiss() }
                    }
                }
                ActionRow("添加账户", "", Glyph.UserPlus) { adding = true }
                ActionRow("管理账户", "", Glyph.User) { dismiss(); l.openSettingsRoute(SettingsRoute.Accounts) }
            }
        }
    }
    if (adding) AddAccountDialog(l, { adding = false })
}
