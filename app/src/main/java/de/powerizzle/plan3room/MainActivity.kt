package de.powerizzle.plan3room

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import de.powerizzle.plan3room.ui.PlanLibrary
import de.powerizzle.plan3room.ui.PlanScreen
import de.powerizzle.plan3room.ui.PlanStore
import kotlinx.coroutines.delay
import java.io.File

class MainActivity : ComponentActivity() {
    private lateinit var store: PlanStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val library = PlanLibrary(File(filesDir, "plans"), getSharedPreferences("plan3room", MODE_PRIVATE))
        library.migrateLegacy(File(filesDir, "plan.json"))
        store = PlanStore(library)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                // Autosave shortly after the plan stops changing.
                LaunchedEffect(store.plan) {
                    delay(500)
                    store.save()
                }
                PlanScreen(store)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        store.save()
    }
}
