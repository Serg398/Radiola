package com.example.sdr.ui.receiver

import com.example.sdr.platform.SignalMeterInertia
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.round

/** Keep physical motion separate from the precision needed by the rendered readout. */
internal class SignalMeterMotion(initial: Float) {
    var position = initial.coerceIn(-90f, 34f); private set
    private var velocity = 0f
    fun advance(target: Float, seconds: Float, inertia: SignalMeterInertia): Boolean {
        val destination = target.coerceIn(-90f, 34f)
        val omega = if (destination > position) inertia.attack else inertia.release
        val dt = seconds.coerceIn(0f, .1f)
        val error = position - destination
        val momentum = velocity + omega * error
        val decay = exp(-omega * dt)
        position = destination + (error + momentum * dt) * decay
        velocity = (velocity - omega * momentum * dt) * decay
        val moving = abs(position - destination) > .02f || abs(velocity) > .05f
        if (!moving) { position = destination; velocity = 0f }
        return moving
    }
    fun readout(analog: Boolean) = if (analog) position else round(position * 2f) / 2f
}
