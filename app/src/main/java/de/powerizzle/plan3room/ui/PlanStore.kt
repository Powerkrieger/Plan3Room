package de.powerizzle.plan3room.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.powerizzle.plan3room.model.Plan
import java.io.File

/** Holds the plan, an undo/redo history and persists to a JSON file. */
class PlanStore(private val file: File) {
    var plan by mutableStateOf(load())
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    private val undoStack = ArrayDeque<Plan>()
    private val redoStack = ArrayDeque<Plan>()

    private fun load(): Plan = runCatching { Plan.fromJson(file.readText()) }.getOrElse { Plan() }

    fun save() {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(plan.toJson())
            tmp.renameTo(file)
        }
    }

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
