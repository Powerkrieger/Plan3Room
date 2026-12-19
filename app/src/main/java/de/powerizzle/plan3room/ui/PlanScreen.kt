package de.powerizzle.plan3room.ui

import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.filled.Lock
import android.widget.Toast
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.powerizzle.plan3room.model.Fit
import de.powerizzle.plan3room.model.DEFAULT_WALL
import de.powerizzle.plan3room.model.Item
import de.powerizzle.plan3room.model.Opening
import de.powerizzle.plan3room.model.OpeningType
import de.powerizzle.plan3room.model.Plan
import de.powerizzle.plan3room.model.Room
import de.powerizzle.plan3room.model.V

private enum class DialogKind { None, AddRoom, AddItem, EditRoom, EditItem, EditOpening, Clear }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(store: PlanStore) {
    val camera = remember { Camera() }
    var selection by remember { mutableStateOf<Selection>(Selection.None) }
    var snapOn by remember { mutableStateOf(true) }
    var dialog by remember { mutableStateOf(DialogKind.None) }
    var menuOpen by remember { mutableStateOf(false) }
    var placing by remember { mutableStateOf<OpeningType?>(null) }
    var plansOpen by remember { mutableStateOf(false) }
    val files = rememberPlanFiles(store)
    val context = LocalContext.current
    val plan = store.plan
    val analysis = remember(plan) { Fit.analyze(plan) }
    val status = analysis.items
    val fitPadding = with(LocalDensity.current) { 48.dp.toPx() }

