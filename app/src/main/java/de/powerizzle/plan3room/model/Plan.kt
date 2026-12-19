package de.powerizzle.plan3room.model

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

/** A room is a closed polygon of its inner wall line (what you measure with a tape), in cm. */
data class Room(val id: Long, val name: String, val points: List<V>) {
    val area: Float get() = Geo.area(points)
    fun wallLength(i: Int): Float = (points[(i + 1) % points.size] - points[i]).length

    /**
     * Sets the length of wall [i] (from corner i to i+1) by pushing the *next* wall in or out,
     * like moving a real wall. Keeps right angles of rectangular / L-shaped rooms intact.
     */
    fun withWallLength(i: Int, length: Float): Room {
        val n = points.size
        val a = points[i]
        val b = points[(i + 1) % n]
        val dir = (b - a).normalized()
        val delta = dir * (length - (b - a).length)
        val moved = setOf((i + 1) % n, (i + 2) % n)
        return copy(points = points.mapIndexed { k, p -> if (k in moved) p + delta else p })
    }

    fun translated(d: V) = copy(points = points.map { it + d })

    companion object {
        fun rectangle(id: Long, name: String, origin: V, width: Float, length: Float) = Room(
            id, name,
            listOf(origin, origin + V(width, 0f), origin + V(width, length), origin + V(0f, length)),
        )
    }
}

/** A piece of furniture: a box of width (x) × depth (y) × height, rotated around its centre. */
data class Item(
    val id: Long,
    val name: String,
    val width: Float,
    val depth: Float,
    val height: Float,
    val center: V,
    val rotation: Float,
    val color: Int,
) {
    fun corners(): List<V> = listOf(
        V(-width / 2, -depth / 2), V(width / 2, -depth / 2), V(width / 2, depth / 2), V(-width / 2, depth / 2),
    ).map { center + it.rotated(rotation) }
}

data class Plan(val rooms: List<Room> = emptyList(), val items: List<Item> = emptyList()) {
    fun nextId(): Long = max(rooms.maxOfOrNull { it.id } ?: 0, items.maxOfOrNull { it.id } ?: 0) + 1
    fun room(id: Long) = rooms.firstOrNull { it.id == id }
    fun item(id: Long) = items.firstOrNull { it.id == id }
    fun updateRoom(id: Long, f: (Room) -> Room) = copy(rooms = rooms.map { if (it.id == id) f(it) else it })
    fun updateItem(id: Long, f: (Item) -> Item) = copy(items = items.map { if (it.id == id) f(it) else it })

    /** Bounding box (minX, minY, maxX, maxY) of everything, or null when empty. */
    fun bounds(): FloatArray? {
        val pts = rooms.flatMap { it.points } + items.flatMap { it.corners() }
        if (pts.isEmpty()) return null
        return floatArrayOf(pts.minOf { it.x }, pts.minOf { it.y }, pts.maxOf { it.x }, pts.maxOf { it.y })
    }

    fun toJson(): String = JSONObject().apply {
        put("version", 1)
        put("rooms", JSONArray().apply {
            rooms.forEach { r ->
                put(JSONObject().apply {
                    put("id", r.id); put("name", r.name)
                    put("points", JSONArray().apply { r.points.forEach { put(it.x.toDouble()); put(it.y.toDouble()) } })
                })
            }
        })
        put("items", JSONArray().apply {
            items.forEach { i ->
                put(JSONObject().apply {
                    put("id", i.id); put("name", i.name)
                    put("w", i.width.toDouble()); put("d", i.depth.toDouble()); put("h", i.height.toDouble())
                    put("x", i.center.x.toDouble()); put("y", i.center.y.toDouble())
                    put("rot", i.rotation.toDouble()); put("color", i.color)
                })
            }
        })
    }.toString()

    companion object {
        fun fromJson(s: String): Plan {
            val o = JSONObject(s)
            val rooms = o.optJSONArray("rooms") ?: JSONArray()
            val items = o.optJSONArray("items") ?: JSONArray()
            return Plan(
                rooms = (0 until rooms.length()).map { k ->
                    val r = rooms.getJSONObject(k)
                    val a = r.getJSONArray("points")
                    Room(r.getLong("id"), r.getString("name"),
                        (0 until a.length() / 2).map { V(a.getDouble(2 * it).toFloat(), a.getDouble(2 * it + 1).toFloat()) })
                },
                items = (0 until items.length()).map { k ->
                    val i = items.getJSONObject(k)
                    Item(
                        i.getLong("id"), i.getString("name"),
                        i.getDouble("w").toFloat(), i.getDouble("d").toFloat(), i.optDouble("h", 0.0).toFloat(),
                        V(i.getDouble("x").toFloat(), i.getDouble("y").toFloat()),
                        i.optDouble("rot", 0.0).toFloat(), i.optInt("color", Presets.colors[0]),
                    )
                },
            )
        }
    }
}

data class ItemStatus(val outside: Boolean, val overlaps: Set<Long>) {
    val ok get() = !outside && overlaps.isEmpty()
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

    fun analyze(plan: Plan): Map<Long, ItemStatus> {
        val corners = plan.items.associate { it.id to it.corners() }
        return plan.items.associate { item ->
            val mine = corners.getValue(item.id)
            val overlaps = plan.items.filter { it.id != item.id && Geo.convexOverlap(mine, corners.getValue(it.id)) }
                .map { it.id }.toSet()
            item.id to ItemStatus(isOutside(item, plan.rooms), overlaps)
        }
    }

    /** All obstacle segments (walls + other items' edges). */
    fun obstacles(plan: Plan, excludeItem: Long): List<Pair<V, V>> {
        val segs = ArrayList<Pair<V, V>>()
        fun addPoly(p: List<V>) = p.indices.forEach { segs += p[it] to p[(it + 1) % p.size] }
        plan.rooms.forEach { addPoly(it.points) }
        plan.items.filter { it.id != excludeItem }.forEach { addPoly(it.corners()) }
        return segs
    }

    /**
     * Free space in front of each of the 4 sides of [item], measured perpendicular to the side
     * from both ends and the middle of the side (the smallest gap wins).
     */
    fun clearances(item: Item, obstacles: List<Pair<V, V>>, max: Float = 2000f): List<Clearance> =
        clearancesBySide(item, obstacles, max).filterNotNull()

    /** Like [clearances] but always 4 entries: local +x, -x, +y, -y side (null = nothing in range). */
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
}

/** Snaps [item] flush against walls / other items that are closer than [threshold] cm. */
fun Fit.magnet(item: Item, obstacles: List<Pair<V, V>>, threshold: Float): Item {
    val c = clearancesBySide(item, obstacles, threshold)
    var shift = V.ZERO
    for (pair in listOf(c[0] to c[1], c[2] to c[3])) {
        val best = listOfNotNull(pair.first, pair.second).minByOrNull { it.distance } ?: continue
        shift += best.to - best.from
    }
    return if (shift == V.ZERO) item else item.copy(center = item.center + shift)
}
