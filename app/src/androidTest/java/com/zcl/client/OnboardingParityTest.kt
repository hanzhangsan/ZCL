package com.zcl.client

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.UUID

/**
 * Runs against a clean isolated parity installation. Creates one real offline
 * account in that installation. Does not clear application data or remove accounts.
 */
class OnboardingParityTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val automation: UiAutomation get() = instrumentation.uiAutomation

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val root = automation.rootInActiveWindow ?: return null
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val node = pending.removeFirst()
            if (node.isVisibleToUser && predicate(node)) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let(pending::addLast)
        }
        return null
    }

    private fun text(label: String) = find {
        fun matches(value: CharSequence?): Boolean {
            val text = value?.toString()?.trim() ?: return false
            return text == label || (text.startsWith(label) &&
                text.length > label.length && text[label.length].isWhitespace())
        }
        matches(it.text) || matches(it.contentDescription)
    }

    private fun waitForNode(
        description: String,
        scroll: Boolean = false,
        lookup: () -> AccessibilityNodeInfo?,
    ): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 30_000
        var nextScroll = SystemClock.uptimeMillis() + 1200
        var forward = true
        while (SystemClock.uptimeMillis() < deadline) {
            lookup()?.let { return it }
            if (scroll && SystemClock.uptimeMillis() >= nextScroll) {
                val container = find { it.isScrollable }
                if (container != null) {
                    val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                        else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    if (!container.performAction(action)) forward = !forward
                }
                nextScroll = SystemClock.uptimeMillis() + 900
            }
            SystemClock.sleep(100)
        }
        throw AssertionError("Timed out waiting for $description")
    }

    private fun expect(label: String) {
        waitForNode(label) { text(label) }
    }

    private fun tap(node: AccessibilityNodeInfo) {
        node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            current = current.parent
        }
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        check(!bounds.isEmpty) { "Element has no screen bounds" }
        val now = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action,
                bounds.exactCenterX(), bounds.exactCenterY(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { check(automation.injectInputEvent(event, true)) }
            finally { event.recycle() }
        }
    }

    private fun click(label: String) {
        tap(waitForNode(label, scroll = true) { text(label) })
    }

    @Test
    fun freshOnboardingThroughRealWebView() {
        val context = instrumentation.targetContext
        assertEquals("com.zcl.client.parity", context.packageName)
        val info = requireNotNull(automation.serviceInfo)
        info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = info
        instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

        expect("欢迎使用 ZCL")
        click("开始使用")
        expect("选择你的外观")
        click("继续")
        expect("添加游戏账户")
        expect("请先添加一个账户以继续")
        assertFalse("Continue must be unavailable without an account", text("继续") != null)
        click("添加离线账户")
        expect("添加离线账户")

        val field = waitForNode("offline player name") {
            find { it.isEditable || it.className?.toString() == "android.widget.EditText" }
        }
        val name = "ZP" + UUID.randomUUID().toString().replace("-", "").take(12)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, name)
        }
        if (!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            tap(field)
            instrumentation.sendStringSync(name)
        }
        click("创建账户")
        expect("创建游戏实例")
        click("暂时跳过")
        expect("一切准备就绪")
        waitForNode("summary account") {
            find { it.text?.toString()?.contains(name) == true || it.contentDescription?.toString()?.contains(name) == true }
        }
    }
}