    // Drop selections that no longer exist (e.g. after undo).
    val sel = selection
    if (sel is Selection.RoomSel && (plan.room(sel.id)?.let { (sel.vertex ?: 0) >= it.points.size } != false)) selection = Selection.None
    if (sel is Selection.ItemSel && plan.item(sel.id) == null) selection = Selection.None
    if (sel is Selection.OpeningSel && plan.room(sel.roomId)?.opening(sel.id) == null) selection = Selection.None

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    // The open plan's name; tap to switch, create or manage plans.
                    Row(Modifier.clickable { plansOpen = true }, verticalAlignment = Alignment.CenterVertically) {
                        Text(plan.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Text(" ▾", color = MaterialTheme.colorScheme.primary)
                    }
                },
                actions = {
                    FilterChip(
                        selected = snapOn,
                        onClick = { snapOn = !snapOn },
                        label = { Text("Snap") },
                        leadingIcon = if (snapOn) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null,
                    )
                    IconButton(enabled = store.canUndo, onClick = store::undo) { Text("↶", style = MaterialTheme.typography.headlineSmall) }
                    IconButton(enabled = store.canRedo, onClick = store::redo) { Text("↷", style = MaterialTheme.typography.headlineSmall) }
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "More") }
                    DropdownMenu(menuOpen, { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Plans…") }, onClick = { menuOpen = false; plansOpen = true })
                        DropdownMenuItem(text = { Text("Export plan…") }, onClick = { menuOpen = false; files.export(store.currentId) })
                        DropdownMenuItem(text = { Text("Share plan…") }, onClick = { menuOpen = false; files.share(store.currentId) })
                        DropdownMenuItem(text = { Text("Import plan…") }, onClick = { menuOpen = false; files.import() })
                        HorizontalDivider()
                        val allLocked = plan.rooms.isNotEmpty() && plan.rooms.all { it.locked }
                        DropdownMenuItem(
                            text = { Text(if (allLocked) "Unlock floor plan" else "Lock floor plan") },
                            enabled = plan.rooms.isNotEmpty(),
                            leadingIcon = { Icon(Icons.Default.Lock, null) },
                            onClick = {
                                menuOpen = false
                                store.update { p -> p.copy(rooms = p.rooms.map { it.copy(locked = !allLocked) }) }
                                Toast.makeText(
                                    context,
                                    if (allLocked) "Rooms can be changed again" else "All rooms, doors and windows are locked; furniture still moves",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                        )
                        DropdownMenuItem(text = { Text("Fit to screen") }, onClick = { menuOpen = false; camera.fit(plan.bounds(), fitPadding) })
                        DropdownMenuItem(text = { Text("Load example apartment") }, onClick = {
                            menuOpen = false
                            store.update { examplePlan().copy(name = it.name) }
                            selection = Selection.None
                            camera.fit(store.plan.bounds(), fitPadding)
                        })
                        DropdownMenuItem(text = { Text("Clear plan…") }, onClick = { menuOpen = false; dialog = DialogKind.Clear })
                    }
                },
            )
        },
        bottomBar = {
            BottomAppBar {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val pad = PaddingValues(horizontal = 6.dp)
                    Button(onClick = { placing = null; dialog = DialogKind.AddRoom }, Modifier.weight(1f), contentPadding = pad) { Text("+ Room", maxLines = 1) }
                    Button(onClick = { placing = null; dialog = DialogKind.AddItem }, Modifier.weight(1f), contentPadding = pad) { Text("+ Object", maxLines = 1) }
                    FilledTonalButton(enabled = plan.rooms.isNotEmpty(), onClick = { placing = OpeningType.DOOR; selection = Selection.None },
                        modifier = Modifier.weight(1f), contentPadding = pad) { Text("+ Door", maxLines = 1) }
                    FilledTonalButton(enabled = plan.rooms.isNotEmpty(), onClick = { placing = OpeningType.WINDOW; selection = Selection.None },
                        modifier = Modifier.weight(1f), contentPadding = pad) { Text("+ Window", maxLines = 1) }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            PlanCanvas(
                store, camera, selection, snapOn, analysis, placing,
                onPlace = { roomId, wall, at ->
                    val type = placing ?: return@PlanCanvas
                    val room = plan.room(roomId) ?: return@PlanCanvas
                    if (room.locked) {
                        Toast.makeText(context, "${room.name} is locked. Unlock it to add doors or windows.", Toast.LENGTH_SHORT).show()
                        return@PlanCanvas
                    }
                    val id = plan.nextId()
                    val len = room.wallLength(wall)
                    val proto = if (type == OpeningType.DOOR) Opening.door(id, wall, 0f) else Opening.window(id, wall, 0f)
                    val width = minOf(proto.width, len)
                    val o = proto.copy(width = width, offset = snap(at - width / 2, 1f).coerceIn(0f, len - width))
                    store.update { p -> p.updateRoom(roomId) { it.copy(openings = it.openings + o) } }
                    selection = Selection.OpeningSel(roomId, id)
                    placing = null
                },
                onSelect = { selection = it },
                modifier = Modifier.fillMaxSize(),
            )

            // Total floor area of all rooms (inner sizes), and how much of it furniture covers.
            if (plan.rooms.isNotEmpty() && placing == null) {
                val total = plan.rooms.sumOf { it.area.toDouble() } / 10000.0
                val furniture = plan.items.sumOf { (it.width * it.depth).toDouble() } / 10000.0
                Card(Modifier.align(Alignment.TopStart).padding(8.dp)) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(
                            "%.2f m² total · %d room%s".format(total, plan.rooms.size, if (plan.rooms.size == 1) "" else "s"),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        if (plan.items.isNotEmpty()) {
                            Text(
                                "Furniture %.2f m² · free %.2f m²".format(furniture, (total - furniture).coerceAtLeast(0.0)),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            placing?.let { type ->
                Card(Modifier.align(Alignment.TopCenter).padding(8.dp)) {
                    Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Tap a wall to place the ${if (type == OpeningType.DOOR) "door" else "window"}", Modifier.weight(1f, fill = false))
                        TextButton(onClick = { placing = null }) { Text("Cancel") }
                    }
                }
            }

            if (plan.rooms.isEmpty() && plan.items.isEmpty()) {
                Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Start by adding a room with its measured inner size, then add furniture to see if it fits.",
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.size(12.dp))
                    OutlinedButton(onClick = {
                        store.update { examplePlan().copy(name = it.name) }
                        camera.fit(store.plan.bounds(), fitPadding)
                    }) { Text("Load example apartment") }
                }
            }

            val current = selection
            Box(Modifier.align(Alignment.BottomCenter).padding(8.dp)) {
                when (current) {
                    is Selection.ItemSel -> plan.item(current.id)?.let { item ->
                        ItemPanel(
                            item, status[item.id], plan,
                            onRotate = { deg -> store.update { p -> p.updateItem(item.id) { it.copy(rotation = ((it.rotation + deg) % 360f + 360f) % 360f) } } },
                            onEdit = { dialog = DialogKind.EditItem },
                            onDuplicate = {
                                val id = plan.nextId()
                                store.update { p -> p.copy(items = p.items + item.copy(id = id, center = item.center + V(20f, 20f), locked = false)) }
                                selection = Selection.ItemSel(id)
                            },
                            onDelete = { store.update { p -> p.copy(items = p.items.filter { it.id != item.id }) }; selection = Selection.None },
                            onToggleLock = { store.update { p -> p.updateItem(item.id) { it.copy(locked = !it.locked) } } },
                        )
                    }
                    is Selection.RoomSel -> plan.room(current.id)?.let { room ->
                        RoomPanel(
                            room, current.vertex,
                            onEdit = { dialog = DialogKind.EditRoom },
                            onDeleteCorner = {
                                val v = current.vertex ?: return@RoomPanel
                                store.update { p -> p.updateRoom(room.id) { r -> r.deleteCorner(v) } }
                                selection = Selection.RoomSel(room.id)
                            },
                            onDelete = { store.update { p -> p.copy(rooms = p.rooms.filter { it.id != room.id }) }; selection = Selection.None },
                            onToggleLock = {
                                store.update { p -> p.updateRoom(room.id) { it.copy(locked = !it.locked) } }
                                selection = Selection.RoomSel(room.id)
                            },
                        )
                    }
                    is Selection.OpeningSel -> plan.room(current.roomId)?.let { room ->
                        room.opening(current.id)?.let { o ->
                            OpeningPanel(
                                room, o, blocked = o.id in analysis.blockedOpenings,
                                onChange = { f -> store.update { p -> p.updateOpening(room.id, o.id, f) } },
                                onEdit = { dialog = DialogKind.EditOpening },
                                onDelete = {
                                    store.update { p -> p.updateRoom(room.id) { r -> r.copy(openings = r.openings.filter { it.id != o.id }) } }
                                    selection = Selection.None
                                },
                                onUnlockRoom = { store.update { p -> p.updateRoom(room.id) { it.copy(locked = false) } } },
                            )
                        }
                    }
                    Selection.None -> Unit
                }
            }
        }
    }

    if (plansOpen) PlansSheet(store, files) { plansOpen = false }

    // Another plan was opened: start without selection and show all of it.
    androidx.compose.runtime.LaunchedEffect(store.currentId) {
        selection = Selection.None
        placing = null
        camera.fit(store.plan.bounds(), fitPadding)
    }

    when (dialog) {
        DialogKind.None -> Unit
        DialogKind.AddRoom -> AddRoomDialog("Room ${plan.rooms.size + 1}", { dialog = DialogKind.None }) { name, w, l, t, h ->
            // Right next to the existing rooms, one wall thickness apart.
            val rightmost = plan.rooms.maxByOrNull { r -> r.points.maxOf { it.x } }
            val origin = if (rightmost == null) V(0f, 0f)
            else V(rightmost.points.maxOf { it.x } + t, plan.rooms.minOf { r -> r.points.minOf { it.y } })
            val id = plan.nextId()
            store.update { p -> p.copy(rooms = p.rooms + Room.rectangle(id, name, origin, w, l, t, h)) }
            selection = Selection.RoomSel(id)
            dialog = DialogKind.None
            camera.fit(store.plan.bounds(), fitPadding)
        }
        DialogKind.AddItem -> AddItemDialog({ dialog = DialogKind.None }) { preset ->
            val id = plan.nextId()
            val c = camera.viewCenter()
            store.update { p ->
                p.copy(items = p.items + Item(id, preset.name, preset.width, preset.depth, preset.height, V(snap(c.x, 1f), snap(c.y, 1f)), 0f, preset.color))
            }
            selection = Selection.ItemSel(id)
            dialog = DialogKind.None
        }
        DialogKind.EditRoom -> (selection as? Selection.RoomSel)?.let { plan.room(it.id) }?.let { room ->
            EditRoomDialog(room, { dialog = DialogKind.None }) { r ->
                store.update { p -> p.updateRoom(room.id) { r } }
                dialog = DialogKind.None
            }
        } ?: run { dialog = DialogKind.None }
        DialogKind.EditItem -> (selection as? Selection.ItemSel)?.let { plan.item(it.id) }?.let { item ->
            EditItemDialog(item, { dialog = DialogKind.None }) { i ->
                store.update { p -> p.updateItem(item.id) { i } }
                dialog = DialogKind.None
            }
        } ?: run { dialog = DialogKind.None }
        DialogKind.EditOpening -> (selection as? Selection.OpeningSel)?.let { s -> plan.room(s.roomId)?.let { r -> r.opening(s.id)?.let { r to it } } }?.let { (room, o) ->
            EditOpeningDialog(o, room.wallLength(o.wall), { dialog = DialogKind.None }) { edited ->
                store.update { p -> p.updateOpening(room.id, o.id) { edited } }
                dialog = DialogKind.None
            }
        } ?: run { dialog = DialogKind.None }
        DialogKind.Clear -> AlertDialog(
            onDismissRequest = { dialog = DialogKind.None },
            title = { Text("Clear plan?") },
            text = { Text("Removes all rooms and objects. You can still undo this.") },
            confirmButton = {
                TextButton(onClick = { store.update { Plan(name = it.name) }; selection = Selection.None; dialog = DialogKind.None }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { dialog = DialogKind.None }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ItemPanel(
    item: Item,
    status: de.powerizzle.plan3room.model.ItemStatus?,
    plan: Plan,
    onRotate: (Float) -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onToggleLock: () -> Unit,
) {
    val free = !item.locked
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp).background(Color(item.color), CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(item.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                val err = MaterialTheme.colorScheme.error
                val (text, color) = when {
                    status == null -> "Fits" to Color(0xFF2E7D32)
                    status.outside -> "Sticks out of the room" to err
                    status.overlaps.isNotEmpty() -> "Overlaps " + status.overlaps.mapNotNull { plan.item(it)?.name }.joinToString() to err
                    status.blocksDoor -> "Blocks a door" to err
                    status.tooTall -> "Taller than the ceiling" to err
                    status.blocksWindow -> "In front of a window" to Color(0xFFF9A825)
                    else -> "Fits" to Color(0xFF2E7D32)
                }
                Text(text, color = color, style = MaterialTheme.typography.labelLarge)
            }
            Text(
                "${fmtCm(item.width)} × ${fmtCm(item.depth)} cm, height ${fmtCm(item.height)} cm · ${fmtCm(item.rotation)}°" +
                    if (item.locked) " · locked in place" else "",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                LockButton(item.locked, onToggleLock)
                TextButton(enabled = free, onClick = { onRotate(90f) }) { Text("↻90°") }
                TextButton(enabled = free, onClick = { onRotate(15f) }) { Text("↻15°") }
                TextButton(enabled = free, onClick = onEdit) { Text("Edit") }
                TextButton(onClick = onDuplicate) { Text("Copy") }
                TextButton(enabled = free, onClick = onDelete) { Text("Delete", color = if (free) MaterialTheme.colorScheme.error else Color.Unspecified) }
            }
        }
    }
}

@Composable
private fun RoomPanel(
    room: Room,
    vertex: Int?,
    onEdit: () -> Unit,
    onDeleteCorner: () -> Unit,
    onDelete: () -> Unit,
    onToggleLock: () -> Unit,
) {
    val free = !room.locked
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(room.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("%.2f m²".format(room.area / 10000f), style = MaterialTheme.typography.labelLarge)
            }
            Text(
                if (free) "Drag the room or its corners. Tap ＋ on a wall to add a corner."
                else "Locked: walls, corners, doors and windows stay as they are.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp)) {
                LockButton(room.locked, onToggleLock)
                TextButton(enabled = free, onClick = onEdit) { Text("Edit walls") }
                TextButton(enabled = free && vertex != null && room.points.size > 3, onClick = onDeleteCorner) { Text("Delete corner") }
                TextButton(enabled = free, onClick = onDelete) {
                    Text("Delete room", color = if (free) MaterialTheme.colorScheme.error else Color.Unspecified)
                }
            }
        }
    }
}

@Composable
private fun OpeningPanel(
    room: Room,
    o: Opening,
    blocked: Boolean,
    onChange: ((Opening) -> Opening) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onUnlockRoom: () -> Unit,
) {
    val isDoor = o.type == OpeningType.DOOR
    val free = !room.locked
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${if (isDoor) "Door" else "Window"} · ${room.name}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (blocked) Text(if (isDoor) "Blocked" else "Partly blocked",
                    color = if (isDoor) MaterialTheme.colorScheme.error else Color(0xFFF9A825), style = MaterialTheme.typography.labelLarge)
            }
            Text(
                buildString {
                    append("${fmtCm(o.width)} × ${fmtCm(o.height)} cm")
                    if (!isDoor) append(", sill ${fmtCm(o.sill)} cm")
                    val rest = room.wallLength(o.wall) - o.offset - o.width
                    append(" · wall ${o.wall + 1}, ${fmtCm(o.offset)} / ${fmtCm(rest.coerceAtLeast(0f))} cm to the corners")
                },
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp)) {
                if (!free) LockButton(locked = true, onToggle = onUnlockRoom, unlockLabel = "Unlock room")
                if (isDoor) {
                    TextButton(enabled = free, onClick = { onChange { it.copy(hingeAtStart = !it.hingeAtStart) } }) { Text("Flip hinge") }
                    TextButton(enabled = free, onClick = { onChange { it.copy(swingInside = !it.swingInside) } }) { Text("Swing in/out") }
                }
                TextButton(enabled = free, onClick = onEdit) { Text("Edit") }
                TextButton(enabled = free, onClick = onDelete) {
                    Text("Delete", color = if (free) MaterialTheme.colorScheme.error else Color.Unspecified)
                }
            }
        }
    }
}

