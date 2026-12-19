package de.powerizzle.plan3room.model

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

const val DEFAULT_WALL = 12f
const val DEFAULT_CEILING = 250f

enum class OpeningType { DOOR, WINDOW }

/**
 * A door or window in wall [wall] of a room. [offset] is the distance along the wall from its start
 * corner to the near edge of the opening, as you would measure it from the corner.
 */
data class Opening(
    val id: Long,
    val type: OpeningType,
    val wall: Int,
    val offset: Float,
    val width: Float,
    val height: Float,
    /** Windows: height of the lower edge above the floor. */
    val sill: Float = 0f,
    /** Doors: hinge at the opening edge nearer to the wall's start corner. */
    val hingeAtStart: Boolean = true,
    /** Doors: opens into this room (true) or away from it (false). */
    val swingInside: Boolean = true,
) {
    companion object {
        fun door(id: Long, wall: Int, offset: Float, width: Float = 90f) =
            Opening(id, OpeningType.DOOR, wall, offset, width, 205f)

        fun window(id: Long, wall: Int, offset: Float, width: Float = 120f) =
            Opening(id, OpeningType.WINDOW, wall, offset, width, 130f, sill = 90f)
    }
}

/** Where an opening actually is: inner wall line from [start] to [end], [inward] points into the room. */
data class OpeningGeo(val start: V, val end: V, val dir: V, val inward: V, val thickness: Float) {
    val width get() = (end - start).length
    val outward get() = -inward
}

/**
 * A room is a closed polygon of its inner wall line (what you measure with a tape), in cm.
 * Walls are drawn outward from that line with their own [thickness] (one value per wall i, which runs
 * from corner i to corner i+1), so room sizes never change when walls get thicker.
 */
