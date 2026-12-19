package de.powerizzle.plan3room.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import de.powerizzle.plan3room.model.Analysis
import de.powerizzle.plan3room.model.Fit
import de.powerizzle.plan3room.model.Geo
import de.powerizzle.plan3room.model.Item
import de.powerizzle.plan3room.model.Opening
import de.powerizzle.plan3room.model.OpeningType
import de.powerizzle.plan3room.model.Plan
import de.powerizzle.plan3room.model.Room
import de.powerizzle.plan3room.model.Snap
import de.powerizzle.plan3room.model.V
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

sealed interface Selection {
    data object None : Selection
    data class RoomSel(val id: Long, val vertex: Int? = null) : Selection
    data class ItemSel(val id: Long) : Selection
    data class OpeningSel(val roomId: Long, val id: Long) : Selection
}

private sealed interface Drag {
    data object Pan : Drag
    data class MoveItem(val id: Long, val start: V) : Drag
    data class MoveRoom(val id: Long, val start: List<V>, val items: Map<Long, V>) : Drag
    data class MoveVertex(val roomId: Long, val index: Int, val start: V) : Drag
    data class InsertVertex(val roomId: Long, val edge: Int, val start: V) : Drag
    /** [grab] = distance along the wall from the opening's near edge to where the finger went down. */
    data class MoveOpening(val roomId: Long, val id: Long, val grab: Float) : Drag
}

const val GRID_SNAP = 5f

fun snap(v: Float, step: Float) = (v / step).roundToInt() * step

fun fmtCm(cm: Float): String {
    val r = (cm * 10).roundToInt() / 10f
    return if (abs(r - r.roundToInt()) < 0.05f) r.roundToInt().toString() else r.toString()
}

private fun edgeMid(room: Room, i: Int): V = (room.wallStart(i) + room.wallEnd(i)) * 0.5f

/** Distance of [p] along wall [wall] from its start corner. */
private fun along(room: Room, wall: Int, p: V): Float = (p - room.wallStart(wall)) dot room.wallDir(wall)

