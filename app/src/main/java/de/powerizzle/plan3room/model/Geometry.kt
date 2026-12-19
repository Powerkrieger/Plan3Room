package de.powerizzle.plan3room.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** A 2D point / vector in plan coordinates. Unit: centimetres, y points "down" (like the screen). */
data class V(val x: Float, val y: Float) {
    operator fun plus(o: V) = V(x + o.x, y + o.y)
    operator fun minus(o: V) = V(x - o.x, y - o.y)
    operator fun times(s: Float) = V(x * s, y * s)
    operator fun unaryMinus() = V(-x, -y)
    infix fun dot(o: V) = x * o.x + y * o.y
    infix fun cross(o: V) = x * o.y - y * o.x
    val length: Float get() = hypot(x, y)
    fun normalized(): V = length.let { if (it == 0f) this else V(x / it, y / it) }
    fun rotated(deg: Float): V {
        val r = Math.toRadians(deg.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        return V(x * c - y * s, x * s + y * c)
    }

    companion object {
        val ZERO = V(0f, 0f)
    }
}

object Geo {
    private val PROBE_DIRS = (0 until 8).map { k -> V(1f, 0f).rotated(k * 45f) * 2f }

    /** Tolerance in cm used to treat "touching" as fine (furniture flush against a wall). */
    const val EPS = 0.5f

    fun signedArea(p: List<V>): Float {
        var a = 0f
        for (i in p.indices) a += p[i] cross p[(i + 1) % p.size]
        return a / 2f
    }

    fun area(p: List<V>): Float = abs(signedArea(p))

    fun centroid(p: List<V>): V {
        val a = signedArea(p)
        if (abs(a) < 1e-3f) return V(p.sumOf { it.x.toDouble() }.toFloat() / p.size, p.sumOf { it.y.toDouble() }.toFloat() / p.size)
        var cx = 0f
        var cy = 0f
        for (i in p.indices) {
            val q = p[i]
            val r = p[(i + 1) % p.size]
            val f = q cross r
            cx += (q.x + r.x) * f
            cy += (q.y + r.y) * f
        }
        return V(cx / (6f * a), cy / (6f * a))
    }

    /** Ray-casting point-in-polygon test (boundary behaviour undefined, combine with [distToBoundary]). */
    fun contains(p: List<V>, q: V): Boolean {
        var inside = false
        var j = p.size - 1
        for (i in p.indices) {
            val a = p[i]
            val b = p[j]
            if ((a.y > q.y) != (b.y > q.y) && q.x < (b.x - a.x) * (q.y - a.y) / (b.y - a.y) + a.x) inside = !inside
            j = i
        }
        return inside
    }

    fun distToSegment(q: V, a: V, b: V): Float {
        val ab = b - a
        val len2 = ab dot ab
        val t = if (len2 == 0f) 0f else (((q - a) dot ab) / len2).coerceIn(0f, 1f)
        return (q - (a + ab * t)).length
    }

    fun distToBoundary(p: List<V>, q: V): Float =
        p.indices.minOf { distToSegment(q, p[it], p[(it + 1) % p.size]) }

    /** Inside or on the boundary (within [EPS]). */
    fun containsOrTouches(p: List<V>, q: V): Boolean = contains(p, q) || distToBoundary(p, q) <= EPS

    /** Strictly inside: inside and further than [EPS] from the boundary. */
    fun strictlyContains(p: List<V>, q: V): Boolean = contains(p, q) && distToBoundary(p, q) > EPS

    /** Separating-axis test for two convex polygons. Shapes that merely touch do not overlap. */
    fun convexOverlap(a: List<V>, b: List<V>): Boolean {
        for (poly in listOf(a, b)) {
            for (i in poly.indices) {
                val e = poly[(i + 1) % poly.size] - poly[i]
                val axis = V(-e.y, e.x).normalized()
                if (axis == V.ZERO) continue
                val (aMin, aMax) = project(a, axis)
                val (bMin, bMax) = project(b, axis)
                if (aMax <= bMin + EPS || bMax <= aMin + EPS) return false
            }
        }
        return true
    }

    private fun project(p: List<V>, axis: V): Pair<Float, Float> {
        var mn = Float.MAX_VALUE
        var mx = -Float.MAX_VALUE
        for (q in p) {
            val d = q dot axis
            if (d < mn) mn = d
            if (d > mx) mx = d
        }
        return mn to mx
    }

    /** Proper crossing of segments a-b and c-d (touching ends or collinear overlap don't count). */
    fun segmentsCross(a: V, b: V, c: V, d: V): Boolean {
        val d1 = (b - a) cross (c - a)
        val d2 = (b - a) cross (d - a)
        val d3 = (d - c) cross (a - c)
        val d4 = (d - c) cross (b - c)
        return d1 * d2 < -1e-3f && d3 * d4 < -1e-3f
    }

    /** True if the two polygons (convex or not) share some area; touching edges don't count. */
    fun polygonsOverlap(a: List<V>, b: List<V>): Boolean {
        if (a.any { strictlyContains(b, it) } || b.any { strictlyContains(a, it) }) return true
        for (i in a.indices) for (j in b.indices) {
            if (segmentsCross(a[i], a[(i + 1) % a.size], b[j], b[(j + 1) % b.size])) return true
        }
        // Edges may only touch or run along each other (aligned rooms): probe just inside each
        // corner and edge middle of one polygon and see if that spot is inside the other.
        fun probes(p: List<V>) = p.indices.flatMap { i -> listOf(p[i], (p[i] + p[(i + 1) % p.size]) * 0.5f) }
            .flatMap { q -> PROBE_DIRS.map { q + it } }
            .filter { strictlyContains(p, it) }
        return probes(a).any { strictlyContains(b, it) } || probes(b).any { strictlyContains(a, it) } ||
            strictlyContains(b, centroid(a)) || strictlyContains(a, centroid(b))
    }

    /** Distance t along unit [dir] from [origin] at which the ray hits segment a-b, or null. */
    fun rayHit(origin: V, dir: V, a: V, b: V): Float? {
        val e = b - a
        val denom = dir cross e
        if (abs(denom) < 1e-6f) return null
        val w = a - origin
        val t = (w cross e) / denom
        val u = (w cross dir) / denom
        return if (t >= -EPS && u in 0f..1f) t else null
    }
}
