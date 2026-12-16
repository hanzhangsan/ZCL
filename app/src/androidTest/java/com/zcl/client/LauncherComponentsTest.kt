package com.zcl.client

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

class LauncherComponentsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun actionRowInvokesCallbackAndUpdatesContent() {
        compose.setContent {
            var selected by remember { mutableStateOf(false) }
            MaterialTheme {
                ActionRow(
                    title = if (selected) "已选择" else "选择实例",
                    subtitle = "测试实例",
                    onClick = { selected = true },
                )
            }
        }
        compose.onNodeWithText("选择实例").assertIsDisplayed().assertHasClickAction().performClick()
        compose.onNodeWithText("已选择").assertIsDisplayed()
        compose.onNodeWithText("测试实例").assertIsDisplayed()
    }

    @Test
    fun headerDisplaysTitleAndSubtitle() {
        compose.setContent {
            MaterialTheme {
                Column { PageHeader("游戏库", "管理游戏实例") }
            }
        }
        compose.onNodeWithText("游戏库").assertIsDisplayed()
        compose.onNodeWithText("管理游戏实例").assertIsDisplayed()
    }

    @Test
    fun actionRowsKeepIndependentCallbacks() {
        compose.setContent {
            var lastAction by remember { mutableStateOf("尚未操作") }
            MaterialTheme {
                ScrollPane {
                    ActionRow("实例 A", onClick = { lastAction = "选择 A" })
                    ActionRow("实例 B", onClick = { lastAction = "选择 B" })
                    Text(lastAction)
                }
            }
        }
        compose.onNodeWithText("实例 B").performClick()
        compose.onNodeWithText("选择 B").assertIsDisplayed()
        compose.onNodeWithText("实例 A").performClick()
        compose.onNodeWithText("选择 A").assertIsDisplayed()
    }

    @Test
    fun networkImportAndExperimentalSelectionAreSeparate() {
        var selected = ""
        compose.setContent {
            MaterialTheme { VersionList("", { selected = it }, { selected = "cloud" }) }
        }
        compose.onNodeWithText("网络导入").performClick()
        compose.runOnIdle { org.junit.Assert.assertEquals("cloud", selected) }
        compose.onNodeWithText("26.2").performScrollTo().performClick()
        compose.runOnIdle { org.junit.Assert.assertEquals("26.2", selected) }
    }

    @Test
    fun legacyVersionsAreExcluded() {
        compose.setContent { MaterialTheme { VersionList("26.1", {}, {}) } }
        compose.onNodeWithText("没有可用版本，最低支持 26.2").assertIsDisplayed()
    }
}
