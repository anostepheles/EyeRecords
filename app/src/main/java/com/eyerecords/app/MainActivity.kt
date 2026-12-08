package com.eyerecords.app

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applySecure(Prefs.secureScreen(this))
        val repo = Repo.get(this)
        Sync.schedulePeriodic(this)
        Sync.request(this)
        setContent {
            EyeRecordsTheme {
                App(repo = repo, onSecureChanged = { applySecure(it) })
            }
        }
    }

    /** Blocks screenshots and hides the app preview in the recent-apps screen. */
    private fun applySecure(on: Boolean) {
        if (on) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}

@Composable
fun EyeRecordsTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme(primary = Color(0xFF00796B), secondary = Color(0xFF4A6360))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/**
 * Simple screen stack stored as text ("list|patient:3|photo:12") so it survives
 * the app being closed by Android while the camera is open.
 */
@Composable
fun App(repo: Repo, onSecureChanged: (Boolean) -> Unit) {
    var stackStr by rememberSaveable { mutableStateOf("list") }
    var version by remember { mutableIntStateOf(0) }
    val stack = stackStr.split("|")
    val top = stack.last()

    fun push(s: String) { stackStr = "$stackStr|$s" }
    fun pop() { if (stack.size > 1) stackStr = stack.dropLast(1).joinToString("|") }
    fun replaceTop(s: String) { stackStr = (stack.dropLast(1) + s).joinToString("|") }
    val bump: () -> Unit = { version++ }

    BackHandler(enabled = stack.size > 1) { pop() }

    val kind = top.substringBefore(":")
    val arg = top.substringAfter(":", "0").toLongOrNull() ?: 0L

    key(top) {
        when (kind) {
            "patient" -> PatientDetailScreen(
                repo = repo, patientId = arg, version = version, bump = bump,
                onEdit = { push("edit:$arg") },
                onOpenPhoto = { push("photo:$it") },
                onBack = { pop() },
            )
            "edit" -> PatientEditScreen(
                repo = repo, patientId = arg,
                onSaved = { id, isNew ->
                    bump()
                    if (isNew) replaceTop("patient:$id") else pop()
                },
                onBack = { pop() },
                onDeleted = { bump(); stackStr = "list" },
            )
            "photo" -> PhotoViewerScreen(
                repo = repo, photoId = arg, version = version, bump = bump, onBack = { pop() },
            )
            "backup" -> BackupScreen(
                repo = repo, onBack = { pop() }, onRestored = bump, onSecureChanged = onSecureChanged,
            )
            else -> PatientListScreen(
                repo = repo, version = version,
                onOpen = { push("patient:$it") },
                onAdd = { push("edit:0") },
                onBackup = { push("backup") },
            )
        }
    }
}
