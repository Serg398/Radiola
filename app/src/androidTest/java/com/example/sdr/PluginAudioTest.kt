package com.example.sdr

import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.plugins.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class PluginAudioTest {
    @Test fun shippedPackagesLoadAndWorkersExecute() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val store = PluginStore(instrumentation.targetContext)
        for (name in listOf("gain", "audio-spectrum", "ft8")) {
            val manifest = instrumentation.context.assets.open("$name/$name.radiolaplugin").use(store::readPackage)
            assertEquals(if (name == "gain") PluginPort.PCM else PluginPort.CARD, manifest.output)
            val files = manifest.webFiles + mapOf(
                "index.html" to "<html><script src='/radiola.js'></script><script src='/view.js'></script></html>".toByteArray(),
                "view.js" to "radiola.onData(data => radiola.send('testData', data));".toByteArray())
            lateinit var view: PluginWebView
            val loaded = CountDownLatch(1); val output = CountDownLatch(1)
            val failure = AtomicReference<String>()
            val result = AtomicReference<JSONObject>()
            instrumentation.runOnMainSync {
                view = PluginWebView(instrumentation.targetContext, manifest.copy(webFiles = files))
                view.publish(JSONObject().put("session", 7).put("playing", true).put("gain", 1.5)) { command ->
                    when (command.optString("type")) {
                        "workerReady" -> loaded.countDown()
                        "audio", "testData" -> { result.set(command); output.countDown() }
                        "workerError" -> { failure.set(command.optString("value")); loaded.countDown(); output.countDown() }
                    }
                }
                view.open()
            }
            try {
                assertTrue("$name startup", loaded.await(10, TimeUnit.SECONDS)); assertNull(failure.get())
                if (name != "ft8") {
                    instrumentation.runOnMainSync {
                        val bytes = ByteArray(1024)
                        repeat(512) { i ->
                            val value = (12000 * kotlin.math.sin(2 * Math.PI * i * 16 / 512)).toInt()
                            bytes[i*2] = value.toByte(); bytes[i*2+1] = (value shr 8).toByte()
                        }
                        view.publishPcm(PluginManager.PcmBlock(7, 48000, 0.0, 0, 1, bytes))
                    }
                    assertTrue("$name output", output.await(10, TimeUnit.SECONDS)); assertNull(failure.get())
                    if (name == "gain") assertEquals(512, PluginAudioPacket.parse(result.get()).frames)
                    else {
                        val bins = result.get().getJSONObject("value").getJSONObject("spectrum").getJSONArray("bins")
                        assertEquals(257, bins.length())
                        assertTrue(bins.getDouble(16) > bins.getDouble(40) + 20)
                    }
                }
            } finally { instrumentation.runOnMainSync { view.release() } }
        }
    }
    private fun plugin(script: String) = PluginManifest("test.worker", "Worker", "2", PluginPort.PCM,
        PluginCardSize.COMPACT, mapOf(
            "index.html" to "<html><script src='/radiola.js'></script></html>".toByteArray(),
            "worker.js" to script.toByteArray()))

    @Test fun disabledPluginsCannotSelectOrStart() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val manager = PluginManager(instrumentation.targetContext, enabled = false)
            manager.select(plugin("")); manager.play()
            assertNull(manager.selected); assertFalse(manager.playing); assertFalse(manager.replacesReceiverAudio)
        }
    }

    @Test fun realWebWorkerReturnsPcmThroughTheHostBridge() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val loaded = CountDownLatch(1); val returned = CountDownLatch(1)
        val result = AtomicReference<JSONObject>(); val failure = AtomicReference<String>()
        lateinit var view: PluginWebView
        instrumentation.runOnMainSync {
            view = PluginWebView(instrumentation.targetContext, plugin("""
                radiola.onPcm(block => {
                  const input = new DataView(block.bytes.buffer), output = new Int16Array(input.byteLength / 2);
                  for (let i=0;i<output.length;i++) output[i] = Math.max(-32768, Math.min(32767, input.getInt16(i*2,true)*1.5));
                  radiola.writePcm(output, block.rate, 1);
                });
            """.trimIndent()))
            view.publish(JSONObject().put("session", 42).put("playing", true)) { command ->
                when (command.optString("type")) {
                    "workerReady" -> loaded.countDown()
                    "audio" -> { result.set(command); returned.countDown() }
                    "workerError" -> { failure.set(command.optString("value")); loaded.countDown(); returned.countDown() }
                }
            }
            view.open()
        }
        try {
            assertTrue("Worker did not initialize", loaded.await(10, TimeUnit.SECONDS))
            assertNull(failure.get())
            instrumentation.runOnMainSync {
                val input = shortArrayOf(-24000, -2000, 0, 2000, 24000)
                val bytes = ByteArray(input.size * 2)
                input.forEachIndexed { i, value -> bytes[i*2]=value.toByte(); bytes[i*2+1]=(value.toInt() shr 8).toByte() }
                view.publishPcm(PluginManager.PcmBlock(42, 48000, 0.0, 0, 1, bytes))
            }
            assertTrue("Worker returned no PCM", returned.await(10, TimeUnit.SECONDS))
            assertNull(failure.get())
            val packet = PluginAudioPacket.parse(result.get())
            assertEquals(48000, packet.rate); assertEquals(1, packet.channels)
            assertEquals(42, result.get().getInt("session"))
            assertArrayEquals(shortArrayOf(-32768, -3000, 0, 3000, 32767), packet.samples)
        } finally { instrumentation.runOnMainSync { view.release() } }
    }

    @Test fun analysisDoesNotReplaceAudioAndOldSessionsCannotWriteAudio() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val manager = PluginManager(instrumentation.targetContext, enabled = true)
            manager.select(plugin("").copy(output = PluginPort.CARD)); manager.play()
            assertFalse(manager.replacesReceiverAudio)
            val token = manager.session; manager.stop()
            manager.acceptAudio(JSONObject().put("session", token))
            assertFalse(manager.playing); assertNull(manager.error)
            manager.select(plugin("")); manager.play(); assertTrue(manager.replacesReceiverAudio)
            manager.stop(); assertFalse(manager.replacesReceiverAudio)
        }
    }
}
