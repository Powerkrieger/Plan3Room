package de.powerizzle.plan3room.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import de.powerizzle.plan3room.model.Item
import de.powerizzle.plan3room.model.Plan
import de.powerizzle.plan3room.model.Room
import de.powerizzle.plan3room.model.V

private enum class DialogKind { None, AddRoom, AddItem, EditRoom, EditItem, Clear }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(store: PlanStore) {
    val camera = remember { Camera() }
    var selection by remember { mutableStateOf<Selection>(Selection.None) }
    var snapOn by remember { mutableStateOf(true) }
    var dialog by remember { mutableStateOf(DialogKind.None) }
    var menuOpen by remember { mutableStateOf(false) }
    val plan = store.plan
    val status = remember(plan) { Fit.analyze(plan) }
    val fitPadding = with(LocalDensity.current) { 48.dp.toPx() }

    // Drop selections that no longer exist (e.g. after undo).
    val sel = selection
    if (sel is Selection.RoomSel && (plan.room(sel.id)?.let { (sel.vertex ?: 0) >= it.points.size } != false)) selection = Selection.None
    if (sel is Selection.ItemSel && plan.item(sel.id) == null) selection = Selection.None

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Plan3Room") },
                actions = {
                    TextButton(enabled = store.canUndo, onClick = store::undo) { Text("Undo") }
                    TextButton(enabled = store.canRedo, onClick = store::redo) { Text("Redo") }
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "More") }
                    DropdownMenu(menuOpen, { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Fit to screen") }, onClick = { menuOpen = false; camera.fit(plan.bounds(), fitPadding) })
                        DropdownMenuItem(text = { Text("Load example apartment") }, onClick = {
                            menuOpen = false
                            store.update { examplePlan() }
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
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { dialog = DialogKind.AddRoom }) {
                        Icon(Icons.Default.Add, null); Spacer(Modifier.width(4.dp)); Text("Room")
                    }
                    Button(onClick = { dialog = DialogKind.AddItem }) {
                        Icon(Icons.Default.Add, null); Spacer(Modifier.width(4.dp)); Text("Object")
                    }
                    Spacer(Modifier.weight(1f))
                    FilterChip(selected = snapOn, onClick = { snapOn = !snapOn }, label = { Text("Snap") })
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            PlanCanvas(store, camera, selection, snapOn, status, { selection = it }, Modifier.fillMaxSize())

            if (plan.rooms.isEmpty() && plan.items.isEmpty()) {
                Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Start by adding a room with its measured inner size, then add furniture to see if it fits.",
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.size(12.dp))
                    OutlinedButton(onClick = {
                        store.update { examplePlan() }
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
                                store.update { p -> p.copy(items = p.items + item.copy(id = id, center = item.center + V(20f, 20f))) }
                                selection = Selection.ItemSel(id)
                            },
                            onDelete = { store.update { p -> p.copy(items = p.items.filter { it.id != item.id }) }; selection = Selection.None },
                        )
                    }
                    is Selection.RoomSel -> plan.room(current.id)?.let { room ->
                        RoomPanel(
                            room, current.vertex,
                            onEdit = { dialog = DialogKind.EditRoom },
                            onDeleteCorner = {
                                val v = current.vertex ?: return@RoomPanel
                                store.update { p -> p.updateRoom(room.id) { r -> r.copy(points = r.points.filterIndexed { k, _ -> k != v }) } }
                                selection = Selection.RoomSel(room.id)
                            },
                            onDelete = { store.update { p -> p.copy(rooms = p.rooms.filter { it.id != room.id }) }; selection = Selection.None },
                        )
                    }
                    Selection.None -> Unit
                }
            }
        }
    }

    when (dialog) {
        DialogKind.None -> Unit
        DialogKind.AddRoom -> AddRoomDialog("Room ${plan.rooms.size + 1}", { dialog = DialogKind.None }) { name, w, l ->
            val b = plan.bounds()
            val origin = if (b == null) V(0f, 0f) else V(b[2], b[1]) // right next to what exists
            val id = plan.nextId()
            store.update { p -> p.copy(rooms = p.rooms + Room.rectangle(id, name, origin, w, l)) }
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
        DialogKind.Clear -> AlertDialog(
            onDismissRequest = { dialog = DialogKind.None },
            title = { Text("Clear plan?") },
            text = { Text("Removes all rooms and objects. You can still undo this.") },
            confirmButton = {
                TextButton(onClick = { store.update { Plan() }; selection = Selection.None; dialog = DialogKind.None }) { Text("Clear") }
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
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp).background(Color(item.color), CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(item.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                val (text, color) = when {
                    status == null || status.ok -> "Fits" to Color(0xFF2E7D32)
                    status.outside -> "Sticks out of the room" to MaterialTheme.colorScheme.error
                    else -> "Overlaps " + status.overlaps.mapNotNull { plan.item(it)?.name }.joinToString() to MaterialTheme.colorScheme.error
                }
                Text(text, color = color, style = MaterialTheme.typography.labelLarge)
            }
            Text(
                "${fmtCm(item.width)} × ${fmtCm(item.depth)} cm, height ${fmtCm(item.height)} cm · ${fmtCm(item.rotation)}°",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                TextButton(onClick = { onRotate(90f) }) { Text("↻90°") }
                TextButton(onClick = { onRotate(15f) }) { Text("↻15°") }
                TextButton(onClick = onEdit) { Text("Edit") }
                TextButton(onClick = onDuplicate) { Text("Copy") }
                TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun RoomPanel(room: Room, vertex: Int?, onEdit: () -> Unit, onDeleteCorner: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(room.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("%.2f m²".format(room.area / 10000f), style = MaterialTheme.typography.labelLarge)
            }
            Text(
                "Drag the room or its corners. Tap ＋ on a wall to add a corner.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onEdit) { Text("Edit walls") }
                TextButton(enabled = vertex != null && room.points.size > 3, onClick = onDeleteCorner) { Text("Delete corner") }
                TextButton(onClick = onDelete) { Text("Delete room", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

/** A small two-room apartment with an L-shaped living room, to try things out. */
fun examplePlan(): Plan {
    val living = Room(1, "Living", listOf(V(0f, 0f), V(520f, 0f), V(520f, 420f), V(300f, 420f), V(300f, 300f), V(0f, 300f)))
    val bedroom = Room.rectangle(2, "Bedroom", V(520f, 0f), 340f, 380f)
    val bath = Room.rectangle(3, "Bath", V(0f, 300f), 300f, 200f)
    return Plan(
        rooms = listOf(living, bedroom, bath),
        items = listOf(
            Item(4, "Sofa 3-seat", 210f, 90f, 85f, V(160f, 255f), 180f, 0xFF6AA56B.toInt()),
            Item(5, "Double bed", 160f, 200f, 45f, V(690f, 100f), 0f, 0xFF5C8DB8.toInt()),
            Item(6, "Wardrobe", 150f, 60f, 220f, V(690f, 350f), 180f, 0xFF8D6E63.toInt()),
            Item(7, "Dining table", 160f, 90f, 75f, V(410f, 200f), 90f, 0xFF8D6E63.toInt()),
        ),
    )
}
