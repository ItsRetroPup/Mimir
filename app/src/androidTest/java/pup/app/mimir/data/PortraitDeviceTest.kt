package pup.app.mimir.data

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PortraitDeviceTest {
    @Test fun portraitFooterKeepsConvertVisible() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(Intent().setClassName(app.packageName, "pup.app.mimir.ui.NarrowLayoutTestActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        fun find(label: String, timeout: Long = 8000): AccessibilityNodeInfo {
            val deadline = System.currentTimeMillis() + timeout
            fun visit(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                if (node == null) return null
                if (node.text?.toString() == label) return node
                for (i in 0 until node.childCount) visit(node.getChild(i))?.let { return it }
                return null
            }
            while (System.currentTimeMillis() < deadline) {
                visit(instrumentation.uiAutomation.rootInActiveWindow)?.let { return it }
                Thread.sleep(100)
            }
            error("Missing visible text: $label")
        }
        val convert = find("Convert 123 games")
        val bounds = Rect().also(convert::getBoundsInScreen)
        instrumentation.waitForIdleSync()
        Thread.sleep(400) // Let the activity transition and first GPU frame complete before capture.
        val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        assertTrue("Convert is outside screen: $bounds", bounds.width() > 0 && bounds.height() > 0 && bounds.left >= 0 && bounds.top >= 0 && bounds.right <= screenshot.width && bounds.bottom <= screenshot.height)
        val phoneWidth = (360 * app.resources.displayMetrics.density).toInt()
        assertTrue("Convert escapes the 360dp phone-width footer: $bounds", bounds.right <= phoneWidth)
        File(app.cacheDir, "ui-portrait.png").outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        screenshot.recycle()
        instrumentation.uiAutomation.executeShellCommand("input tap ${bounds.centerX()} ${bounds.centerY()}").close()
        find("Conversion requested")
        instrumentation.runOnMainSync { activity.finish() }
    }
}
