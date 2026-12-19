package de.powerizzle.plan3room.ui

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.powerizzle.plan3room.model.Geo
import de.powerizzle.plan3room.model.Plan
import java.io.File
import java.util.UUID

data class PlanInfo(val id: String, val name: String, val modified: Long, val rooms: Int, val area: Float)

/** All saved plans: one JSON file per plan in [dir]; the open plan's id is kept in [prefs]. */
class PlanLibrary(private val dir: File, private val prefs: SharedPreferences) {
    init {
        dir.mkdirs()
    }

    private fun file(id: String) = File(dir, "$id.json")

    fun list(): List<PlanInfo> = (dir.listFiles { f -> f.extension == "json" } ?: emptyArray())
        .mapNotNull { f ->
            runCatching {
                val p = Plan.fromJson(f.readText())
                PlanInfo(f.nameWithoutExtension, p.name, f.lastModified(), p.rooms.size, p.rooms.sumOf { Geo.area(it.points).toDouble() }.toFloat())
            }.getOrNull()
        }
        .sortedByDescending { it.modified }

    fun load(id: String): Plan? = runCatching { Plan.fromJson(file(id).readText()) }.getOrNull()

    fun save(id: String, plan: Plan) {
        runCatching {
            val tmp = File(dir, "$id.json.tmp")
            tmp.writeText(plan.toJson())
            tmp.renameTo(file(id))
        }
    }

    fun create(plan: Plan): String = UUID.randomUUID().toString().also { save(it, plan) }

    fun delete(id: String) {
        file(id).delete()
    }

    var currentId: String?
        get() = prefs.getString("current_plan", null)
        set(v) = prefs.edit().putString("current_plan", v).apply()

    /** Version 0.1/0.2 kept a single plan in plan.json; move it into the library once. */
    fun migrateLegacy(legacy: File) {
        if (!legacy.exists()) return
        runCatching { Plan.fromJson(legacy.readText()) }.getOrNull()?.let { currentId = create(it) }
        legacy.delete()
    }
}

/** Holds the open plan with its undo/redo history and saves it into the [library]. */
class PlanStore(val library: PlanLibrary) {
    var currentId: String by mutableStateOf("")
        private set
    var plan by mutableStateOf(Plan())
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    /** Bumped whenever the list of plans may have changed. */
    var libraryVersion by mutableIntStateOf(0)
        private set

    private val undoStack = ArrayDeque<Plan>()
    private val redoStack = ArrayDeque<Plan>()

    init {
        val id = library.currentId?.takeIf { library.load(it) != null }
            ?: library.list().firstOrNull()?.id
            ?: library.create(Plan())
        openInternal(id)
    }

    private fun openInternal(id: String) {
        currentId = id
        plan = library.load(id) ?: Plan()
        library.currentId = id
        undoStack.clear()
        redoStack.clear()
        refreshFlags()
        libraryVersion++
    }

    fun save() {
        library.save(currentId, plan)
        libraryVersion++
    }

    fun open(id: String) {
        if (id == currentId) return
        save()
        openInternal(id)
    }

    fun newPlan(name: String) {
        save()
        openInternal(library.create(Plan(name = name)))
    }

    /** Adds a plan from an exported file and opens it. Throws if the text isn't a plan. */
    fun import(json: String) {
        val p = Plan.fromJson(json)
        save()
        openInternal(library.create(p))
    }

    fun duplicate(id: String) {
        val p = (if (id == currentId) plan else library.load(id)) ?: return
        save()
        openInternal(library.create(p.copy(name = "${p.name} (copy)")))
    }

    fun rename(id: String, name: String) {
        if (id == currentId) {
            plan = plan.copy(name = name)
            // Renaming is not an edit you'd want to undo.
            for (s in listOf(undoStack, redoStack)) s.replaceAll { it.copy(name = name) }
            save()
        } else {
            library.load(id)?.let { library.save(id, it.copy(name = name)) }
            libraryVersion++
        }
    }

    fun delete(id: String) {
        library.delete(id)
        if (id == currentId) {
            openInternal(library.list().firstOrNull()?.id ?: library.create(Plan()))
        } else {
            libraryVersion++
        }
    }

    fun json(id: String): String? = if (id == currentId) plan.toJson() else library.load(id)?.toJson()

    /** Remember the current state so the next changes can be undone in one step. */
    fun checkpoint() {
        undoStack.addLast(plan)
        if (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
        refreshFlags()
    }

    /** Change the plan. Pass record=false while a gesture is running (after [checkpoint]). */
    fun update(record: Boolean = true, f: (Plan) -> Plan) {
        val next = f(plan)
        if (next == plan) return
        if (record) checkpoint()
        plan = next
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(plan)
        plan = prev
        refreshFlags()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(plan)
        plan = next
        refreshFlags()
    }

    private fun refreshFlags() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }
}
