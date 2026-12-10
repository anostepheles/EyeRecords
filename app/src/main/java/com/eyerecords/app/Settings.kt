@file:OptIn(ExperimentalMaterial3Api::class)

package com.eyerecords.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
}

@Composable
fun BackupScreen(repo: Repo, onBack: () -> Unit, onRestored: () -> Unit, onSecureChanged: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    // ---- automatic sync
    var syncOn by remember { mutableStateOf(Sync.isConfigured(ctx)) }
    var editingSync by remember { mutableStateOf(!Sync.isConfigured(ctx)) }
    var urlField by rememberSaveable { mutableStateOf(Prefs.syncUrl(ctx)) }
    var secretField by rememberSaveable { mutableStateOf(Prefs.syncSecret(ctx)) }
    var wifiOnly by remember { mutableStateOf(Prefs.wifiOnly(ctx)) }
    var lastSync by remember { mutableLongStateOf(Prefs.lastSync(ctx)) }
    var syncError by remember { mutableStateOf(Prefs.syncError(ctx)) }
    var pending by remember { mutableIntStateOf(repo.pendingCount()) }
    var offerRestore by remember { mutableIntStateOf(0) }
    var confirmDriveRestore by remember { mutableStateOf(false) }
    var confirmTurnOff by remember { mutableStateOf(false) }

    // ---- backup file
    var askPassword by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var password2 by remember { mutableStateOf("") }
    var wantEncrypt by rememberSaveable { mutableStateOf(false) }
    var restoreUri by rememberSaveable { mutableStateOf<String?>(null) }
    var restoreNeedsPassword by remember { mutableStateOf(false) }
    var restorePassword by remember { mutableStateOf("") }

    var secure by remember { mutableStateOf(Prefs.secureScreen(ctx)) }

    LaunchedEffect(Unit) {
        while (true) {
            lastSync = Prefs.lastSync(ctx)
            syncError = Prefs.syncError(ctx)
            pending = repo.pendingCount()
            delay(2000)
        }
    }

    fun connect() {
        val url = urlField.trim()
        val secret = secretField.trim()
        if (!url.startsWith("https://script.google.com/")) {
            message = "The sync URL should start with https://script.google.com/ - copy it from the " +
                "Apps Script \"Deploy\" screen (the deployment with access set to Anyone)."
            return
        }
        if (secret.isEmpty()) {
            message = "Enter the secret key you wrote in the script."
            return
        }
        busy = "Connecting to Google…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Sync.test(url, secret) } }
            busy = null
            r.onSuccess { remotePatients ->
                Prefs.setSync(ctx, url, secret)
                Prefs.setSyncError(ctx, "")
                syncOn = true
                editingSync = false
                Sync.schedulePeriodic(ctx)
                if (repo.patientCount() == 0 && remotePatients > 0) {
                    offerRestore = remotePatients
                } else {
                    Sync.syncNow(ctx)
                    message = "Connected! Every change now backs up to Google Drive automatically."
                }
            }.onFailure { message = "Couldn't connect: ${it.message}" }
        }
    }

    fun restoreFromDrive() {
        busy = "Restoring from Google Drive…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Sync.restoreFromDrive(ctx) { busy = it } } }
            busy = null
            r.onSuccess { (p, ph) ->
                onRestored()
                message = "Restored $p patients and $ph photos from Google Drive."
            }.onFailure { message = "Restore failed: ${it.message}" }
        }
    }

    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (wantEncrypt && password.isEmpty()) {
            message = "Saving was interrupted. Please try again."
            return@rememberLauncherForActivityResult
        }
        val pw = if (wantEncrypt) password else null
        busy = "Saving backup file…"
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { Backup.export(ctx, repo, uri, pw) } }
            busy = null
            password = ""
            password2 = ""
            result.onSuccess { (patients, photos) ->
                Prefs.setLastBackup(ctx, System.currentTimeMillis())
                message = "Backup file saved: $patients patients, $photos photos." +
                    if (pw != null) "\n\nKeep your password safe - the file cannot be opened without it." else ""
            }.onFailure { message = "Saving failed: ${it.message}" }
        }
    }

    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "Reading backup file…"
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { Backup.isEncrypted(ctx, uri) } }
            busy = null
            result.onSuccess { enc ->
                restorePassword = ""
                restoreNeedsPassword = enc
                restoreUri = uri.toString()
            }.onFailure { message = it.message ?: "Could not read that file." }
        }
    }

    fun startFileBackup(encrypt: Boolean) {
        wantEncrypt = encrypt
        askPassword = false
        val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
        createDoc.launch("EyeRecords-backup-$stamp.eyerec")
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Backup & settings") }, navigationIcon = { BackButton(onBack) }) },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle("Automatic Google Drive backup")

            if (syncOn && !editingSync) {
                val ok = pending == 0 && syncError.isBlank()
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = when {
                            syncError.isNotBlank() -> MaterialTheme.colorScheme.errorContainer
                            ok -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.secondaryContainer
                        }
                    ),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            when {
                                syncError.isNotBlank() -> "Problem: $syncError"
                                ok -> "✓ Everything is backed up"
                                else -> "$pending change${if (pending == 1) "" else "s"} waiting to upload…"
                            },
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            if (lastSync == 0L) "Not synced yet" else "Last synced: ${formatDateTime(lastSync)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (wifiOnly && !ok) {
                            Text("Uploads wait for Wi-Fi.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        Prefs.setSyncError(ctx, "")
                        syncError = ""
                        Sync.syncNow(ctx)
                    }, modifier = Modifier.weight(1f)) { Text("Sync now") }
                    OutlinedButton(onClick = { confirmDriveRestore = true }, modifier = Modifier.weight(1f)) {
                        Text("Restore from Drive")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Upload on Wi-Fi only", style = MaterialTheme.typography.bodyLarge)
                        Text("Saves mobile data. Photos are about 1–3 MB each.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = wifiOnly, onCheckedChange = {
                        wifiOnly = it
                        Prefs.setWifiOnly(ctx, it)
                        Sync.schedulePeriodic(ctx)
                        Sync.syncNow(ctx)
                    })
                }
                Row {
                    TextButton(onClick = { editingSync = true }) { Text("Change connection") }
                    TextButton(onClick = { confirmTurnOff = true }) { Text("Turn off", color = MaterialTheme.colorScheme.error) }
                }
            } else {
                Text(
                    "Connect the app to your EyeRecords Google script (see the setup guide). After that, " +
                        "every patient and photo backs up to your Google Drive by itself, and you can " +
                        "search the records on your computer.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = urlField, onValueChange = { urlField = it },
                    label = { Text("Sync URL (https://script.google.com/…/exec)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = secretField, onValueChange = { secretField = it },
                    label = { Text("Secret key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { connect() }, modifier = Modifier.weight(1f)) { Text("Connect") }
                    if (syncOn) {
                        OutlinedButton(onClick = {
                            urlField = Prefs.syncUrl(ctx)
                            secretField = Prefs.syncSecret(ctx)
                            editingSync = false
                        }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            SectionTitle("Backup file (optional)")
            Text(
                "Saves everything as one file, which can be password-protected. Use it for an extra copy, " +
                    "for example on a flash drive or in Drive.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { askPassword = true }, modifier = Modifier.weight(1f)) { Text("Save file") }
                OutlinedButton(onClick = { openDoc.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) { Text("Open file") }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            SectionTitle("Privacy")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Block screenshots", style = MaterialTheme.typography.bodyLarge)
                    Text("Also hides patient info in the recent-apps screen.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = secure, onCheckedChange = {
                    secure = it
                    Prefs.setSecureScreen(ctx, it)
                    onSecureChanged(it)
                })
            }
            Text(
                "Keep a screen lock on your phone and 2-Step Verification on your Google account. " +
                    "Photos taken in this app are not saved to your gallery.",
                style = MaterialTheme.typography.bodySmall,
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            SectionTitle("About")
            val versionName = remember {
                try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
            }
            Text("EyeRecords${if (versionName.isNotBlank()) " version $versionName" else ""}", style = MaterialTheme.typography.bodyLarge)
            Text("Created by RMaganMD", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(24.dp))
        }
    }

    // ---------------------------------------------------------------- dialogs

    if (offerRestore > 0) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Records found in Google Drive") },
            text = { Text("Your Google Drive already has $offerRestore patients. Restore them to this phone now?") },
            confirmButton = {
                TextButton(onClick = {
                    offerRestore = 0
                    restoreFromDrive()
                }) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = {
                    offerRestore = 0
                    Sync.syncNow(ctx)
                }) { Text("Not now") }
            },
        )
    }

    if (confirmDriveRestore) {
        AlertDialog(
            onDismissRequest = { confirmDriveRestore = false },
            title = { Text("Restore from Google Drive?") },
            text = {
                Text(
                    "Everything on this phone will be replaced with the records in Google Drive." +
                        if (pending > 0) "\n\nWarning: $pending change(s) on this phone haven't uploaded yet and will be lost." else ""
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDriveRestore = false
                    restoreFromDrive()
                }) { Text("Restore", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDriveRestore = false }) { Text("Cancel") } },
        )
    }

    if (confirmTurnOff) {
        AlertDialog(
            onDismissRequest = { confirmTurnOff = false },
            title = { Text("Turn off automatic backup?") },
            text = { Text("Records already in Google Drive stay there. New changes will only be on this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmTurnOff = false
                    Sync.turnOff(ctx)
                    syncOn = false
                    editingSync = true
                    urlField = ""
                    secretField = ""
                }) { Text("Turn off", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmTurnOff = false }) { Text("Cancel") } },
        )
    }

    if (askPassword) {
        AlertDialog(
            onDismissRequest = { askPassword = false },
            title = { Text("Protect the file with a password?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Recommended. If you forget the password, the file cannot be opened.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = password, onValueChange = { password = it },
                        label = { Text("Password") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    OutlinedTextField(
                        value = password2, onValueChange = { password2 = it },
                        label = { Text("Repeat password") }, singleLine = true,
                        isError = password2.isNotEmpty() && password2 != password,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = password.length >= 4 && password == password2, onClick = { startFileBackup(true) }) {
                    Text("Use password")
                }
            },
            dismissButton = {
                TextButton(onClick = { password = ""; password2 = ""; startFileBackup(false) }) { Text("No password") }
            },
        )
    }

    val ru = restoreUri
    if (ru != null) {
        AlertDialog(
            onDismissRequest = { restoreUri = null },
            title = { Text("Restore this backup file?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("All patients and photos currently on the phone will be replaced by the ones in the file.")
                    if (restoreNeedsPassword) {
                        OutlinedTextField(
                            value = restorePassword, onValueChange = { restorePassword = it },
                            label = { Text("File password") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !restoreNeedsPassword || restorePassword.isNotEmpty(),
                    onClick = {
                        val pw = restorePassword
                        restoreUri = null
                        busy = "Restoring…"
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching { Backup.restore(ctx, repo, Uri.parse(ru), pw) }
                            }
                            busy = null
                            restorePassword = ""
                            result.onSuccess { (patients, photos) ->
                                onRestored()
                                message = "Restored $patients patients and $photos photos." +
                                    if (Sync.isConfigured(ctx)) " They will now upload to Google Drive." else ""
                            }.onFailure {
                                message = if (it is WrongPasswordException) "Wrong password. Nothing was changed."
                                else "Restore failed: ${it.message}"
                            }
                        }
                    },
                ) { Text("Restore", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { restoreUri = null }) { Text("Cancel") } },
        )
    }

    busy?.let { BusyDialog(it) }
    message?.let { m -> MessageDialog(m) { message = null } }
}
