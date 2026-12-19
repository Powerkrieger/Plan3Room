package de.powerizzle.plan3room.model

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max

/** Where something ended up after snapping, plus the lines to highlight so you can see why. */
data class Snapped<T>(val value: T, val guides: List<Pair<V, V>> = emptyList())

object Snap {
    /**
     * Furniture: turn parallel to a wall it is close to and almost parallel with, then pull it flush
     * against walls and other furniture closer than [threshold] cm.
     */
    fun item(item: Item, plan: Plan, threshold: Float, angleTolerance: Float = 12f): Snapped<Item> {
        var it = item
        // 1. Rotation: nearest wall within reach that is almost parallel to one of the item's sides.
        val walls = plan.rooms.flatMap { r -> r.points.indices.map { r.wallStart(it) to r.wallEnd(it) } }
        val corners = it.corners()
        val near = walls.map { w -> w to corners.minOf { c -> Geo.distToSegment(c, w.first, w.second) } }
            .filter { it.second < threshold }
            .minByOrNull { it.second }?.first
        if (near != null) {
            val d = near.second - near.first
            val wallAngle = Math.toDegrees(atan2(d.y, d.x).toDouble()).toFloat()
            val diff = ((it.rotation - wallAngle) % 90f + 135f) % 90f - 45f // in [-45, 45)
            if (abs(diff) in 0.01f..angleTolerance) it = it.copy(rotation = ((it.rotation - diff) % 360f + 360f) % 360f)
        }
        // 2. Flush against whatever is in front of each side.
        val c = Fit.clearancesBySide(it, Fit.obstacles(plan, item.id), threshold)
        var shift = V.ZERO
        val guides = ArrayList<Pair<V, V>>()
        for (pair in listOf(c[0] to c[1], c[2] to c[3])) {
            val best = listOfNotNull(pair.first, pair.second).minByOrNull { it.distance } ?: continue
            shift += best.to - best.from
            best.segment?.let { guides += it }
        }
        return Snapped(it.copy(center = it.center + shift), guides)
    }

    private fun outward(r: Room, i: Int) = -r.inward(i)

    /**
     * Rooms: find a wall of [moving] that faces a wall of another room and move it so exactly one
     * wall thickness (the thicker of the two) is between them. Then line up a second wall the same way
     * (fitting into a corner between rooms), or else line up the ends of the two facing walls.
     * Returns the shift to add to the room's position.
     */
    fun room(moving: Room, others: List<Room>, threshold: Float): Snapped<V> {
        data class Hit(val i: Int, val other: Room, val j: Int, val corr: Float)

        fun facing(m: Room, exclude: V?): Hit? {
            var best: Hit? = null
            // Rooms dropped onto each other are always pushed apart, however deep the overlap.
            val overlapping = others.filter { Geo.polygonsOverlap(m.points, it.points) }.toSet()
            for (i in m.points.indices) {
                val nm = outward(m, i)
                if (exclude != null && abs(nm dot exclude) > 0.1f) continue
                val a = m.wallStart(i)
                val u = m.wallDir(i)
                val len = m.wallLength(i)
                for (o in others) for (j in o.points.indices) {
                    if ((nm dot outward(o, j)) > -0.996f) continue // not facing each other (±5°)
                    val t1 = (o.wallStart(j) - a) dot u
                    val t2 = (o.wallEnd(j) - a) dot u
                    if (max(t1, t2) <= 1f || minOf(t1, t2) >= len - 1f) continue // must really face each other, not just a corner
                    val gap = max(m.thicknessOf(i), o.thicknessOf(j))
                    val corr = ((o.wallStart(j) - a) dot nm) - gap
                    val inReach = abs(corr) < threshold || (o in overlapping && corr < 0f)
                    if (inReach && (best == null || abs(corr) < abs(best.corr))) best = Hit(i, o, j, corr)
                }
            }
            return best
        }

        val first = facing(moving, null) ?: return Snapped(V.ZERO)
        val n1 = outward(moving, first.i)
        var shift = n1 * first.corr
        val guides = mutableListOf(first.other.wallStart(first.j) to first.other.wallEnd(first.j))
        val shifted = moving.translated(shift)
        val second = facing(shifted, n1)
        if (second != null) {
            shift += outward(shifted, second.i) * second.corr
            guides += second.other.wallStart(second.j) to second.other.wallEnd(second.j)
        } else {
            // Line up the ends of the facing walls (e.g. two rooms flush at the top).
            val u = shifted.wallDir(first.i)
            val mine = listOf(shifted.wallStart(first.i), shifted.wallEnd(first.i))
            val theirs = listOf(first.other.wallStart(first.j), first.other.wallEnd(first.j))
            val along = mine.flatMap { p -> theirs.map { q -> (q - p) dot u } }
                .filter { abs(it) < threshold }.minByOrNull { abs(it) }
            if (along != null) shift += u * along
        }
        return Snapped(shift, guides)
    }

