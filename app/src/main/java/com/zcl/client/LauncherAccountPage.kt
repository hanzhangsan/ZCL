package com.zcl.client

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zcl.client.auth.Account
import com.zcl.client.auth.MicrosoftAuth
import com.zcl.client.ui.OreButton
import com.zcl.client.ui.OreCard
import com.zcl.client.ui.OreColors
import com.zcl.client.ui.OreDivider
import com.zcl.client.ui.OreLabel
import com.zcl.client.ui.OreSectionTitle
import com.zcl.client.ui.OreStatRow

@Composable
internal fun AccountRoute(launcher: LauncherState) {
    AccountPage(
        accounts = launcher.accounts,
        active = launcher.activeAccount,
        status = launcher.authStatus,
        device = launcher.deviceCode,
        running = launcher.authRunning,
        onSignIn = launcher::signIn,
        onAddOffline = launcher::addOfflineAccount,
        onSelect = launcher::selectAccount,
        onRemove = launcher::removeAccount,
    )
}

@Composable
private fun AccountPage(
    accounts: List<Account>,
    active: Account?,
    status: String,
    device: MicrosoftAuth.DeviceCode?,
    running: Boolean,
    onSignIn: () -> Unit,
    onAddOffline: (String) -> Unit,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    var openFailure by remember { mutableStateOf(false) }
    var offlineName by rememberSaveable { mutableStateOf("") }
    PageHeader("账户", "离线账户与 Microsoft 在线账户")
    var selectedAccountId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmRemoval by rememberSaveable { mutableStateOf(false) }
    val selected = accounts.firstOrNull { it.id == selectedAccountId }
    androidx.activity.compose.BackHandler(enabled = selected != null) { selectedAccountId = null }
    if (selected != null) {
        OreButton("返回账户列表") { selectedAccountId = null }
        Spacer(Modifier.height(14.dp))
        OreCard {
            OreSectionTitle(selected.name)
            Spacer(Modifier.height(8.dp))
            OreStatRow("账户类型", if (selected.online) "Microsoft 在线账户" else "离线账户")
            OreStatRow("UUID", selected.uuid, mono = true)
            if (selected.online) {
                val expiry = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(selected.expiresAt))
                OreStatRow("访问令牌过期时间", expiry)
            }
            OreStatRow("加密存储", "AES-256-GCM · AndroidKeyStore")
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OreButton(
                    if (selected.id == active?.id) "当前使用的账户" else "切换到此账户",
                    Modifier.fillMaxWidth(), primary = true,
                    enabled = selected.id != active?.id && !running,
                ) { onSelect(selected.id) }
                OreButton("移除账户", Modifier.fillMaxWidth(), enabled = !running) { confirmRemoval = true }
            }
        }
        if (confirmRemoval) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirmRemoval = false },
                title = { Text("移除 ${selected.name}？") },
                confirmButton = { OreButton("确认移除") { onRemove(selected.id); selectedAccountId = null; confirmRemoval = false } },
                dismissButton = { OreButton("取消") { confirmRemoval = false } },
            )
        }
        return
    }
    OreCard(accent = if (active != null) OreColors.Green else null) {
        OreSectionTitle("账户列表")
        if (accounts.isEmpty()) OreLabel("请添加离线账户或登录 Microsoft。")
        accounts.sortedByDescending { it.id == active?.id }.forEach { account ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.TextButton(onClick = { onSelect(account.id) }, modifier = Modifier.weight(1f), enabled = !running) {
                    Text(account.name + if(account.id == active?.id) "  ✓" else "", maxLines = 1)
                }
                OreButton("›", Modifier.width(54.dp)) { selectedAccountId = account.id }
            }
            OreDivider()
        }
        if (status.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(status, color = OreColors.TextMuted, fontSize = 12.sp)
        }
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("添加离线账户")
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = offlineName,
            onValueChange = { offlineName = it },
            label = { Text("用户名（最多 16 字符）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OreButton(
            "添加并使用",
            Modifier.fillMaxWidth(),
            primary = true,
            enabled = offlineName.isNotBlank() && !running,
        ) {
            onAddOffline(offlineName)
            offlineName = ""
        }
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("Microsoft 登录")
        Spacer(Modifier.height(8.dp))
        OreButton(
            if (running) "等待授权…" else "使用 Microsoft 登录",
            Modifier.fillMaxWidth(),
            primary = true,
            enabled = !running,
        ) { onSignIn() }
        if (device != null) {
            Spacer(Modifier.height(14.dp))
            OreLabel("1. 在任意设备上打开 ${device.verificationUri}")
            OreButton("打开 Microsoft 授权页") {
                openFailure = runCatching { uriHandler.openUri(device.verificationUri.toString()) }.isFailure
            }
            if (openFailure) OreLabel("无法打开浏览器，请在其他设备访问上方网址。")
            OreLabel("2. 输入此代码：")
            Spacer(Modifier.height(6.dp))
            Text(
                device.userCode,
                color = OreColors.GreenBright,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 4.sp,
            )
            Spacer(Modifier.height(4.dp))
            OreLabel("该代码约 15 分钟后过期。请保持此页面打开。")
        }
    }
    Spacer(Modifier.height(14.dp))
    OreCard {
        OreSectionTitle("安全")
        Spacer(Modifier.height(8.dp))
        OreLabel(
            "账户列表（含令牌）使用 AndroidKeyStore 中不可导出的 AES-256-GCM 密钥加密；" +
                "SharedPreferences 仅存储 IV 与密文。",
        )
    }
}
