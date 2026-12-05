package com.example.sdr

object NativeSdr {
    init {
        System.loadLibrary("sdr_native")
    }

    external fun startStream(fd: Int, frequencyHz: Long): Int
    external fun startTcpStream(fd: Int, frequencyHz: Long, tunerType: Int, gainCount: Int): Int
    external fun cancelTcpStream()
    external fun stopStream()
    external fun streamStats(): LongArray
    external fun visualStats(): LongArray
    /** bytes, recv calls, blocks, start/last/max-gap ns, gaps >20/>50 ms, max/current socket backlog bytes.
     * Counters are sampled independently; this is diagnostic telemetry, not a transactional snapshot. */
    external fun tcpStats(): LongArray
    external fun rds(): RdsFrame
    external fun receiverRates(): IntArray
    external fun setFrequency(frequencyHz: Long): Int
    external fun setWfmStereo(enabled: Boolean)
    external fun wfmStereoLocked(): Boolean
    external fun setBandwidth(mode: Int, hz: Int)
    external fun setDemodulation(mode: Int)
    external fun setGainControls(rfAgc: Boolean, gainTenthsDb: Int, audioAgc: Boolean, biasT: Boolean): Int
    external fun tunerGains(): IntArray
    external fun spectrum(): SpectrumFrame
    external fun spectrumGeneration(): Long
    external fun readAudio(output: ShortArray): Int
    external fun enableChannelIq(enabled: Boolean)
    external fun readChannelIq(output: ByteArray, info: LongArray): Boolean
    external fun setSquelch(enabled: Boolean, thresholdDbfs: Float)
    external fun squelchOpen(): Boolean
    external fun discardAudio()
}
