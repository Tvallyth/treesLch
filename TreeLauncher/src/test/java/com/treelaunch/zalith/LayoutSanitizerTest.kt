package com.treelaunch.zalith

import android.app.Application
import android.content.Context
import android.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.customcontrols.ControlData
import net.kdt.pojavlaunch.customcontrols.ControlDrawerData
import net.kdt.pojavlaunch.customcontrols.ControlJoystickData
import net.kdt.pojavlaunch.customcontrols.CustomControls
import net.kdt.pojavlaunch.customcontrols.LayoutSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A layout file is user-editable JSON: Gson happily produces buttons with null dynamic
 * positions, a null entry inside an array, or an entire array that was never present.
 * `LayoutSanitizer.sanitizeLayout` runs outside of any try/catch in
 * `ControlLayout.loadLayout`, so anything it throws reaches the UI thread as a crash.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class LayoutSanitizerTest {

    private val context: Context by lazy {
        ContextThemeWrapper(
            ApplicationProvider.getApplicationContext<Application>(),
            R.style.AppTheme
        )
    }

    @Before
    fun provideDisplayMetrics() {
        Tools.currentDisplayMetrics = context.resources.displayMetrics
    }

    private fun button(
        name: String,
        dx: String = "\${margin}",
        dy: String = "\${margin}",
        width: Float = 40f,
        height: Float = 40f
    ) = ControlData(name, intArrayOf(1), dx, dy, width, height, false)

    private fun drawer(vararg subButtons: ControlData) = ControlDrawerData(
        ArrayList(subButtons.toList()),
        button("drawer"),
        ControlDrawerData.Orientation.DOWN
    )

    @Test
    fun layoutWithNoArraysAtAllIsRepairedInsteadOfCrashing() {
        val layout = CustomControls()
        layout.mControlDataList = null
        layout.mDrawerDataList = null
        layout.mJoystickDataList = null

        LayoutSanitizer.sanitizeLayout(layout)

        assertNotNull(layout.mControlDataList)
        assertNotNull(layout.mDrawerDataList)
        assertNotNull(layout.mJoystickDataList)
        assertTrue(layout.mControlDataList.isEmpty())
    }

    @Test
    fun nullEntryInControlListIsRemoved() {
        val layout = CustomControls()
        layout.mControlDataList.add(button("ok"))
        layout.mControlDataList.add(null)

        assertTrue(LayoutSanitizer.sanitizeLayout(layout))
        assertEquals(1, layout.mControlDataList.size)
        assertEquals("ok", layout.mControlDataList[0].name)
    }

    @Test
    fun buttonWithNullDynamicPositionGetsAUsableDefault() {
        val layout = CustomControls()
        val broken = button("broken")
        broken.dynamicX = null
        broken.dynamicY = null
        layout.mControlDataList.add(broken)

        LayoutSanitizer.sanitizeLayout(layout)

        assertEquals(1, layout.mControlDataList.size)
        assertNotNull(broken.dynamicX)
        assertNotNull(broken.dynamicY)
        assertFalse(broken.dynamicX.isEmpty())
        assertFalse(broken.dynamicY.isEmpty())
    }

    @Test
    fun buttonWithEmptyDynamicPositionGetsAUsableDefault() {
        val layout = CustomControls()
        val broken = button("broken")
        broken.dynamicX = ""
        broken.dynamicY = ""
        layout.mControlDataList.add(broken)

        LayoutSanitizer.sanitizeLayout(layout)

        assertEquals(1, layout.mControlDataList.size)
        assertFalse(broken.dynamicX.isEmpty())
        assertFalse(broken.dynamicY.isEmpty())
    }

    @Test
    fun buttonWithNullKeycodesIsRepaired() {
        val layout = CustomControls()
        val broken = button("broken")
        broken.keycodes = null
        layout.mControlDataList.add(broken)

        LayoutSanitizer.sanitizeLayout(layout)

        assertEquals(1, layout.mControlDataList.size)
        assertNotNull(broken.keycodes)
        assertEquals(0, broken.keycodes.size)
    }

    @Test
    fun zeroSizedAndInfiniteButtonsAreDropped() {
        val layout = CustomControls()
        layout.mControlDataList.add(button("zero", width = 0f))
        layout.mControlDataList.add(button("infinite").also { it.dynamicX = "1.0 * \${screen_width} * Infinity" })
        layout.mControlDataList.add(button("nan").also { it.dynamicY = "NaN" })
        layout.mControlDataList.add(button("fine"))

        assertTrue(LayoutSanitizer.sanitizeLayout(layout))
        assertEquals(1, layout.mControlDataList.size)
        assertEquals("fine", layout.mControlDataList[0].name)
    }

    @Test
    fun drawerWithBrokenSubButtonIsSanitizedToo() {
        val layout = CustomControls()
        val broken = drawer(button("sub-ok"), button("sub-zero", width = 0f))
        layout.mDrawerDataList.add(broken)

        assertTrue(LayoutSanitizer.sanitizeLayout(layout))
        assertEquals(1, layout.mDrawerDataList.size)
        assertEquals(1, broken.buttonProperties.size)
        assertEquals("sub-ok", broken.buttonProperties[0].name)
    }

    @Test
    fun healthyLayoutIsLeftUntouched() {
        val layout = CustomControls()
        layout.mControlDataList.add(button("a"))
        layout.mControlDataList.add(button("b"))
        layout.mDrawerDataList.add(drawer(button("sub")))

        assertFalse(LayoutSanitizer.sanitizeLayout(layout))
        assertEquals(2, layout.mControlDataList.size)
        assertEquals(1, layout.mDrawerDataList.size)
        assertTrue(layout.mJoystickDataList.isEmpty())
    }
}