    /**
     * A dragged room corner. Grid first; then, if it is near a wall of another room, it keeps exactly
     * one wall thickness (the thicker of the two walls) away from that wall; finally it lines up with
     * corners of all rooms on the remaining axes, but never so that it ends up inside another room or
     * its walls.
     */
    fun corner(room: Room, index: Int, raw: V, others: List<Room>, grid: Float, threshold: Float): Snapped<V> {
        val n = room.points.size
        val prev = (index - 1 + n) % n
        val own = max(room.thicknessOf(index), room.thicknessOf(prev))
        var p = V(Math.round(raw.x / grid) * grid, Math.round(raw.y / grid) * grid)
        val guides = ArrayList<Pair<V, V>>()

        // 1. Keep the wall gap to the nearest neighbouring wall.
        var wallNormal: V? = null
        var best: Triple<Float, V, Pair<V, V>>? = null // |corr|, shift, wall
        for (o in others) for (j in o.points.indices) {
            val a = o.wallStart(j)
            val u = o.wallDir(j)
            val t = (raw - a) dot u
            if (t < -threshold || t > o.wallLength(j) + threshold) continue
            val out = outward(o, j)
            // Only walls that one of this corner's own walls faces; its thickness sets the gap.
            val mine = listOf(index, prev).firstOrNull { (outward(room, it) dot out) < -0.9f } ?: continue
            val s = (raw - a) dot out // distance outside the other room's inner wall line
            val gap = max(room.thicknessOf(mine), o.thicknessOf(j))
            val corr = gap - s
            val inReach = if (s < gap) s > -threshold else corr > -threshold // inside the wall: always out; beyond it: only nearby
            if (inReach && (best == null || abs(corr) < best.first)) {
                best = Triple(abs(corr), out * corr, a to o.wallEnd(j))
            }
        }
        best?.let { (_, shift, wall) ->
            // Apply only the part along the wall's normal, keep the grid position along the wall.
            val nrm = shift.normalized()
            p += nrm * (((raw + shift) - p) dot nrm)
            wallNormal = nrm
            guides += wall
        }

        fun insideSomething(q: V) = others.any { o ->
            Geo.contains(o.points, q) || o.points.indices.any { j ->
                val a = o.wallStart(j)
                val t = (q - a) dot o.wallDir(j)
                val s = (q - a) dot outward(o, j)
                t > 0.5f && t < o.wallLength(j) - 0.5f && s > -0.5f && s < max(own, o.thicknessOf(j)) - 0.5f
            }
        }

        // 2. Line up with other corners (flush), on axes not fixed by the wall gap.
        val candidates = room.points.filterIndexed { k, _ -> k != index } + others.flatMap { it.points }
        val lockX = wallNormal?.let { abs(it.x) > 0.7f } == true
        val lockY = wallNormal?.let { abs(it.y) > 0.7f } == true
        if (!lockX) candidates.minByOrNull { abs(it.x - raw.x) }?.takeIf { abs(it.x - raw.x) < threshold }?.let { c ->
            val q = V(c.x, p.y)
            if (!insideSomething(q)) { p = q; guides += V(c.x, c.y) to V(c.x, raw.y) }
        }
        if (!lockY) candidates.minByOrNull { abs(it.y - raw.y) }?.takeIf { abs(it.y - raw.y) < threshold }?.let { c ->
            val q = V(p.x, c.y)
            if (!insideSomething(q)) { p = q; guides += V(c.x, c.y) to V(raw.x, c.y) }
        }
        return Snapped(p, guides)
    }

}