@Composable
fun PlanCanvas(
    store: PlanStore,
    camera: Camera,
    selection: Selection,
    snapOn: Boolean,
    analysis: Analysis,
    placing: OpeningType?,
    onPlace: (roomId: Long, wall: Int, at: Float) -> Unit,
    onSelect: (Selection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val touch = with(LocalDensity.current) { 24.dp.toPx() }
    val currentSelection by rememberUpdatedState(selection)
    val currentSnap by rememberUpdatedState(snapOn)
    val currentPlacing by rememberUpdatedState(placing)
    val currentOnPlace by rememberUpdatedState(onPlace)
    val textMeasurer = rememberTextMeasurer()
    // Lines that explain the current snap while dragging; cleared when the finger lifts.
    var guides by remember { mutableStateOf<List<Pair<V, V>>>(emptyList()) }
    val colors = MaterialTheme.colorScheme
    val palette = remember(colors) {
        CanvasColors(
            background = colors.surface,
            gridMinor = colors.onSurface.copy(alpha = 0.05f),
            gridMajor = colors.onSurface.copy(alpha = 0.12f),
            floor = colors.primaryContainer.copy(alpha = 0.35f).compositeOver(colors.surface),
            wall = colors.onSurface.copy(alpha = 0.8f).compositeOver(colors.surface),
            glass = Color(0xFF81D4FA),
            accent = colors.primary,
            label = colors.onSurface,
            labelBg = colors.surface.copy(alpha = 0.85f),
            error = colors.error,
            warning = Color(0xFFF9A825),
            measure = colors.tertiary,
            snap = Color(0xFF00BFA5),
        )
    }

    fun hitVertex(plan: Plan, sel: Selection, pos: Offset): Pair<Room, Int>? {
        val rs = sel as? Selection.RoomSel ?: return null
        val room = plan.room(rs.id)?.takeIf { !it.locked } ?: return null
        val i = room.points.indices.minByOrNull { (camera.toScreen(room.points[it]) - pos).getDistance() } ?: return null
        return if ((camera.toScreen(room.points[i]) - pos).getDistance() < touch) room to i else null
    }

    fun hitEdgeMid(plan: Plan, sel: Selection, pos: Offset): Pair<Room, Int>? {
        val rs = sel as? Selection.RoomSel ?: return null
        val room = plan.room(rs.id)?.takeIf { !it.locked } ?: return null
        val i = room.points.indices.minByOrNull { (camera.toScreen(edgeMid(room, it)) - pos).getDistance() } ?: return null
        // Smaller than the corner handles so dragging a room near a wall doesn't grab them by accident.
        return if ((camera.toScreen(edgeMid(room, i)) - pos).getDistance() < touch * 0.6f) room to i else null
    }

    fun hitOpening(plan: Plan, pos: Offset): Pair<Room, Opening>? {
        val w = camera.toWorld(pos)
        var best: Pair<Room, Opening>? = null
        var bestD = Float.MAX_VALUE
        for (r in plan.rooms) for (o in r.openings) {
            val g = r.openingGeo(o) ?: continue
            val mid = g.outward * (g.thickness / 2)
            val d = Geo.distToSegment(w, g.start + mid, g.end + mid) * camera.scale
            if (d < bestD) { bestD = d; best = r to o }
        }
        return if (bestD < touch * 0.75f) best else null
    }

    /** Nearest wall (inner line or anywhere in the wall's thickness) to [pos]. */
    fun hitWall(plan: Plan, pos: Offset): Triple<Room, Int, Float>? {
        val w = camera.toWorld(pos)
        var best: Triple<Room, Int, Float>? = null
        var bestD = Float.MAX_VALUE
        for (r in plan.rooms) for (i in r.points.indices) {
            val mid = -r.inward(i) * (r.thicknessOf(i) / 2)
            val d = (Geo.distToSegment(w, r.wallStart(i) + mid, r.wallEnd(i) + mid) - r.thicknessOf(i) / 2).coerceAtLeast(0f)
            if (d < bestD) { bestD = d; best = Triple(r, i, along(r, i, w)) }
        }
        return if (bestD * camera.scale < touch) best else null
    }

    fun hitItem(plan: Plan, pos: Offset): Item? {
        val w = camera.toWorld(pos)
        return plan.items.lastOrNull { Geo.contains(it.corners(), w) }
            ?: plan.items.lastOrNull { Geo.distToBoundary(it.corners(), w) * camera.scale < touch / 2 }
    }

    fun hitRoom(plan: Plan, pos: Offset): Room? {
        val w = camera.toWorld(pos)
        return plan.rooms.filter { Geo.contains(it.points, w) }.minByOrNull { it.area }
    }

    fun insertVertex(roomId: Long, edge: Int, at: V) {
        store.update { p -> p.updateRoom(roomId) { r -> r.insertCorner(edge, at) } }
    }

    fun onTap(pos: Offset) {
        val plan = store.plan
        val sel = currentSelection
        if (currentPlacing != null) {
            hitWall(plan, pos)?.let { (room, wall, at) -> currentOnPlace(room.id, wall, at) }
            return
        }
        hitVertex(plan, sel, pos)?.let { (room, i) -> onSelect(Selection.RoomSel(room.id, i)); return }
        hitEdgeMid(plan, sel, pos)?.let { (room, i) ->
            insertVertex(room.id, i, edgeMid(room, i))
            onSelect(Selection.RoomSel(room.id, i + 1)); return
        }
        hitOpening(plan, pos)?.let { (r, o) -> onSelect(Selection.OpeningSel(r.id, o.id)); return }
        hitItem(plan, pos)?.let { onSelect(Selection.ItemSel(it.id)); return }
        hitRoom(plan, pos)?.let { onSelect(Selection.RoomSel(it.id)); return }
        onSelect(Selection.None)
    }

    fun dragTarget(pos: Offset): Drag {
        val plan = store.plan
        val sel = currentSelection
        if (currentPlacing != null) return Drag.Pan
        hitVertex(plan, sel, pos)?.let { (room, i) -> return Drag.MoveVertex(room.id, i, room.points[i]) }
        hitEdgeMid(plan, sel, pos)?.let { (room, i) -> return Drag.InsertVertex(room.id, i, edgeMid(room, i)) }
        hitOpening(plan, pos)?.let { (r, o) ->
            if (r.locked) return Drag.Pan
            val g = r.openingGeo(o)!!
            return Drag.MoveOpening(r.id, o.id, along(r, o.wall, camera.toWorld(pos)) - along(r, o.wall, g.start))
        }
        hitItem(plan, pos)?.let { return if (it.locked) Drag.Pan else Drag.MoveItem(it.id, it.center) }
        if (sel is Selection.RoomSel) {
            val room = plan.room(sel.id)
            if (room != null && !room.locked && Geo.contains(room.points, camera.toWorld(pos))) {
                // Furniture inside moves along, except pieces that are locked in place.
                val inside = plan.items.filter { !it.locked && Geo.contains(room.points, it.center) }.associate { it.id to it.center }
                return Drag.MoveRoom(room.id, room.points, inside)
            }
        }
        return Drag.Pan
    }

    fun applyDrag(drag: Drag, startWorld: V, pos: Offset, prev: Offset) {
        val world = camera.toWorld(pos)
        val d = world - startWorld
        // Snap distances: a fixed size on screen, so zooming in allows finer placement.
        val threshold = (touch * 0.8f / camera.scale).coerceIn(2f, 30f)
        val roomThreshold = (touch * 1.25f / camera.scale).coerceIn(5f, 80f)
        when (drag) {
            Drag.Pan -> camera.offset += pos - prev
            is Drag.MoveItem -> store.update(record = false) { p ->
                p.updateItem(drag.id) { item ->
                    val raw = item.copy(center = drag.start + d)
                    if (!currentSnap) return@updateItem raw.also { guides = emptyList() }
                    val snapped = Snap.item(raw.copy(center = V(snap(raw.center.x, 1f), snap(raw.center.y, 1f))), p, threshold)
                    guides = snapped.guides
                    snapped.value
                }
            }
            is Drag.MoveRoom -> {
                var delta = d
                guides = emptyList()
                if (currentSnap) {
                    delta = V(snap(d.x, GRID_SNAP), snap(d.y, GRID_SNAP))
                    val room = store.plan.room(drag.id)
                    if (room != null) {
                        val moved = room.copy(points = drag.start.map { it + delta })
                        val snapped = Snap.room(moved, store.plan.rooms.filter { it.id != drag.id }, roomThreshold)
                        delta += snapped.value
                        guides = snapped.guides
                    }
                }
                store.update(record = false) { p ->
                    p.updateRoom(drag.id) { it.copy(points = drag.start.map { q -> q + delta }) }
                        .copy(items = p.items.map { i -> drag.items[i.id]?.let { c -> i.copy(center = c + delta) } ?: i })
                }
            }
            is Drag.MoveVertex -> {
                val raw = drag.start + d
                val room = store.plan.room(drag.roomId)
                val v = if (currentSnap && room != null) {
                    Snap.corner(room, drag.index, raw, store.plan.rooms.filter { it.id != drag.roomId }, GRID_SNAP, threshold)
                        .also { guides = it.guides }.value
                } else raw.also { guides = emptyList() }
                store.update(record = false) { p ->
                    p.updateRoom(drag.roomId) { r -> r.copy(points = r.points.mapIndexed { k, q -> if (k == drag.index) v else q }) }
                }
            }
            is Drag.MoveOpening -> store.update(record = false) { p ->
                val room = p.room(drag.roomId) ?: return@update p
                p.updateOpening(drag.roomId, drag.id) { o ->
                    val len = room.wallLength(o.wall)
                    val raw = along(room, o.wall, world) - drag.grab
                    val snapped = if (currentSnap) snap(raw, 1f).let { v ->
                        // Stick to the corners when close.
                        when {
                            v < threshold -> 0f
                            len - o.width - v < threshold -> len - o.width
                            else -> v
                        }
                    } else raw
                    o.copy(offset = snapped.coerceIn(0f, (len - o.width).coerceAtLeast(0f)))
                }
            }
            is Drag.InsertVertex -> Unit // converted to MoveVertex when the drag starts
        }
    }

    Canvas(
        modifier
            .onSizeChanged { size: IntSize ->
                camera.viewSize = size.toSize()
                if (!camera.initialized) camera.fit(store.plan.bounds(), touch * 2)
            }
            .pointerInput(Unit) {
                // Mouse wheel zoom (emulator / desktop mode).
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.type == PointerEventType.Scroll) {
                            val c = ev.changes.first()
                            camera.zoomAt(c.position, if (c.scrollDelta.y > 0) 1 / 1.15f else 1.15f)
                            c.consume()
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startWorld = camera.toWorld(down.position)
                    var drag = dragTarget(down.position)
                    var moved = false
                    var multi = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        val pressed = ev.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            multi = true
                            camera.offset += ev.calculatePan()
                            camera.zoomAt(ev.calculateCentroid(), ev.calculateZoom())
                        } else if (!multi) {
                            val ch = pressed[0]
                            if (!moved && (ch.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                moved = true
                                when (val dr = drag) {
                                    Drag.Pan -> Unit
                                    is Drag.InsertVertex -> {
                                        insertVertex(dr.roomId, dr.edge, dr.start)
                                        drag = Drag.MoveVertex(dr.roomId, dr.edge + 1, dr.start)
                                        onSelect(Selection.RoomSel(dr.roomId, dr.edge + 1))
                                    }
                                    is Drag.MoveItem -> { store.checkpoint(); onSelect(Selection.ItemSel(dr.id)) }
                                    is Drag.MoveVertex -> { store.checkpoint(); onSelect(Selection.RoomSel(dr.roomId, dr.index)) }
                                    is Drag.MoveRoom -> store.checkpoint()
                                    is Drag.MoveOpening -> { store.checkpoint(); onSelect(Selection.OpeningSel(dr.roomId, dr.id)) }
                                }
                            }
                            if (moved) applyDrag(drag, startWorld, ch.position, ch.previousPosition)
                        }
                        ev.changes.forEach { it.consume() }
                    }
                    guides = emptyList()
                    if (!moved && !multi) onTap(down.position)
                }
            },
    ) {
        val plan = store.plan
        val dp = density
        drawRect(palette.background)
        drawGrid(camera, palette)
        val labelStyle = TextStyle(fontSize = 11.sp, color = palette.label)
        val nameStyle = TextStyle(fontSize = 13.sp, color = palette.label, fontWeight = FontWeight.SemiBold)
        val dash = PathEffect.dashPathEffect(floatArrayOf(6f * dp, 4f * dp))
        val selectedRoom = (selection as? Selection.RoomSel)?.let { plan.room(it.id) }
        val selectedOpening = selection as? Selection.OpeningSel

        // Walls first, then floors on top: where rooms sit closer together than their walls are
        // thick, the floor wins and the thin inner line below still shows the boundary.
        for (room in plan.rooms) {
            val ring = polyPath(room.outerPolygon(), camera).apply {
                addPath(polyPath(room.points, camera))
                fillType = PathFillType.EvenOdd
            }
            drawPath(ring, palette.wall)
        }
        for (room in plan.rooms) drawPath(polyPath(room.points, camera), palette.floor)
        for (room in plan.rooms) {
            drawPath(polyPath(room.points, camera), if (room == selectedRoom) palette.accent else palette.wall,
                style = Stroke(width = (if (room == selectedRoom) 2.5f else 1f) * dp))
        }

        // Doors and windows
        for (room in plan.rooms) for (o in room.openings) {
            val g = room.openingGeo(o) ?: continue
            val selected = selectedOpening?.id == o.id
            val blocked = o.id in analysis.blockedOpenings
            val tone = when {
                selected -> palette.accent
                blocked -> if (o.type == OpeningType.DOOR) palette.error else palette.warning
                else -> palette.wall
            }
            val out = g.outward * (g.thickness + 1f / camera.scale)
            val inn = g.inward * (1f / camera.scale)
            val hole = polyPath(listOf(g.start + inn, g.end + inn, g.end + out, g.start + out), camera)
            if (o.type == OpeningType.WINDOW) {
                drawPath(hole, palette.background)
                drawPath(hole, palette.glass.copy(alpha = 0.45f))
                val mid = g.outward * (g.thickness / 2)
                drawLine(tone, camera.toScreen(g.start + mid), camera.toScreen(g.end + mid), 1.5f * dp)
                drawLine(tone, camera.toScreen(g.start), camera.toScreen(g.end), 1f * dp)
                drawLine(tone, camera.toScreen(g.start + g.outward * g.thickness), camera.toScreen(g.end + g.outward * g.thickness), 1f * dp)
            } else {
                drawPath(hole, palette.floor)
                val swing = room.doorSwing(o) ?: continue
                val hinge = swing.first()
                val arc = swing.drop(1)
                drawLine(tone, camera.toScreen(hinge), camera.toScreen(arc.last()), 2.5f * dp) // open leaf
                drawPath(Path().apply {
                    arc.forEachIndexed { k, p ->
                        val s = camera.toScreen(p)
                        if (k == 0) moveTo(s.x, s.y) else lineTo(s.x, s.y)
                    }
                }, tone, style = Stroke(width = 1.2f * dp, pathEffect = dash))
                if (blocked) drawPath(polyPath(swing, camera), palette.error.copy(alpha = 0.15f))
            }
            // Jambs
            for (p in listOf(g.start, g.end)) drawLine(tone, camera.toScreen(p), camera.toScreen(p + g.outward * g.thickness), 1.5f * dp)
        }

        for (room in plan.rooms) {
            val c = camera.toScreen(Geo.centroid(room.points))
            drawLabel(textMeasurer, if (room.locked) "🔒 ${room.name}" else room.name, c - Offset(0f, 9f * dp), nameStyle, null)
            drawLabel(textMeasurer, "%.1f m²".format(room.area / 10000f), c + Offset(0f, 9f * dp), labelStyle, null)
        }

        // Items
        val selectedItem = (selection as? Selection.ItemSel)?.let { plan.item(it.id) }
        for (item in plan.items) {
            val st = analysis.items[item.id]
            val ok = st?.ok ?: true
            val warn = ok && st?.blocksWindow == true
            val corners = item.corners()
            val path = polyPath(corners, camera)
            drawPath(path, Color(item.color).copy(alpha = 0.8f))
            if (!ok) drawPath(path, palette.error.copy(alpha = 0.3f))
            // A thicker line marks the back side (local -y) so rotation is visible.
            drawLine(Color.Black.copy(alpha = 0.5f), camera.toScreen(corners[0]), camera.toScreen(corners[1]), 3f * dp)
            val stroke = when {
                item == selectedItem -> palette.accent
                !ok -> palette.error
                warn -> palette.warning
                else -> Color.Black.copy(alpha = 0.6f)
            }
            drawPath(path, stroke, style = Stroke(width = if (item == selectedItem || !ok || warn) 3f * dp else 1f * dp))
            val c = camera.toScreen(item.center)
            if (item.locked) {
                // Padlock in the corner so it doesn't hide the name.
                val corner = camera.toScreen(item.corners()[2])
                val towardCenter = c - corner
                val at = corner + towardCenter * (12f * dp / towardCenter.getDistance().coerceAtLeast(1f))
                drawLabel(textMeasurer, "🔒", at, labelStyle.copy(fontSize = 10.sp), null)
            }
            val minSide = minOf(item.width, item.depth) * camera.scale
            if (minSide > 22f * dp) {
                val maxW = maxOf(item.width, item.depth) * camera.scale
                drawLabel(textMeasurer, item.name, c - Offset(0f, 7f * dp), labelStyle.copy(fontWeight = FontWeight.Medium), null, maxW)
                drawLabel(textMeasurer, "${fmtCm(item.width)}×${fmtCm(item.depth)}", c + Offset(0f, 7f * dp), labelStyle.copy(fontSize = 10.sp), null, maxW)
            }
        }

        // Wall lengths on top of furniture so they stay readable.
        for (room in plan.rooms) drawWallLabels(room, room == selectedRoom, camera, textMeasurer, labelStyle, palette)

        // Selection overlays
        if (selectedItem != null) {
            for (cl in Fit.clearances(selectedItem, Fit.obstacles(plan, selectedItem.id))) {
                if (cl.distance < 0.5f) continue
                val a = camera.toScreen(cl.from)
                val b = camera.toScreen(cl.to)
                drawLine(palette.measure, a, b, 1.5f * dp, pathEffect = dash)
                drawCircle(palette.measure, 2.5f * dp, b)
                if ((b - a).getDistance() > 24f * dp) {
                    drawLabel(textMeasurer, fmtCm(cl.distance), (a + b) / 2f, labelStyle.copy(color = palette.measure, fontWeight = FontWeight.Bold), palette.labelBg)
                }
            }
        }
        if (selectedOpening != null) {
            val room = plan.room(selectedOpening.roomId)
            val o = room?.opening(selectedOpening.id)
            val g = o?.let { room.openingGeo(it) }
            if (g != null) {
                // Distances from both corners of the wall, drawn just inside the room.
                val off = g.inward * (14f * dp / camera.scale)
                val style = labelStyle.copy(color = palette.measure, fontWeight = FontWeight.Bold)
                for ((a, b) in listOf(room.wallStart(o.wall) to g.start, g.end to room.wallEnd(o.wall), g.start to g.end)) {
                    val len = (b - a).length
                    if (len < 0.5f) continue
                    val sa = camera.toScreen(a + off)
                    val sb = camera.toScreen(b + off)
                    drawLine(palette.measure, sa, sb, 1.5f * dp)
                    drawLine(palette.measure, camera.toScreen(a), sa, 1f * dp)
                    drawLine(palette.measure, camera.toScreen(b), sb, 1f * dp)
                    if ((sb - sa).getDistance() > 20f * dp) drawLabel(textMeasurer, fmtCm(len), (sa + sb) / 2f, style, palette.labelBg)
                }
            }
        }
        if (selectedRoom != null && !selectedRoom.locked) {
            val selVertex = (selection as Selection.RoomSel).vertex
            selectedRoom.points.indices.forEach { i ->
                val m = camera.toScreen(edgeMid(selectedRoom, i))
                drawCircle(palette.background, 7f * dp, m)
                drawCircle(palette.accent, 7f * dp, m, style = Stroke(1.5f * dp))
                drawLine(palette.accent, m - Offset(3.5f * dp, 0f), m + Offset(3.5f * dp, 0f), 1.5f * dp)
                drawLine(palette.accent, m - Offset(0f, 3.5f * dp), m + Offset(0f, 3.5f * dp), 1.5f * dp)
            }
            selectedRoom.points.forEachIndexed { i, p ->
                val s = camera.toScreen(p)
                drawCircle(if (i == selVertex) palette.accent else palette.background, 9f * dp, s)
                drawCircle(palette.accent, 9f * dp, s, style = Stroke(2.5f * dp))
            }
        }

        // Snap guides: the wall or edge something just snapped to.
        for ((a, b) in guides) {
            val sa = camera.toScreen(a)
            val sb = camera.toScreen(b)
            drawLine(palette.snap.copy(alpha = 0.35f), sa, sb, 8f * dp)
            drawLine(palette.snap, sa, sb, 2f * dp, pathEffect = dash)
        }

        drawScaleBar(camera, textMeasurer, labelStyle, palette)
    }
}

