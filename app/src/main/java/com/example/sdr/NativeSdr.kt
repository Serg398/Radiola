package com.example.sdr

object NativeSdr {
    init {
        System.loadLibrary("sdr_native")
    }

    external fun startStream(fd: Int, frequencyHz: Long): Int
    external fun startTcpStream(fd: Int, frequencyHz: Long, tunerType: Int, gainCount: Int): Int
    external fun cancelTcpStream()
    external fun openUsbServer(fd: Int): Int
    external fun beginUsbServer(): Int
    external fun cancelUsbServer()
    external fun endUsbServer()
    external fun closeUsbServer()
    external fun readUsbServer(buffer: java.nio.ByteBuffer): Int
    external fun commandUsbServer(command: Int, value: Long): Int
    /** tuner, gain count, captured bytes, queued blocks, error, sample rate,
     * manual gain (0.1 dB), RF auto, Bias-T, queued IQ bytes, discarded bytes/blocks. */
    external fun usbServerStats(): LongArray
    external fun stopStream()
    external fun streamStats(): LongArray
    external fun channelSignal(): Float
    external fun setSpectrumDcCorrection(enabled: Boolean)
    external fun setMeterOnly(value: Boolean)
    external fun visualStats(): LongArray
    /** bytes, recv calls, blocks, start/last/max-gap ns, gaps >20/>50 ms, max/current socket backlog bytes.
     * Counters are sampled independently; this is diagnostic telemetry, not a transactional snapshot. */
    external fun tcpStats(): LongArray
    external fun selectLora(sf: Int, bandwidth: Int, sync: Int)
    external fun loraPacket(hz: Long, knownCount: Int): ByteArray?
    external fun enableDmr(enabled: Boolean)
    external fun selectDmrSlot(slot: Int)
    external fun clearDmrHistory()
    external fun dmrSnapshot(frequencyHz: Long, knownHistory: Long): LongArray
    external fun rds(): RdsFrame
    external fun receiverRates(): IntArray
    external fun setFrequency(frequencyHz: Long): Int
    external fun setWfmStereo(enabled: Boolean)
    external fun wfmStereoLocked(): Boolean
    external fun setBandwidth(mode: Int, hz: Int)
    external fun setDemodulation(mode: Int): Int
    external fun visibleSpanHz(mode: Int): Int
    external fun setGainControls(rfAgc: Boolean, gainTenthsDb: Int, audioAgc: Boolean, biasT: Boolean): Int
    external fun tunerGains(): IntArray
    external fun spectrum(): SpectrumFrame
    external fun spectrumGeneration(): Long
    /** Returns stereo sample count. Optional decoder output is mono, one sample per frame. */
    external fun readAudio(output: ShortArray, decoder: ShortArray? = null): Int
    external fun enableChannelIq(enabled: Boolean)
    external fun readChannelIq(output: ByteArray, info: LongArray): Boolean
    external fun setSquelch(enabled: Boolean, thresholdDbfs: Float)
    external fun squelchOpen(): Boolean
    external fun discardAudio()
}
