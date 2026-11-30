package com.example.sdr

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import com.example.sdr.plugins.PluginCardSize
import com.example.sdr.plugins.PluginManifest
import com.example.sdr.plugins.PluginPort

class PluginAudioTest {
    @Test fun disabledPluginsCannotSelectOrStart() {
        org.junit.Assume.assumeFalse(BuildConfig.PLUGINS_ENABLED)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val application = instrumentation.targetContext.applicationContext as RadiolaApplication
        instrumentation.runOnMainSync {
            val manager = application.plugins
            manager.select(PluginManifest("test.disabled", "Disabled", "1", PluginPort.PCM,
                PluginCardSize.COMPACT, "function processPcm(samples) {}", emptyMap()))
            manager.play()
            org.junit.Assert.assertNull(manager.selected)
            org.junit.Assert.assertFalse(manager.playing)
            org.junit.Assert.assertNull(manager.submit(shortArrayOf(1, 2)))
        }
        val service = instrumentation.targetContext.packageManager.getServiceInfo(
            android.content.ComponentName(instrumentation.targetContext,
                com.example.sdr.plugins.PluginScriptService::class.java),
            android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS)
        org.junit.Assert.assertFalse(service.enabled)
    }

    @Test fun packageScriptProcessesPcmInIsolatedService() {
        org.junit.Assume.assumeTrue("Plugins are disabled in this build", BuildConfig.PLUGINS_ENABLED)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val application = instrumentation.targetContext.applicationContext as RadiolaApplication
        val manager = application.plugins
        instrumentation.runOnMainSync {
            manager.select(PluginManifest(
                "test.gain", "Gain test", "1", PluginPort.PCM, PluginCardSize.COMPACT,
                """
                function processPcm(samples, gain) {
                    for (var i = 0; i < samples.length; i++) {
                        samples[i] = Math.max(-32768, Math.min(32767, samples[i] * gain));
                    }
                }
                """.trimIndent(),
                emptyMap(),
            ))
            manager.updateGain(1.5)
            manager.play()
        }
        try {
            val input = shortArrayOf(-24000, -2000, 0, 2000, 24000)
            val expected = shortArrayOf(-32768, -3000, 0, 3000, 32767)
            var transformed: ShortArray? = null
            val deadline = System.nanoTime() + 3_000_000_000
            while (transformed == null && System.nanoTime() < deadline) {
                val block = manager.submit(input)
                if (block != null) {
                    block.ready.await(1, java.util.concurrent.TimeUnit.SECONDS)
                    transformed = manager.output(block)
                }
                if (transformed == null) Thread.sleep(20)
            }
            assertArrayEquals(expected, transformed)
        } finally {
            instrumentation.runOnMainSync { manager.select(null) }
        }
    }
}