private data class CanvasColors(
    val background: Color,
    val gridMinor: Color,
    val gridMajor: Color,
    val floor: Color,
    val wall: Color,
    val glass: Color,
    val accent: Color,
    val label: Color,
    val labelBg: Color,
    val error: Color,
    val warning: Color,
    val measure: Color,
    val snap: Color,
)

private fun polyPath(points: List<V>, camera: Camera) = Path().apply {
    points.forEachIndexed { i, p ->
        val s = camera.toScreen(p)
        if (i == 0) moveTo(s.x, s.y) else lineTo(s.x, s.y)
    }
    close()
}

private fun DrawScope.drawGrid(camera: Camera, c: CanvasColors) {
    val tl = camera.toWorld(Offset.Zero)
    val br = camera.toWorld(Offset(size.width, size.height))
    fun lines(step: Float, color: Color) {
        if (step * camera.scale < 8f * density) return
        var x = floor(tl.x / step) * step
        while (x <= br.x) {
            val sx = camera.toScreen(V(x, 0f)).x
            drawLine(color, Offset(sx, 0f), Offset(sx, size.height), 1f)
            x += step
        }
        var y = floor(tl.y / step) * step
        while (y <= br.y) {
            val sy = camera.toScreen(V(0f, y)).y
            drawLine(color, Offset(0f, sy), Offset(size.width, sy), 1f)
            y += step
        }
    }
    lines(10f, c.gridMinor)
    lines(if (100f * camera.scale >= 8f * density) 100f else 500f, c.gridMajor)
}

