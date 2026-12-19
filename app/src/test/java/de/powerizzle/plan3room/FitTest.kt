package de.powerizzle.plan3room

import de.powerizzle.plan3room.model.Fit
import de.powerizzle.plan3room.model.Geo
import de.powerizzle.plan3room.model.Item
import de.powerizzle.plan3room.model.Plan
import de.powerizzle.plan3room.model.Room
import de.powerizzle.plan3room.model.V
import de.powerizzle.plan3room.model.Opening
import de.powerizzle.plan3room.ui.examplePlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FitTest {
    private val room = Room.rectangle(1, "R", V(0f, 0f), 400f, 300f)
    private fun item(id: Long, x: Float, y: Float, w: Float = 100f, d: Float = 50f, rot: Float = 0f) =
        Item(id, "I$id", w, d, 50f, V(x, y), rot, 0)

    @Test fun areaAndCentroid() {
        assertEquals(120000f, room.area, 0.01f)
        assertEquals(V(200f, 150f), Geo.centroid(room.points))
    }

    @Test fun flushItemFitsAndTouchingIsNoOverlap() {
        val a = item(2, 50f, 25f) // touches top-left walls
        val b = item(3, 150f, 25f) // touches a on its right side
        val s = Fit.analyze(Plan(listOf(room), listOf(a, b))).items
        assertTrue(s.getValue(2).ok)
        assertTrue(s.getValue(3).ok)
    }

    @Test fun overlapAndOutsideDetected() {
        val a = item(2, 100f, 100f)
        val b = item(3, 140f, 110f, rot = 30f)
        val c = item(4, 390f, 100f)
        val s = Fit.analyze(Plan(listOf(room), listOf(a, b, c))).items
        assertEquals(setOf(3L), s.getValue(2).overlaps)
        assertTrue(s.getValue(4).outside)
        assertFalse(s.getValue(2).outside)
    }

    @Test fun concaveCornerPokingIntoItemIsOutside() {
        val l = Room(1, "L", listOf(V(0f, 0f), V(400f, 0f), V(400f, 400f), V(200f, 400f), V(200f, 200f), V(0f, 200f)))
        // All 4 corners are inside the L, but the item straddles the inner corner (200,200).
        val diag = Item(2, "x", 60f, 60f, 1f, V(200f, 200f), 45f, 0)
        assertTrue(Fit.isOutside(diag, listOf(l)))
        assertFalse(Fit.isOutside(item(3, 300f, 300f), listOf(l)))
    }

    @Test fun clearancesToWalls() {
        val a = item(2, 100f, 100f) // spans x 50..150, y 75..125
        val c = Fit.clearances(a, Fit.obstacles(Plan(listOf(room), listOf(a)), a.id)).map { it.distance }.sorted()
        assertEquals(listOf(50f, 75f, 175f, 250f), c.map { Math.round(it).toFloat() })
    }

    @Test fun magnetSnapsToWall() {
        val a = item(2, 58f, 100f) // left side 8 cm from wall
        val m = Fit.magnet(a, Fit.obstacles(Plan(listOf(room), listOf(a)), a.id), 10f)
        assertEquals(50f, m.center.x, 0.01f)
        assertEquals(100f, m.center.y, 0.01f)
    }

    @Test fun pushingWallKeepsRectangle() {
        val r = room.withWallLength(0, 500f)
        assertEquals(listOf(V(0f, 0f), V(500f, 0f), V(500f, 300f), V(0f, 300f)), r.points)
    }

    @Test fun jsonRoundTrip() {
        val p = examplePlan()
        assertEquals(p, Plan.fromJson(p.toJson()))
    }

    @Test fun examplePlanAllFits() {
        assertTrue(Fit.analyze(examplePlan()).items.values.all { it.ok })
    }

    @Test fun outerPolygonIsOffsetByThickness() {
        val r = Room.rectangle(1, "R", V(0f, 0f), 400f, 300f, wall = 10f)
        assertEquals(listOf(V(-10f, -10f), V(410f, -10f), V(410f, 310f), V(-10f, 310f)), r.outerPolygon())
        // Same result regardless of the corner order.
        val rev = r.copy(points = r.points.reversed())
        assertEquals(setOf(V(-10f, -10f), V(410f, -10f), V(410f, 310f), V(-10f, 310f)), rev.outerPolygon().toSet())
    }

    @Test fun insertAndDeleteCornerKeepOpeningsInPlace() {
        val r = room.copy(openings = listOf(Opening.door(9, 0, 250f, 80f), Opening.window(10, 2, 50f)))
        val split = r.insertCorner(0, V(200f, 0f))
        assertEquals(5, split.points.size)
        assertEquals(5, split.thickness.size)
        val door = split.opening(9)!!
        assertEquals(1, door.wall)
        assertEquals(50f, door.offset, 0.01f)
        assertEquals(3, split.opening(10)!!.wall)
        assertEquals(r.openingGeo(r.opening(9)!!)!!.start, split.openingGeo(door)!!.start)
        val merged = split.deleteCorner(1)
        assertEquals(r.points, merged.points)
        assertEquals(r.openings, merged.openings)
        // Deleting corner 0 (here a corner on a straight wall) merges the last and the first wall.
        val c = Room(5, "C", listOf(V(200f, 0f), V(400f, 0f), V(400f, 300f), V(0f, 300f), V(0f, 0f)),
            openings = listOf(Opening.door(1, 4, 50f), Opening.window(2, 0, 50f)))
        val c0 = c.deleteCorner(0)
        assertEquals(4, c0.points.size)
        for (id in listOf(1L, 2L)) assertEquals(c.openingGeo(c.opening(id)!!)!!.start, c0.openingGeo(c0.opening(id)!!)!!.start)
    }

    @Test fun doorSwingBlocksFurniture() {
        // Door in the top wall at x 100..190 opening into the room (down to y = 90).
        val r = room.copy(openings = listOf(Opening.door(9, 0, 100f)))
        val inSwing = item(2, 150f, 60f, w = 40f, d = 40f)
        val clear = item(3, 150f, 150f, w = 40f, d = 40f)
        val a = Fit.analyze(Plan(listOf(r), listOf(inSwing, clear)))
        assertTrue(a.items.getValue(2).blocksDoor)
        assertFalse(a.items.getValue(3).blocksDoor)
        assertEquals(setOf(9L), a.blockedOpenings)
        // Opening outward moves the swing out of the room.
        val out = r.copy(openings = listOf(Opening.door(9, 0, 100f).copy(swingInside = false)))
        assertFalse(Fit.analyze(Plan(listOf(out), listOf(inSwing))).items.getValue(2).blocksDoor)
    }

    @Test fun tallFurnitureInFrontOfWindowAndCeiling() {
        val r = room.copy(height = 240f, openings = listOf(Opening.window(9, 0, 100f)))
        val low = Item(2, "low", 100f, 40f, 80f, V(160f, 20f), 0f, 0)
        val tall = Item(3, "tall", 100f, 40f, 200f, V(160f, 20f), 0f, 0)
        val huge = Item(4, "huge", 50f, 50f, 260f, V(300f, 200f), 0f, 0)
        val a = Fit.analyze(Plan(listOf(r), listOf(low, tall, huge))).items
        assertFalse(a.getValue(2).blocksWindow)
        assertTrue(a.getValue(3).blocksWindow)
        assertTrue(a.getValue(4).tooTall)
        assertFalse(a.getValue(4).ok)
    }

    @Test fun roomMagnetKeepsWallGap() {
        val other = Room.rectangle(9, "B", V(500f, 0f), 200f, 200f)
        val d = Fit.roomMagnet(room.points.map { it + V(95f, 3f) }, listOf(other), gap = 12f, threshold = 15f)
        // room spans x 95..495 after the move; it should end at 500 - 12 = 488 and align its top at y = 0.
        assertEquals(V(-7f, -3f), d)
    }

    @Test fun oldJsonWithoutWallsStillLoads() {
        val old = """{"version":1,"rooms":[{"id":1,"name":"R","points":[0,0,100,0,100,100,0,100]}],"items":[]}"""
        val r = Plan.fromJson(old).rooms.single()
        assertEquals(List(4) { 12f }, r.thickness)
        assertTrue(r.openings.isEmpty())
    }
}
