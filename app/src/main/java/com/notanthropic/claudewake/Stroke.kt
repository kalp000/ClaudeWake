package com.notanthropic.claudewake

import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import java.util.Locale
import kotlin.math.hypot

/**
 * A finger stroke recorded on the real lock screen.
 *
 * Every sample is stored as a fraction of the screen (x / width, y / height) together with the
 * time in milliseconds since the finger went down, so the replay follows the exact path the user
 * took, at the speed they took it, on any resolution.
 *
 * [ref] is the pattern grid (left, top, right, bottom as screen fractions) the phone was showing
 * while the stroke was recorded. It is only known when the lock screen exposes its pattern view;
 * the replay uses it to follow the grid if the phone later lays it out somewhere else.
 */
class Stroke(val xs: FloatArray, val ys: FloatArray, val ts: LongArray, val ref: RectF?) {

    val size get() = xs.size
    val durationMs get() = if (ts.isEmpty()) 0L else ts.last()

    /** Total length of the path, in screen widths (resolution independent). */
    fun lengthInWidths(aspect: Float): Float {
        var len = 0f
        for (i in 1 until size) len += hypot(xs[i] - xs[i - 1], (ys[i] - ys[i - 1]) * aspect)
        return len
    }

    /**
     * Builds the Path to inject, in pixels of a [w] x [h] screen.
     * [remap] maps the recorded grid onto the grid the phone shows now, when the two differ.
     */
    fun toPath(w: Int, h: Int, remap: Remap? = null): Path {
        val p = Path()
        for (i in 0 until size) {
            var x = xs[i] * w
            var y = ys[i] * h
            if (remap != null) { x = remap.x(x); y = remap.y(y) }
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        // A one-point stroke would be dropped by the platform: give it a hair of length.
        if (size == 1) p.lineTo(xs[0] * w + 1f, ys[0] * h + 1f)
        return p
    }

    /** Linear map taking the recorded grid rectangle onto the live one. */
    class Remap(private val sx: Float, private val sy: Float, private val dx: Float, private val dy: Float) {
        fun x(v: Float) = v * sx + dx
        fun y(v: Float) = v * sy + dy
    }

    fun remapTo(live: RectF, w: Int, h: Int): Remap? {
        val r = ref ?: return null
        val rl = r.left * w; val rt = r.top * h
        val rw = r.width() * w; val rh = r.height() * h
        if (rw <= 0f || rh <= 0f || live.width() <= 0f || live.height() <= 0f) return null
        val sx = live.width() / rw
        val sy = live.height() / rh
        // Only correct a real difference: tiny measurement noise must not bend a good recording.
        val moved = hypot(live.left - rl, live.top - rt) > w * 0.015f
        val scaled = kotlin.math.abs(sx - 1f) > 0.015f || kotlin.math.abs(sy - 1f) > 0.015f
        if (!moved && !scaled) return null
        return Remap(sx, sy, live.left - rl * sx, live.top - rt * sy)
    }

    fun serialize(): String {
        val sb = StringBuilder()
        val r = ref
        sb.append(if (r == null) "-" else String.format(Locale.US, "%.5f,%.5f,%.5f,%.5f", r.left, r.top, r.right, r.bottom))
        for (i in 0 until size) {
            sb.append(';').append(String.format(Locale.US, "%.5f,%.5f,%d", xs[i], ys[i], ts[i]))
        }
        return sb.toString()
    }

    companion object {
        fun parse(raw: String?): Stroke? {
            if (raw.isNullOrEmpty()) return null
            val parts = raw.split(";")
            val ref = parts[0].takeIf { it != "-" }?.split(",")?.mapNotNull { it.toFloatOrNull() }
                ?.takeIf { it.size == 4 }?.let { RectF(it[0], it[1], it[2], it[3]) }
            val xs = ArrayList<Float>(); val ys = ArrayList<Float>(); val ts = ArrayList<Long>()
            for (i in 1 until parts.size) {
                val f = parts[i].split(",")
                val x = f.getOrNull(0)?.toFloatOrNull() ?: continue
                val y = f.getOrNull(1)?.toFloatOrNull() ?: continue
                val t = f.getOrNull(2)?.toLongOrNull() ?: continue
                xs.add(x); ys.add(y); ts.add(t)
            }
            if (xs.size < 2) return null
            return Stroke(xs.toFloatArray(), ys.toFloatArray(), ts.toLongArray(), ref)
        }

        /**
         * Thins a raw recording: drops samples that barely moved so the injected path stays small,
         * while keeping every turn. Start and end points are always kept.
         */
        fun fromSamples(px: List<PointF>, times: List<Long>, w: Int, h: Int, ref: RectF?): Stroke {
            val keep = ArrayList<Int>()
            val minStep = 1.5f
            for (i in px.indices) {
                if (i == 0 || i == px.lastIndex) { keep.add(i); continue }
                val prev = px[keep.last()]
                if (hypot(px[i].x - prev.x, px[i].y - prev.y) >= minStep) keep.add(i)
            }
            val t0 = times[0]
            return Stroke(
                FloatArray(keep.size) { (px[keep[it]].x / w).coerceIn(0f, 1f) },
                FloatArray(keep.size) { (px[keep[it]].y / h).coerceIn(0f, 1f) },
                LongArray(keep.size) { times[keep[it]] - t0 },
                ref
            )
        }
    }
}
