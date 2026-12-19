package de.powerizzle.plan3room

import de.powerizzle.plan3room.model.Fit
import de.powerizzle.plan3room.model.Geo
import de.powerizzle.plan3room.model.Item
import de.powerizzle.plan3room.model.Plan
import de.powerizzle.plan3room.model.Room
import de.powerizzle.plan3room.model.Snap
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

    @Test fun oldJsonWithoutWallsStillLoads() {
        val old = """{"version":1,"rooms":[{"id":1,"name":"R","points":[0,0,100,0,100,100,0,100]}],"items":[]}"""
        val r = Plan.fromJson(old).rooms.single()
        assertEquals(List(4) { 12f }, r.thickness)
        assertTrue(r.openings.isEmpty())
    }

    @Test fun itemSnapsFlushToWall() {
        val a = item(2, 58f, 100f) // left side 8 cm from the wall
        val m = Snap.item(a, Plan(listOf(room), listOf(a)), 10f)
        assertEquals(50f, m.value.center.x, 0.01f)
        assertEquals(100f, m.value.center.y, 0.01f)
        assertEquals(1, m.guides.size)
    }

    @Test fun itemTurnsParallelToNearbyWall() {
        val a = item(2, 60f, 150f, rot = 7f) // almost parallel to the left wall
        val m = Snap.item(a, Plan(listOf(room), listOf(a)), 15f).value
        assertEquals(0f, m.rotation, 0.01f)
        assertEquals(50f, m.center.x, 0.01f) // and flush against it
        // Clearly rotated pieces are left alone.
        assertEquals(30f, Snap.item(item(3, 150f, 150f, rot = 30f), Plan(listOf(room)), 15f).value.rotation, 0.01f)
    }

    @Test fun roomSnapsOneWallThicknessApartAndAlignsEnds() {
        val other = Room.rectangle(9, "B", V(500f, 0f), 200f, 200f, wall = 24f)
        // room (400 × 300, 12 cm walls) moved so its right wall is at x 495 and its top at y 3
        val moved = room.translated(V(95f, 3f))
        val s = Snap.room(moved, listOf(other), 40f)
        // thicker wall wins: right wall ends at 500 - 24 = 476, tops line up at y = 0
        assertEquals(-19f, s.value.x, 0.01f)
        assertEquals(-3f, s.value.y, 0.01f)
        assertEquals(1, s.guides.size)
        // Far away: no snap.
        assertEquals(V.ZERO, Snap.room(room.translated(V(-300f, 0f)), listOf(other), 40f).value)
    }

    @Test fun roomSnapsIntoCornerBetweenTwoRooms() {
        val left = Room.rectangle(8, "L", V(0f, 0f), 100f, 400f)
        val top = Room.rectangle(9, "T", V(100f, 0f), 400f, 100f)
        val r = Room.rectangle(1, "R", V(118f, 105f), 200f, 200f) // gaps 18 and 5 instead of 12
        val s = Snap.room(r, listOf(left, top), 30f).value
        assertEquals(V(-6f, 7f), s)
    }

    @Test fun cornerKeepsWallGapToOtherRoom() {
        val other = Room.rectangle(9, "B", V(500f, 0f), 200f, 200f)
        // Dragging the top-right corner (index 1) of room to x 490: snaps to 500 - 12 = 488.
        val c = Snap.corner(room, 1, V(490f, 0f), listOf(other), 5f, 6f)
        assertEquals(488f, c.value.x, 0.01f)
    }

    @Test fun planNameSurvivesJson() {
        val p = examplePlan().copy(name = "Neue Wohnung")
        assertEquals("Neue Wohnung", Plan.fromJson(p.toJson()).name)
    }

    @Test fun lockStateSurvivesJson() {
        val p = examplePlan().let { e ->
            e.copy(rooms = e.rooms.map { it.copy(locked = it.id == 1L) }, items = e.items.map { it.copy(locked = it.id == 5L) })
        }
        val back = Plan.fromJson(p.toJson())
        assertEquals(p, back)
        assertTrue(back.room(1)!!.locked)
        assertFalse(back.room(2)!!.locked)
        assertTrue(back.item(5)!!.locked)
    }

    // Shared wall set to 16 cm on both rooms: everything must keep 16, not the 12 cm default.
    private fun pair16(): Pair<Room, Room> {
        val a = Room.rectangle(1, "A", V(0f, 0f), 400f, 300f).let { it.copy(thickness = it.thickness.toMutableList().also { t -> t[1] = 16f }) }
        val b = Room.rectangle(2, "B", V(412f, 0f), 400f, 300f).let { it.copy(thickness = it.thickness.toMutableList().also { t -> t[3] = 16f }) }
        return a to b
    }

    @Test fun roomSnapUsesSetThicknessOfSharedWall() {
        val (a, b) = pair16()
        for (dx in listOf(-30f, -10f, 0f, 10f, 30f)) {
            val moved = b.translated(V(dx, 0f))
            val s = Snap.room(moved, listOf(a), 40f).value
            assertEquals("dx=$dx", 16f, moved.points[0].x + s.x - 400f, 0.01f)
        }
    }

    @Test fun roomDroppedDeepIntoAnotherIsPushedOut() {
        val (a, b) = pair16()
        val moved = b.translated(V(-150f, 0f)) // far past the snap distance, overlapping A
        val s = Snap.room(moved, listOf(a), 40f).value
        assertEquals(16f, moved.points[0].x + s.x - 400f, 0.01f)
    }

    @Test fun cornerKeepsSetThicknessNotFlush() {
        val (a, b) = pair16()
        // Drag B's top-left corner (index 0) to x 401: must stay 16 away from A's wall, not go flush to A's corner at 400.
        for (x in listOf(395f, 401f, 410f, 420f)) {
            val c = Snap.corner(b, 0, V(x, 3f), listOf(a), 5f, 20f)
            assertEquals("x=$x", 416f, c.value.x, 0.01f)
            assertEquals("x=$x", 0f, c.value.y, 0.01f) // still lines up with the top
        }
        // Pulled clearly away from the wall: no longer held at 16.
        assertEquals(445f, Snap.corner(b, 0, V(445f, 3f), listOf(a), 5f, 20f).value.x, 0.01f)
    }
}
