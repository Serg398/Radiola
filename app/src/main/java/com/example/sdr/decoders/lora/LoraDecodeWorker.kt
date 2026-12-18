package com.example.sdr.decoders.lora

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.sdr.NativeSdr
import com.example.sdr.decoders.DecoderSelection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** One reader per tuning. An outgoing job can only update its own detached snapshot. */
internal class LoraDecodeWorker(
    val mode: DecoderSelection,
    val hz: Long,
    read: (Long, Int) -> ByteArray? = { frequency, cursor -> NativeSdr.loraPacket(frequency, cursor) },
) : AutoCloseable {
    var history by mutableStateOf(History())
        private set

    private val job = CoroutineScope(Dispatchers.Default).launch {
        val log = LoraHistory(mode)
        while (isActive) {
            val before = log.count
            var received = 0
            while (received < BATCH_SIZE && isActive) {
                val packet = read(hz, log.cursor) ?: break
                log.accept(LoraPacket(packet))
                received++
            }
            if (before != log.count) history = log.snapshot()
            if (received < BATCH_SIZE) delay(200)
        }
    }

    override fun close() = job.cancel()

    private companion object {
        const val BATCH_SIZE = 64
    }
}
