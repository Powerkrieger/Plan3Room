package de.powerizzle.plan3room.model

data class ItemStatus(
    val outside: Boolean,
    val overlaps: Set<Long>,
    /** Stands where a door swings. */
    val blocksDoor: Boolean = false,
    /** Taller than the window sill and right in front of a window (a warning, not an error). */
    val blocksWindow: Boolean = false,
    /** Taller than the ceiling of the room it stands in. */
    val tooTall: Boolean = false,
) {
    val ok get() = !outside && overlaps.isEmpty() && !blocksDoor && !tooTall
}

data class Analysis(val items: Map<Long, ItemStatus>, val blockedOpenings: Set<Long>) {
    companion object {
        val EMPTY = Analysis(emptyMap(), emptySet())
    }
}

/** One measured gap between a side of an item and the nearest wall or other item. */
data class Clearance(val from: V, val to: V, val distance: Float)

object Fit {
    /** An item is "outside" if a corner leaves all rooms or a wall corner pokes into it. */
    fun isOutside(item: Item, rooms: List<Room>): Boolean {
        if (rooms.isEmpty()) return false
        val c = item.corners()
        if (!c.all { q -> rooms.any { Geo.containsOrTouches(it.points, q) } }) return true
        return rooms.any { r -> r.points.any { Geo.strictlyContains(c, it) } }
    }

    fun roomOf(item: Item, rooms: List<Room>): Room? =
        rooms.filter { Geo.contains(it.points, item.center) }.minByOrNull { it.area }

    fun analyze(plan: Plan): Analysis {
        val corners = plan.items.associate { it.id to it.corners() }
        val swings = plan.rooms.flatMap { r -> r.openings.mapNotNull { o -> r.doorSwing(o)?.let { o.id to it } } }
        val windows = plan.rooms.flatMap { r -> r.openings.mapNotNull { o -> r.windowZone(o)?.let { Triple(o.id, o.sill, it) } } }
        val blocked = HashSet<Long>()
        val items = plan.items.associate { item ->
            val mine = corners.getValue(item.id)
            val overlaps = plan.items.filter { it.id != item.id && Geo.convexOverlap(mine, corners.getValue(it.id)) }
                .map { it.id }.toSet()
            val doors = swings.filter { Geo.convexOverlap(mine, it.second) }.map { it.first }
            val wins = windows.filter { item.height > it.second && Geo.convexOverlap(mine, it.third) }.map { it.first }
            blocked += doors
            blocked += wins
            val room = roomOf(item, plan.rooms)
            item.id to ItemStatus(
                outside = isOutside(item, plan.rooms),
                overlaps = overlaps,
                blocksDoor = doors.isNotEmpty(),
                blocksWindow = wins.isNotEmpty(),
                tooTall = room != null && item.height > room.height,
            )
        }
        return Analysis(items, blocked)
    }

    /** All obstacle segments (inner wall lines + other items' edges). */
    fun obstacles(plan: Plan, excludeItem: Long): List<Pair<V, V>> {
        val segs = ArrayList<Pair<V, V>>()
        fun addPoly(p: List<V>) = p.indices.forEach { segs += p[it] to p[(it + 1) % p.size] }
        plan.rooms.forEach { addPoly(it.points) }
        plan.items.filter { it.id != excludeItem }.forEach { addPoly(it.corners()) }
        return segs
    }

    fun clearances(item: Item, obstacles: List<Pair<V, V>>, max: Float = 2000f): List<Clearance> =
        clearancesBySide(item, obstacles, max).filterNotNull()

    /**
     * Free space in front of each of the 4 sides of [item] (local +x, -x, +y, -y), measured
     * perpendicular to the side from both ends and the middle of the side (the smallest gap wins).
     */
    fun clearancesBySide(item: Item, obstacles: List<Pair<V, V>>, max: Float = 2000f): List<Clearance?> {
        val hw = item.width / 2
        val hd = item.depth / 2
        // (outward normal in local coords, half-extent along normal, half-length of side)
        val sides = listOf(
            Triple(V(1f, 0f), hw, hd), Triple(V(-1f, 0f), hw, hd),
            Triple(V(0f, 1f), hd, hw), Triple(V(0f, -1f), hd, hw),
        )
        return sides.map { (n, ext, half) ->
            val dir = n.rotated(item.rotation)
            val tangent = V(-n.y, n.x)
            var best: Clearance? = null
            for (s in floatArrayOf(-0.98f, 0f, 0.98f)) {
                val origin = item.center + (n * ext + tangent * (half * s)).rotated(item.rotation)
                for ((a, b) in obstacles) {
                    val t = Geo.rayHit(origin, dir, a, b) ?: continue
                    if (t > max) continue
                    val d = t.coerceAtLeast(0f)
                    if (best == null || d < best.distance) best = Clearance(origin, origin + dir * d, d)
                }
            }
            best
        }
    }

    /** Snaps [item] flush against walls / other items that are closer than [threshold] cm. */
    fun magnet(item: Item, obstacles: List<Pair<V, V>>, threshold: Float): Item {
        val c = clearancesBySide(item, obstacles, threshold)
        var shift = V.ZERO
        for (pair in listOf(c[0] to c[1], c[2] to c[3])) {
            val best = listOfNotNull(pair.first, pair.second).minByOrNull { it.distance } ?: continue
            shift += best.to - best.from
        }
        return if (shift == V.ZERO) item else item.copy(center = item.center + shift)
    }

    /**
     * Moves a room being dragged so its walls line up with other rooms: side by side with a wall of
     * [gap] cm between them, or edges flush. Works on bounding boxes, which covers the common case.
     */
    fun roomMagnet(moving: List<V>, others: List<Room>, gap: Float, threshold: Float): V {
        fun box(p: List<V>) = floatArrayOf(p.minOf { it.x }, p.minOf { it.y }, p.maxOf { it.x }, p.maxOf { it.y })
        val m = box(moving)
        var bestX: Float? = null
        var bestY: Float? = null
        fun consider(cur: Float?, d: Float) = if (kotlin.math.abs(d) < threshold && (cur == null || kotlin.math.abs(d) < kotlin.math.abs(cur))) d else cur
        for (r in others) {
            val o = box(r.points)
            for (d in floatArrayOf(o[2] + gap - m[0], o[0] - gap - m[2], o[0] - m[0], o[2] - m[2])) bestX = consider(bestX, d)
            for (d in floatArrayOf(o[3] + gap - m[1], o[1] - gap - m[3], o[1] - m[1], o[3] - m[3])) bestY = consider(bestY, d)
        }
        return V(bestX ?: 0f, bestY ?: 0f)
    }
}
