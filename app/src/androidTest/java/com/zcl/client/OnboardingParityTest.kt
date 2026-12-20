package com.zcl.client

import android.app.Application
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Run only against the isolated parity application ID with -PzclComposeTests. */
class OnboardingParityTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun offlineAccountSkipInstanceAndRevisitSummary() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.zcl.client.parity", context.packageName)
        lateinit var launcher: LauncherState
        compose.runOnIdle { launcher = LauncherState(context.applicationContext as Application) }
        compose.waitUntil(30_000) { launcher.accountsLoaded }
        val previousAccount = launcher.activeAccount?.id
        val name = "ZP" + UUID.randomUUID().toString().replace("-", "").take(12)
        var appearance: Appearance? = null
        var previousWelcome: String? = null
        try {
            compose.setContent {
                LauncherTheme {
                    val style = LocalAppearance.current
                    SideEffect {
                        appearance = style
                    }
                    Welcome(launcher, false, {}, returning = false)
                }
            }
            fun click(text: String) {
                compose.onNodeWithText(text).performScrollTo().performClick()
            }
            compose.onNodeWithText("欢迎使用 ZCL").assertIsDisplayed()
            click("开始使用")
            compose.onNodeWithText("选择你的外观").assertIsDisplayed()
            click("继续")
            compose.onNodeWithText("添加游戏账户").assertIsDisplayed()
            if (launcher.activeAccount == null) {
                compose.onNodeWithText("请先添加一个账户以继续").assertIsDisplayed()
                compose.onNodeWithText("继续").assertDoesNotExist()
            }
            click("添加离线账户")
            compose.onNodeWithText("用户名（最多 16 字符）").performScrollTo().performTextInput(name)
            compose.onNodeWithText("添加并使用").performScrollTo().performClick()
            compose.waitUntil(30_000) {
                launcher.activeAccount?.name == name && !launcher.authRunning
            }
            compose.onNodeWithText("创建游戏实例").assertIsDisplayed()
            // The button reads "继续" when the device already has an instance.
            val skip = compose.onAllNodesWithText("暂时跳过").fetchSemanticsNodes().isNotEmpty()
            click(if (skip) "暂时跳过" else "继续")
            compose.onNodeWithText("一切准备就绪").assertIsDisplayed()
            click(name)
            compose.onNodeWithText("添加游戏账户").assertIsDisplayed()
            click(name)
            compose.onNodeWithText("创建游戏实例").assertIsDisplayed()
            click(if (skip) "暂时跳过" else "继续")
            click("主题颜色")
            compose.onNodeWithText("选择你的外观").assertIsDisplayed()
            click("继续")
            compose.onNodeWithText("添加游戏账户").assertIsDisplayed()
            click(name)
            click(if (skip) "暂时跳过" else "继续")
            compose.runOnIdle { previousWelcome = appearance?.get("welcome") }
            click("进入启动器")
            compose.waitUntil(30_000) { appearance?.get("welcome") == "yes" }
        } finally {
            compose.runOnIdle {
                previousWelcome?.let { appearance?.update("welcome", it) }
                launcher.accounts.firstOrNull { it.name == name }?.let { launcher.removeAccount(it.id) }
            }
            if (previousWelcome != null) {
                compose.waitUntil(30_000) { appearance?.get("welcome") == previousWelcome }
            }
            compose.waitUntil(30_000) { !launcher.authRunning && launcher.accounts.none { it.name == name } }
            if (previousAccount != null) {
                compose.runOnIdle { launcher.selectAccount(previousAccount) }
                compose.waitUntil(30_000) { launcher.activeAccount?.id == previousAccount }
            }
        }
    }
}
