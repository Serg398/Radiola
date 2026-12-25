package com.example.sdr.receiver

/** Available RF intervals, in ascending order. All endpoints are inclusive. */
internal class FrequencyAxis private constructor(val fullBand: ReceiverBand, val segments: List<LongRange>) {
    val bands = segments.mapIndexed { index, range ->
        val center = (range.first + range.last) / 2
        ReceiverBand(index, "Kiwi SDR", center, (range.last - range.first).toInt(), center, maxLinearHz = 6000)
    }

    fun nearestIndex(hz: Long): Int {
        check(segments.isNotEmpty()) { "Receiver has no usable interval" }
        val index = segments.binarySearch { range ->
            when {
                hz < range.first -> 1
                hz > range.last -> -1
                else -> 0
            }
        }
        if (index >= 0) return index
        val next = -index - 1
        return when {
            next == 0 -> 0
            next == segments.size -> next - 1
            hz - segments[next - 1].last <= segments[next].first - hz -> next - 1
            else -> next
        }
    }

    fun contains(hz: Long) = segments.isNotEmpty() && hz in segments[nearestIndex(hz)]

    companion object {
        /** Null means unrestricted. An empty axis means no usable frequencies. */
        fun create(band: ReceiverBand, masks: List<LongRange>): FrequencyAxis? {
            val result = mutableListOf<LongRange>()
            var first = band.lowHz
            fun append(last: Long) {
                // A usable interval must accommodate the minimum filter and SSB offset.
                if (last - first >= 250) result.add(first..last)
            }
            for (mask in masks.sortedBy { it.first }) {
                if (mask.isEmpty() || mask.last < first || mask.first > band.highHz) continue
                append(mask.first - 1)
                first = minOf(mask.last, band.highHz) + 1
            }
            if (first == band.lowHz) return null
            append(band.highHz)
            return FrequencyAxis(band, result)
        }
    }
}