private fun DrawScope.drawWallLabels(
    room: Room, selected: Boolean, camera: Camera, tm: TextMeasurer, style: TextStyle, c: CanvasColors,
) {
    for (i in room.points.indices) {
        val len = room.wallLength(i)
        if (len * camera.scale < 36f * density && !selected) continue
        val out = -room.inward(i)
        val mid = edgeMid(room, i) + out * room.thicknessOf(i)
        val pos = camera.toScreen(mid) + Offset(out.x, out.y) * ((if (selected) 26f else 12f) * density)
        val text = if (selected) "${i + 1}: ${fmtCm(len)}" else fmtCm(len)
        drawLabel(tm, text, pos, if (selected) style.copy(color = c.accent, fontWeight = FontWeight.Bold) else style, c.labelBg)
    }
}

private fun DrawScope.drawScaleBar(camera: Camera, tm: TextMeasurer, style: TextStyle, c: CanvasColors) {
    val choices = floatArrayOf(10f, 20f, 50f, 100f, 200f, 500f, 1000f, 2000f, 5000f)
    val len = choices.firstOrNull { it * camera.scale >= 60f * density } ?: choices.last()
    val px = len * camera.scale
    val y = size.height - 16f * density
    val x0 = 16f * density
    drawLine(c.wall, Offset(x0, y), Offset(x0 + px, y), 2f * density)
    drawLine(c.wall, Offset(x0, y - 5f * density), Offset(x0, y + 5f * density), 2f * density)
    drawLine(c.wall, Offset(x0 + px, y - 5f * density), Offset(x0 + px, y + 5f * density), 2f * density)
    val text = if (len >= 100f) "${fmtCm(len / 100f)} m" else "${fmtCm(len)} cm"
    drawLabel(tm, text, Offset(x0 + px / 2, y - 12f * density), style, null)
}

/** Draws [text] centred on [center], optionally on a rounded background, skipping it if wider than [maxWidth]. */
private fun DrawScope.drawLabel(
    tm: TextMeasurer, text: String, center: Offset, style: TextStyle, bg: Color?, maxWidth: Float = Float.MAX_VALUE,
) {
    val layout = tm.measure(text, style)
    val w = layout.size.width.toFloat()
    val h = layout.size.height.toFloat()
    if (w > maxWidth) return
    val tl = Offset(center.x - w / 2, center.y - h / 2)
    if (bg != null) {
        drawRoundRect(bg, tl - Offset(3f * density, 1f * density), Size(w + 6f * density, h + 2f * density), CornerRadius(4f * density))
    }
    drawText(layout, topLeft = tl)
}
