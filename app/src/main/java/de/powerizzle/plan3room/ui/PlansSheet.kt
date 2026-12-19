package de.powerizzle.plan3room.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.text.DateFormat
import java.util.Date

/** File name for exports: the plan name without characters file systems dislike. */
fun exportFileName(name: String) = name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").trim().ifBlank { "plan" } + ".plan3room.json"

/** Sends a plan as a file to another app (messenger, mail, cloud drive). */
fun sharePlan(context: Context, name: String, json: String) {
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    val file = File(dir, exportFileName(name)).apply { writeText(json) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "application/json"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "$name (Plan3Room)")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Share plan"))
}

/** Export (save as file), import and share, wired to the system file picker. */
class PlanFiles(val export: (id: String) -> Unit, val import: () -> Unit, val share: (id: String) -> Unit)

@Composable
fun rememberPlanFiles(store: PlanStore): PlanFiles {
    val context = LocalContext.current
    var pendingExport by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val id = pendingExport
        pendingExport = null
        if (uri == null || id == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(store.json(id)!!.toByteArray()) }
        }.isSuccess
        Toast.makeText(context, if (ok) "Plan exported" else "Export failed", Toast.LENGTH_SHORT).show()
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
            store.import(text)
        }.isSuccess
        Toast.makeText(context, if (ok) "Plan imported" else "That file is not a Plan3Room plan", Toast.LENGTH_LONG).show()
    }
    return remember(store) {
        PlanFiles(
            export = { id ->
                pendingExport = id
                val name = store.library.list().firstOrNull { it.id == id }?.name ?: store.plan.name
                exportLauncher.launch(exportFileName(name))
            },
            import = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            share = { id ->
                val name = store.library.list().firstOrNull { it.id == id }?.name ?: store.plan.name
                store.json(id)?.let { sharePlan(context, name, it) }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlansSheet(store: PlanStore, files: PlanFiles, onDismiss: () -> Unit) {
    val plans = remember(store.libraryVersion) { store.library.list() }
    var naming by remember { mutableStateOf<Pair<String?, String>?>(null) } // (plan id or null for new, initial name)
    var deleting by remember { mutableStateOf<PlanInfo?>(null) }
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Plans", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = files.import) { Text("Import") }
                Box(Modifier.padding(start = 8.dp)) {
                    FilledTonalButton(onClick = { naming = null to "New plan" }) { Text("+ New") }
                }
            }
            Text("Plans are saved automatically on this device. Export or share a plan to keep a copy elsewhere.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
            LazyColumn(Modifier.heightIn(max = 520.dp)) {
                items(plans, key = { it.id }) { info ->
                    val current = info.id == store.currentId
                    var menu by remember { mutableStateOf(false) }
                    HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().clickable { store.open(info.id); onDismiss() }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                info.name + if (current) "  · open" else "",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                "${info.rooms} room${if (info.rooms == 1) "" else "s"} · ${"%.1f".format(info.area / 10000f)} m² · " +
                                    dateFormat.format(Date(info.modified)),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Actions for ${info.name}") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; naming = info.id to info.name })
                                DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; store.duplicate(info.id) })
                                DropdownMenuItem(text = { Text("Export file…") }, onClick = { menu = false; files.export(info.id) })
                                DropdownMenuItem(text = { Text("Share…") }, onClick = { menu = false; files.share(info.id) })
                                DropdownMenuItem(text = { Text("Delete…", color = MaterialTheme.colorScheme.error) },
                                    onClick = { menu = false; deleting = info })
                            }
                        }
                    }
                }
            }
        }
    }

    naming?.let { (id, initial) ->
        NameDialog(
            title = if (id == null) "New plan" else "Rename plan",
            initial = initial,
            onDismiss = { naming = null },
        ) { name ->
            if (id == null) {
                store.newPlan(name)
                onDismiss()
            } else {
                store.rename(id, name)
            }
            naming = null
        }
    }
    deleting?.let { info ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"${info.name}\"?") },
            text = { Text("The plan is removed from this device. This can't be undone; export it first if you want to keep a copy.") },
            confirmButton = {
                TextButton(onClick = { store.delete(info.id); deleting = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    // Start with the whole name selected so typing replaces it.
    var name by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true,
                    modifier = Modifier.focusRequester(focus))
            }
        },
        confirmButton = { TextButton(enabled = name.text.isNotBlank(), onClick = { onConfirm(name.text.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
