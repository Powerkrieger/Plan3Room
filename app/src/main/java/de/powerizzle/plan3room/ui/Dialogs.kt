package de.powerizzle.plan3room.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.powerizzle.plan3room.model.Item
import de.powerizzle.plan3room.model.Preset
import de.powerizzle.plan3room.model.Presets
import de.powerizzle.plan3room.model.Room

fun parseCm(s: String): Float? = s.trim().replace(',', '.').toFloatOrNull()

@Composable
fun NumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, positive: Boolean = true) {
    val v = parseCm(value)
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = v == null || (positive && v <= 0f),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

@Composable
fun AddRoomDialog(defaultName: String, onDismiss: () -> Unit, onAdd: (name: String, width: Float, length: Float) -> Unit) {
    var name by remember { mutableStateOf(defaultName) }
    var w by remember { mutableStateOf("400") }
    var l by remember { mutableStateOf("300") }
    val wv = parseCm(w)
    val lv = parseCm(l)
    val valid = wv != null && lv != null && wv > 0 && lv > 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add room") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Inner dimensions in cm. You can drag corners or add corners afterwards for other shapes.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Width (cm)", w, { w = it }, Modifier.weight(1f))
                    NumberField("Length (cm)", l, { l = it }, Modifier.weight(1f))
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onAdd(name.ifBlank { defaultName }, wv!!, lv!!) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun EditRoomDialog(room: Room, onDismiss: () -> Unit, onSave: (Room) -> Unit) {
    var name by remember { mutableStateOf(room.name) }
    val walls = remember { mutableStateListOf(*room.points.indices.map { fmtCm(room.wallLength(it)) }.toTypedArray()) }
    val valid = walls.all { (parseCm(it) ?: 0f) > 0f }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit room") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Text("Wall lengths in cm (numbered on the plan). Changing a wall pushes the following wall.",
                    style = MaterialTheme.typography.bodySmall)
                walls.forEachIndexed { i, v ->
                    NumberField("Wall ${i + 1}", v, { walls[i] = it }, Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                var r = room.copy(name = name.ifBlank { room.name })
                walls.forEachIndexed { i, v ->
                    val len = parseCm(v)!!
                    if (kotlin.math.abs(len - r.wallLength(i)) > 0.05f) r = r.withWallLength(i, len)
                }
                onSave(r)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun AddItemDialog(onDismiss: () -> Unit, onAdd: (Preset) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (custom) "Custom object" else "Add object") },
        text = {
            if (custom) {
                ItemFields(
                    initial = Preset("Box", 100f, 50f, 50f, Presets.colors[4]),
                    onDone = onAdd,
                    doneLabel = "Add",
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 460.dp)) {
                    item {
                        Text("Custom size…", Modifier.fillMaxWidth().clickable { custom = true }.padding(vertical = 12.dp),
                            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                    }
                    Presets.all.forEach { (category, presets) ->
                        item {
                            HorizontalDivider()
                            Text(category, Modifier.padding(top = 10.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge)
                        }
                        items(presets) { p ->
                            Row(
                                Modifier.fillMaxWidth().clickable { onAdd(p) }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(14.dp).background(Color(p.color), CircleShape))
                                Spacer(Modifier.width(10.dp))
                                Text(p.name, Modifier.weight(1f))
                                Text("${fmtCm(p.width)}×${fmtCm(p.depth)}×${fmtCm(p.height)}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { if (custom) custom = false else onDismiss() }) { Text(if (custom) "Back" else "Cancel") } },
    )
}

@Composable
fun EditItemDialog(item: Item, onDismiss: () -> Unit, onSave: (Item) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit object") },
        text = {
            ItemFields(
                initial = Preset(item.name, item.width, item.depth, item.height, item.color),
                rotation = item.rotation,
                onDone = { p, rot ->
                    onSave(item.copy(name = p.name, width = p.width, depth = p.depth, height = p.height, color = p.color, rotation = rot ?: item.rotation))
                },
                doneLabel = "Save",
            )
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ItemFields(initial: Preset, doneLabel: String, onDone: (Preset) -> Unit) =
    ItemFields(initial, null, { p, _ -> onDone(p) }, doneLabel)

@Composable
private fun ItemFields(initial: Preset, rotation: Float?, onDone: (Preset, Float?) -> Unit, doneLabel: String) {
    var name by remember { mutableStateOf(initial.name) }
    var w by remember { mutableStateOf(fmtCm(initial.width)) }
    var d by remember { mutableStateOf(fmtCm(initial.depth)) }
    var h by remember { mutableStateOf(fmtCm(initial.height)) }
    var rot by remember { mutableStateOf(rotation?.let { fmtCm(it) } ?: "") }
    var color by remember { mutableIntStateOf(initial.color) }
    val wv = parseCm(w)
    val dv = parseCm(d)
    val hv = parseCm(h)
    val rv = parseCm(rot)
    val valid = wv != null && dv != null && wv > 0 && dv > 0 && (hv ?: 0f) >= 0 && (rotation == null || rv != null)
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("Width", w, { w = it }, Modifier.weight(1f))
            NumberField("Depth", d, { d = it }, Modifier.weight(1f))
            NumberField("Height", h, { h = it }, Modifier.weight(1f))
        }
        if (rotation != null) NumberField("Rotation (°)", rot, { rot = it }, Modifier.fillMaxWidth(), positive = false)
        Text("All sizes in cm. The dark edge is the back.", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Presets.colors.forEach { c ->
                Box(
                    Modifier.size(28.dp).background(Color(c), CircleShape)
                        .border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        .clickable { color = c },
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(enabled = valid, onClick = {
                onDone(Preset(name.ifBlank { "Object" }, wv!!, dv!!, hv ?: 0f, color), rv?.let { ((it % 360f) + 360f) % 360f })
            }) { Text(doneLabel) }
        }
    }
}