@Composable
private fun LockButton(locked: Boolean, onToggle: () -> Unit, unlockLabel: String = "Unlock") {
    if (locked) {
        FilledTonalButton(onClick = onToggle, contentPadding = PaddingValues(horizontal = 12.dp)) {
            Icon(Icons.Default.Lock, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(unlockLabel)
        }
    } else {
        TextButton(onClick = onToggle) {
            Icon(Icons.Default.Lock, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Lock")
        }
    }
}

/**
 * A small apartment to try things out: an L-shaped living room, bedroom and bath with 30 cm outer
 * walls and 12 cm inner walls, doors and windows.
 */
fun examplePlan(): Plan {
    val ext = 30f
    val int = DEFAULT_WALL
    val notch = 300f + int // where the living room's lower part starts, right of the bath
    val bedX = 520f + int
    val living = Room(
        1, "Living",
        listOf(V(0f, 0f), V(520f, 0f), V(520f, 420f), V(notch, 420f), V(notch, 300f), V(0f, 300f)),
        listOf(ext, int, ext, int, int, ext),
        openings = listOf(
            Opening.window(10, 0, 150f, 160f),
            Opening.door(11, 1, 250f).copy(swingInside = false), // into the bedroom
            Opening.door(12, 2, 60f, 100f),                       // entrance
            Opening.door(13, 4, 100f, 80f).copy(swingInside = false), // into the bath
        ),
    )
    val bedroom = Room.rectangle(2, "Bedroom", V(bedX, 0f), 340f, 380f, ext).let { r ->
        r.copy(thickness = listOf(ext, ext, ext, int), openings = listOf(Opening.window(14, 1, 130f, 120f)))
    }
    val bath = Room.rectangle(3, "Bath", V(0f, 300f + int), 300f, 200f, ext).let { r ->
        r.copy(thickness = listOf(int, int, ext, ext), openings = listOf(Opening.window(15, 2, 120f, 60f).copy(sill = 120f, height = 80f)))
    }
    return Plan(
        rooms = listOf(living, bedroom, bath),
        items = listOf(
            Item(4, "Sofa 3-seat", 210f, 90f, 85f, V(45f, 150f), 270f, 0xFF6AA56B.toInt()),
            Item(5, "Double bed", 160f, 200f, 45f, V(bedX + 170f, 100f), 0f, 0xFF5C8DB8.toInt()),
            Item(6, "Wardrobe", 150f, 60f, 220f, V(bedX + 170f, 350f), 180f, 0xFF8D6E63.toInt()),
            Item(7, "Dining table", 160f, 90f, 75f, V(410f, 200f), 90f, 0xFF8D6E63.toInt()),
        ),
    )
}
