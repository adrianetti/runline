package com.runline.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.runline.app.ai.AiProviderCatalog
import com.runline.app.ai.AiSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OwnServerSetupAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation

    @Before fun prepare() {
        val service = automation.serviceInfo
        service.flags = service.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = service
        AiSettings.clearKey(context, AiProviderCatalog.OWN_SERVER)
    }

    @After fun forget() = AiSettings.clearKey(context, AiProviderCatalog.OWN_SERVER)

    private fun found(text: String): List<AccessibilityNodeInfo> =
        automation.windows.flatMap { window ->
            window.root?.findAccessibilityNodeInfosByText(text).orEmpty()
        }

    private fun shown(text: String) = found(text).isNotEmpty()

    private fun waitFor(text: String) {
        val deadline = SystemClock.uptimeMillis() + WAIT_MS
        while (!shown(text) && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(POLL_MS)
        assertTrue("Missing: $text", shown(text))
    }

    private fun opened(
        code: String,
        check: (Instrumentation.ActivityMonitor) -> Unit,
    ) {
        val link = Intent(Intent.ACTION_VIEW, code.toUri()).setPackage(context.packageName)
        assertEquals(MainActivity::class.java.name, link.resolveActivity(context.packageManager)?.className)
        val screen = instrumentation.addMonitor(MainActivity::class.java.name, null, false)
        link.setClass(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        try {
            assertEquals(null, instrumentation.startActivitySync(link).intent.data)
            check(screen)
        } finally {
            instrumentation.runOnMainSync { screen.lastActivity?.finish() }
            instrumentation.removeMonitor(screen)
        }
    }

    @Test fun aSetupCodeFillsTheSheetAndSavesNothing() {
        val before = AiSettings.load(context)
        opened("runline://own-server#address=https%3A%2F%2Fserver.example&key=made-up-key") { screen ->
            val question = context.getString(R.string.own_server_offer, "server.example")
            waitFor(question)
            val keyField = found("made-up-key").single()
            assertEquals("•".repeat("made-up-key".length), keyField.text.toString())
            val first = screen.lastActivity
            instrumentation.runOnMainSync { first.recreate() }
            val deadline = SystemClock.uptimeMillis() + WAIT_MS
            while (screen.lastActivity === first && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(POLL_MS)
            assertNotSame(first, screen.lastActivity)
            waitFor(question)
            assertEquals(before, AiSettings.load(context))
            assertFalse(AiSettings.isKeyStored(context, AiProviderCatalog.OWN_SERVER))
        }
    }

    @Test fun aCodePastedIntoTheAddressFillsTheSheet() {
        opened("runline://own-server#address=https%3A%2F%2Fserver.example") {
            waitFor(context.getString(R.string.own_server_offer, "server.example"))
            val pasted = "runline://own-server#address=https%3A%2F%2Fother.example%3A8443"
            val text = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, pasted) }
            val field = found("https://server.example").first { node -> node.isEditable }
            assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, text))
            waitFor(context.getString(R.string.own_server_offer, "other.example:8443"))
        }
    }

    @Test fun anIncompleteCodeSaysSo() {
        opened("runline://own-server#address=http%3A%2F%2Fserver.example") { waitFor(context.getString(R.string.own_server_code_invalid)) }
    }

    @Test fun aServersKeyIsOptionalAndAStoredOneIsKept() {
        assertEquals("", AiSettings.readKey(context, AiProviderCatalog.OWN_SERVER))
        assertTrue(AiSettings.hasKey(context, AiProviderCatalog.OWN_SERVER))
        AiSettings.saveKey(context, AiProviderCatalog.OWN_SERVER, "made-up-key")
        assertEquals("made-up-key", AiSettings.readKey(context, AiProviderCatalog.OWN_SERVER))
    }

    private companion object {
        const val WAIT_MS = 10_000L
        const val POLL_MS = 100L
    }
}
