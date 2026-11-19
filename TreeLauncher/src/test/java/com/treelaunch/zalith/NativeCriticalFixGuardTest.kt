package com.treelaunch.zalith

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The JNI fixes cannot be exercised by a JVM unit test; they need a real device. This guard at
 * least stops a later edit from silently removing the crash/hang fixes that the scan added.
 */
class NativeCriticalFixGuardTest {
    private fun source(name: String): String {
        val file = File("src/main/jni/$name")
        assertTrue("missing native source: ${file.absolutePath}", file.isFile)
        return file.readText()
    }

    @Test
    fun awtRendererReleasesItsLocalRef() {
        val text = source("awt_bridge.c")
        assertTrue(text.contains("DeleteLocalRef(runtimeJNIEnvPtr_GRAPHICS, jreRgbArray)"))
        assertTrue(text.contains("if (rgbArray == NULL)"))
    }

    @Test
    fun mouseBufferAndEventRingAreBounded() {
        val text = source("input_bridge_v3.c")
        assertTrue(text.contains("mouseDownBufferCapacity"))
        assertTrue(text.contains("if (counter > EVENT_WINDOW_SIZE - 1)"))
        assertTrue(text.contains("% EVENT_WINDOW_SIZE"))
    }

    @Test
    fun logBufferIsTerminatedBeforeStrstr() {
        val text = source("stdio_is.c")
        val terminated = text.indexOf("buf[rsize]=0x00;")
        val recorded = text.indexOf("recordBuffer(buf, rsize)")
        assertTrue("buffer must be terminated before recordBuffer", terminated >= 0 && terminated < recorded)
    }

    @Test
    fun jvmArgumentStringsAreChecked() {
        val text = source("utils.c")
        assertTrue(text.contains("if (row == NULL) goto fail;"))
        assertTrue(text.contains("if (cArray[i] == NULL) goto fail;"))
        assertTrue(text.contains("if (charArray[i] == NULL)"))
    }
}