data class Room(
    val id: Long,
    val name: String,
    val points: List<V>,
    val thickness: List<Float> = List(points.size) { DEFAULT_WALL },
    val height: Float = DEFAULT_CEILING,
    val openings: List<Opening> = emptyList(),
    /** Locked rooms (walls, corners, doors and windows) can't be moved or edited until unlocked. */
    val locked: Boolean = false,
) {
    val area: Float get() = Geo.area(points)
    private val n get() = points.size
    fun wallStart(i: Int) = points[i]
    fun wallEnd(i: Int) = points[(i + 1) % n]
    fun wallLength(i: Int): Float = (wallEnd(i) - wallStart(i)).length
    fun wallDir(i: Int): V = (wallEnd(i) - wallStart(i)).normalized()
    fun thicknessOf(i: Int) = thickness.getOrElse(i) { DEFAULT_WALL }

    /** Unit normal of wall [i] pointing into the room. */
    fun inward(i: Int): V {
        val u = wallDir(i)
        return if (Geo.signedArea(points) > 0) V(-u.y, u.x) else V(u.y, -u.x)
    }

    fun opening(id: Long) = openings.firstOrNull { it.id == id }

    /** Geometry of [o], clamped so it always lies within its wall. */
    fun openingGeo(o: Opening): OpeningGeo? {
        if (o.wall !in points.indices) return null
        val len = wallLength(o.wall)
        val w = min(o.width, len)
        val off = o.offset.coerceIn(0f, len - w)
        val u = wallDir(o.wall)
        val s = wallStart(o.wall) + u * off
        return OpeningGeo(s, s + u * w, u, inward(o.wall), thicknessOf(o.wall))
    }

    /** Area swept by a door leaf (a quarter circle), as a convex polygon. Null for windows. */
    fun doorSwing(o: Opening): List<V>? {
        if (o.type != OpeningType.DOOR) return null
        val g = openingGeo(o) ?: return null
        val w = g.width
        val n = if (o.swingInside) g.inward else g.outward
        // Outward doors hang on the outer face of the wall.
        val face = if (o.swingInside) V.ZERO else g.outward * g.thickness
        val hinge = (if (o.hingeAtStart) g.start else g.end) + face
        val along = if (o.hingeAtStart) g.dir else -g.dir
        return listOf(hinge) + (0..9).map { k ->
            val a = Math.toRadians(k * 10.0)
            hinge + (along * cos(a).toFloat() + n * sin(a).toFloat()) * w
        }
    }

    /** Strip in front of a window (inside the room) that tall furniture should keep free. */
    fun windowZone(o: Opening, depth: Float = 15f): List<V>? {
        if (o.type != OpeningType.WINDOW) return null
        val g = openingGeo(o) ?: return null
        return listOf(g.start, g.end, g.end + g.inward * depth, g.start + g.inward * depth)
    }

    /** Outer outline of the walls: every wall line shifted outward by its thickness, mitred at corners. */
    fun outerPolygon(): List<V> = points.indices.map { i ->
        val prev = (i - 1 + n) % n
        val tPrev = thicknessOf(prev)
        val tCur = thicknessOf(i)
        val p1 = points[i] - inward(prev) * tPrev
        val p2 = points[i] - inward(i) * tCur
        val d1 = wallDir(prev)
        val d2 = wallDir(i)
        val denom = d1 cross d2
        if (abs(denom) < 1e-4f) return@map p2
        val q = p1 + d1 * (((p2 - p1) cross d2) / denom)
        if ((q - points[i]).length > 4 * max(tPrev, tCur)) p2 else q
    }

    /** Split wall [edge] by inserting a corner at [p]; walls and openings keep their places. */
    fun insertCorner(edge: Int, p: V): Room {
        val split = (p - wallStart(edge)).length
        return copy(
            points = points.toMutableList().apply { add(edge + 1, p) },
            thickness = points.indices.map { thicknessOf(it) }.toMutableList().apply { add(edge + 1, thicknessOf(edge)) },
            openings = openings.map { o ->
                when {
                    o.wall == edge && o.offset >= split -> o.copy(wall = edge + 1, offset = o.offset - split)
                    o.wall > edge -> o.copy(wall = o.wall + 1)
                    else -> o
                }
            },
        )
    }

    /** Remove corner [k], merging the two walls next to it (the merged wall keeps the first wall's thickness). */
    fun deleteCorner(k: Int): Room {
        if (n <= 3) return this
        val prev = (k - 1 + n) % n
        fun newIndex(j: Int) = if (j < k) j else j - 1
        val prevLen = wallLength(prev)
        return copy(
            points = points.filterIndexed { j, _ -> j != k },
            thickness = points.indices.map { thicknessOf(it) }.filterIndexed { j, _ -> j != k },
            openings = openings.map { o ->
                if (o.wall == k) o.copy(wall = newIndex(prev), offset = o.offset + prevLen)
                else o.copy(wall = newIndex(o.wall))
            },
        )
    }

    /**
     * Sets the length of wall [i] (from corner i to i+1) by pushing the *next* wall in or out,
     * like moving a real wall. Keeps right angles of rectangular / L-shaped rooms intact.
     */
    fun withWallLength(i: Int, length: Float): Room {
        val delta = wallDir(i) * (length - wallLength(i))
        val moved = setOf((i + 1) % n, (i + 2) % n)
        return copy(points = points.mapIndexed { k, p -> if (k in moved) p + delta else p })
    }

    fun translated(d: V) = copy(points = points.map { it + d })

    companion object {
        fun rectangle(
            id: Long, name: String, origin: V, width: Float, length: Float,
            wall: Float = DEFAULT_WALL, height: Float = DEFAULT_CEILING,
        ) = Room(
            id, name,
            listOf(origin, origin + V(width, 0f), origin + V(width, length), origin + V(0f, length)),
            List(4) { wall }, height,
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
    /** Locked furniture stays where it is. */
    val locked: Boolean = false,
) {
    fun corners(): List<V> = listOf(
        V(-width / 2, -depth / 2), V(width / 2, -depth / 2), V(width / 2, depth / 2), V(-width / 2, depth / 2),
    ).map { center + it.rotated(rotation) }
}

data class Plan(
    val rooms: List<Room> = emptyList(),
    val items: List<Item> = emptyList(),
    val name: String = "My apartment",
) {
    fun nextId(): Long = maxOf(
        rooms.maxOfOrNull { it.id } ?: 0,
        items.maxOfOrNull { it.id } ?: 0,
        rooms.flatMap { it.openings }.maxOfOrNull { it.id } ?: 0,
    ) + 1

    fun room(id: Long) = rooms.firstOrNull { it.id == id }
    fun item(id: Long) = items.firstOrNull { it.id == id }
    fun updateRoom(id: Long, f: (Room) -> Room) = copy(rooms = rooms.map { if (it.id == id) f(it) else it })
    fun updateItem(id: Long, f: (Item) -> Item) = copy(items = items.map { if (it.id == id) f(it) else it })
    fun updateOpening(roomId: Long, id: Long, f: (Opening) -> Opening) =
        updateRoom(roomId) { r -> r.copy(openings = r.openings.map { if (it.id == id) f(it) else it }) }

    /** Bounding box (minX, minY, maxX, maxY) of everything including walls, or null when empty. */
    fun bounds(): FloatArray? {
        val pts = rooms.flatMap { it.outerPolygon() } + items.flatMap { it.corners() }
        if (pts.isEmpty()) return null
        return floatArrayOf(pts.minOf { it.x }, pts.minOf { it.y }, pts.maxOf { it.x }, pts.maxOf { it.y })
    }

    fun toJson(): String = JSONObject().apply {
        put("version", 2)
        put("app", "plan3room")
        put("name", name)
        put("rooms", JSONArray().apply {
            rooms.forEach { r ->
                put(JSONObject().apply {
                    put("id", r.id); put("name", r.name)
                    put("points", JSONArray().apply { r.points.forEach { put(it.x.toDouble()); put(it.y.toDouble()) } })
                    put("thickness", JSONArray().apply { r.points.indices.forEach { put(r.thicknessOf(it).toDouble()) } })
                    put("height", r.height.toDouble())
                    put("locked", r.locked)
                    put("openings", JSONArray().apply {
                        r.openings.forEach { o ->
                            put(JSONObject().apply {
                                put("id", o.id); put("type", o.type.name); put("wall", o.wall)
                                put("offset", o.offset.toDouble()); put("w", o.width.toDouble()); put("h", o.height.toDouble())
                                put("sill", o.sill.toDouble()); put("hingeAtStart", o.hingeAtStart); put("swingInside", o.swingInside)
                            })
                        }
                    })
                })
            }
        })
        put("items", JSONArray().apply {
            items.forEach { i ->
                put(JSONObject().apply {
                    put("id", i.id); put("name", i.name)
                    put("w", i.width.toDouble()); put("d", i.depth.toDouble()); put("h", i.height.toDouble())
                    put("x", i.center.x.toDouble()); put("y", i.center.y.toDouble())
                    put("rot", i.rotation.toDouble()); put("color", i.color); put("locked", i.locked)
                })
            }
        })
    }.toString()

    companion object {
        private fun JSONObject.f(key: String, default: Float) = optDouble(key, default.toDouble()).toFloat()

        fun fromJson(s: String): Plan {
            val o = JSONObject(s)
            val rooms = o.optJSONArray("rooms") ?: JSONArray()
            val items = o.optJSONArray("items") ?: JSONArray()
            return Plan(
                name = o.optString("name", "My apartment").ifBlank { "My apartment" },
                rooms = (0 until rooms.length()).map { k ->
                    val r = rooms.getJSONObject(k)
                    val a = r.getJSONArray("points")
                    val points = (0 until a.length() / 2).map { V(a.getDouble(2 * it).toFloat(), a.getDouble(2 * it + 1).toFloat()) }
                    val t = r.optJSONArray("thickness")
                    val ops = r.optJSONArray("openings") ?: JSONArray()
                    Room(
                        r.getLong("id"), r.getString("name"), points,
                        points.indices.map { t?.optDouble(it, DEFAULT_WALL.toDouble())?.toFloat() ?: DEFAULT_WALL },
                        r.f("height", DEFAULT_CEILING),
                        (0 until ops.length()).map { j ->
                            val p = ops.getJSONObject(j)
                            Opening(
                                p.getLong("id"), OpeningType.valueOf(p.getString("type")), p.getInt("wall"),
                                p.f("offset", 0f), p.f("w", 90f), p.f("h", 200f), p.f("sill", 0f),
                                p.optBoolean("hingeAtStart", true), p.optBoolean("swingInside", true),
                            )
                        },
                        r.optBoolean("locked", false),
                    )
                },
                items = (0 until items.length()).map { k ->
                    val i = items.getJSONObject(k)
                    Item(
                        i.getLong("id"), i.getString("name"),
                        i.f("w", 50f), i.f("d", 50f), i.f("h", 0f),
                        V(i.f("x", 0f), i.f("y", 0f)),
                        i.f("rot", 0f), i.optInt("color", Presets.colors[0]),
                        i.optBoolean("locked", false),
                    )
                },
            )
        }
    }
}
