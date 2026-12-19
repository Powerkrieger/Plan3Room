package de.powerizzle.plan3room

import de.powerizzle.plan3room.model.Fit
import de.powerizzle.plan3room.model.Geo
import de.powerizzle.plan3room.model.Item
import de.powerizzle.plan3room.model.Plan
import de.powerizzle.plan3room.model.Room
import de.powerizzle.plan3room.model.V
import de.powerizzle.plan3room.model.magnet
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
        val s = Fit.analyze(Plan(listOf(room), listOf(a, b)))
        assertTrue(s.getValue(2).ok)
        assertTrue(s.getValue(3).ok)
    }

    @Test fun overlapAndOutsideDetected() {
        val a = item(2, 100f, 100f)
        val b = item(3, 140f, 110f, rot = 30f)
        val c = item(4, 390f, 100f)
        val s = Fit.analyze(Plan(listOf(room), listOf(a, b, c)))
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
        assertTrue(Fit.analyze(examplePlan()).values.all { it.ok })
    }
}
