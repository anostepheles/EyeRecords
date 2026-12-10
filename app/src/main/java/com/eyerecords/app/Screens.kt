@file:OptIn(ExperimentalMaterial3Api::class)

package com.eyerecords.app

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------- shared pieces

@Composable
fun FileImage(file: File, reqSize: Int, modifier: Modifier, contentScale: ContentScale) {
    val cacheKey = "${file.absolutePath}@$reqSize"
    val bmp by produceState<Bitmap?>(initialValue = ThumbCache.get(cacheKey), cacheKey) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                ImageUtils.loadScaled(file, reqSize)?.also { ThumbCache.put(cacheKey, it) }
            }
        }
    }
    val b = bmp
    if (b != null) {
        val img = remember(b) { b.asImageBitmap() }
        Image(bitmap = img, contentDescription = null, modifier = modifier, contentScale = contentScale)
    } else {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
    }
}

@Composable
internal fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
}

data class PhotoInfo(
    val category: String,
    val caption: String,
    val takenAt: Long,
    val useOwnDates: Boolean,
    val takeAnother: Boolean,
)

/** Calendar picker. Gives back the chosen day as UTC midnight (use withPickedDay). */
@Composable
fun PickDateDialog(initial: Long, onDismiss: () -> Unit, onPicked: (Long) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = utcMidnightOf(initial))
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let(onPicked)
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DatePicker(state = state)
    }
}

/** "Consult date  Dec 8, 2026  [Change]" */
@Composable
fun DateRow(label: String, value: Long, enabled: Boolean = true, onChange: (Long) -> Unit) {
    var show by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(
                formatDate(value),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.outline,
            )
        }
        OutlinedButton(onClick = { show = true }, enabled = enabled) { Text("Change") }
    }
    if (show) PickDateDialog(value, onDismiss = { show = false }) { picked -> onChange(withPickedDay(value, picked)) }
}

/** Birthdate stored as "YYYY-MM-DD". Opens in typing mode (e.g. 03/14/1962); the calendar icon switches to a calendar. */
@Composable
fun BirthdateRow(value: String, onChange: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    val parsed = remember(value) {
        try { LocalDate.parse(value.trim()) } catch (e: Exception) { null }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Birthdate", style = MaterialTheme.typography.labelMedium)
            Text(
                when {
                    parsed != null -> parsed.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()))
                    value.isNotBlank() -> value
                    else -> "Not set"
                },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (parsed == null && value.isBlank()) MaterialTheme.colorScheme.outline else Color.Unspecified,
            )
        }
        if (value.isNotBlank()) TextButton(onClick = { onChange("") }) { Text("Clear") }
        OutlinedButton(onClick = { show = true }) { Text(if (value.isBlank()) "Set" else "Change") }
    }
    if (show) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = parsed?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
            initialDisplayMode = DisplayMode.Input,
        )
        DatePickerDialog(
            onDismissRequest = { show = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        onChange(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString())
                    }
                    show = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { show = false }) { Text("Cancel") } },
        ) {
            DatePicker(state = state, title = { Text("Birthdate", modifier = Modifier.padding(start = 24.dp, top = 16.dp)) })
        }
    }
}

@Composable
fun PhotoInfoDialog(
    title: String,
    initialCategory: String,
    initialCaption: String,
    initialDate: Long,
    showTakeAnother: Boolean,
    showUseOwnDates: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (PhotoInfo) -> Unit,
) {
    var cat by remember { mutableStateOf(initialCategory) }
    var cap by remember { mutableStateOf(initialCaption) }
    var date by remember { mutableStateOf(initialDate) }
    var ownDates by remember { mutableStateOf(showUseOwnDates) }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DateRow("Consult date", date, enabled = !ownDates) { date = it }
                if (showUseOwnDates) {
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = ownDates, onClick = { ownDates = !ownDates }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = ownDates, onCheckedChange = { ownDates = it })
                        Text("Use each photo's own date", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Categories.all.forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = cat == c, onClick = { cat = c }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = cat == c, onClick = { cat = c })
                        Text(c)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cap, onValueChange = { cap = it },
                    label = { Text("Note (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Row {
                if (showTakeAnother) {
                    TextButton(onClick = { onSave(PhotoInfo(cat, cap.trim(), date, false, true)) }) { Text("Save + next") }
                }
                TextButton(onClick = { onSave(PhotoInfo(cat, cap.trim(), date, ownDates, false)) }) { Text("Save") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun BusyDialog(text: String) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        confirmButton = {},
        title = { Text(text) },
        text = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        },
    )
}

@Composable
internal fun MessageDialog(text: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        text = { Text(text) },
    )
}

// ---------------------------------------------------------------- patient list

@Composable
fun PatientListScreen(
    repo: Repo,
    version: Int,
    onOpen: (Long) -> Unit,
    onAdd: () -> Unit,
    onBackup: () -> Unit,
) {
    val ctx = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val patients = remember(version, query) { repo.patients(query) }
    val counts = remember(version) { repo.photoCounts() }
    val total = remember(version) { repo.patientCount() }
    var syncOn by remember { mutableStateOf(Sync.isConfigured(ctx)) }
    var syncError by remember { mutableStateOf(Prefs.syncError(ctx)) }
    LaunchedEffect(version) {
        while (true) {
            syncOn = Sync.isConfigured(ctx)
            syncError = Prefs.syncError(ctx)
            delay(3000)
        }
    }
    val bannerText = when {
        !syncOn && total > 0 -> "Automatic Google Drive backup is off"
        syncOn && syncError.isNotBlank() -> "Backup problem: $syncError"
        else -> null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("EyeRecords") },
                actions = {
                    IconButton(onClick = onBackup) { Icon(Icons.Filled.Settings, contentDescription = "Backup and settings") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New patient") },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search name, HRN or diagnosis") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    { IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear") } }
                } else null,
                singleLine = true,
            )
            if (bannerText != null) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (syncOn) MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.tertiaryContainer
                    ),
                ) {
                    Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(bannerText, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                        TextButton(onClick = onBackup) { Text(if (syncOn) "View" else "Set up") }
                    }
                }
            }
            if (patients.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (query.isBlank()) "No patients yet.\nTap \"New patient\" to add one." else "No matching patients.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(patients, key = { it.id }) { p ->
                        Card(onClick = { onOpen(p.id) }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text(p.name, style = MaterialTheme.typography.titleMedium)
                                val line = listOfNotNull(
                                    p.hrn.takeIf { it.isNotBlank() }?.let { "HRN $it" },
                                    p.age.takeIf { it.isNotBlank() }?.let { "Age $it" },
                                    p.sex.takeIf { it.isNotBlank() },
                                ).joinToString("  •  ")
                                if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodyMedium)
                                if (p.diagnosis.isNotBlank()) {
                                    Text(p.diagnosis, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                }
                                val n = counts[p.id] ?: 0
                                Text(
                                    "$n photo${if (n == 1) "" else "s"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- add / edit patient

@Composable
private fun Field(
    label: String,
    value: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    singleLine: Boolean = true,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(capitalization = capitalization, keyboardType = keyboardType),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun PatientEditScreen(
    repo: Repo,
    patientId: Long,
    onSaved: (id: Long, isNew: Boolean) -> Unit,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
) {
    val existing = remember(patientId) { if (patientId == 0L) null else repo.patient(patientId) }
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var hrn by rememberSaveable { mutableStateOf(existing?.hrn ?: "") }
    var age by rememberSaveable { mutableStateOf(existing?.age ?: "") }
    var sex by rememberSaveable { mutableStateOf(existing?.sex ?: "") }
    var birthdate by rememberSaveable { mutableStateOf(existing?.birthdate ?: "") }
    var contact by rememberSaveable { mutableStateOf(existing?.contact ?: "") }
    var address by rememberSaveable { mutableStateOf(existing?.address ?: "") }
    var diagnosis by rememberSaveable { mutableStateOf(existing?.diagnosis ?: "") }
    var notes by rememberSaveable { mutableStateOf(existing?.notes ?: "") }
    var firstSeen by rememberSaveable { mutableStateOf(existing?.createdAt ?: System.currentTimeMillis()) }
    var nameError by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun save() {
        if (name.isBlank()) {
            nameError = true
            return
        }
        val now = System.currentTimeMillis()
        val id = repo.savePatient(
            Patient(
                id = patientId, name = name.trim(), hrn = hrn.trim(), age = age.trim(), sex = sex,
                birthdate = birthdate.trim(), contact = contact.trim(), address = address.trim(),
                diagnosis = diagnosis.trim(), notes = notes.trim(),
                createdAt = firstSeen, updatedAt = now,
            )
        )
        onSaved(id, existing == null)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "New patient" else "Edit patient") },
                navigationIcon = { BackButton(onBack) },
                actions = { TextButton(onClick = { save() }) { Text("Save") } },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it; nameError = false },
                label = { Text("Full name *") },
                isError = nameError,
                supportingText = if (nameError) {
                    { Text("Name is required") }
                } else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
            Field("Hospital record number (HRN)", hrn, capitalization = KeyboardCapitalization.Characters) { hrn = it }
            BirthdateRow(birthdate) { v ->
                birthdate = v
                computeAge(v)?.let { a -> age = a }
            }
            OutlinedTextField(
                value = age, onValueChange = { age = it },
                label = { Text("Age") },
                supportingText = { Text("Fills in from the birthdate, or type it (e.g. 45 or 8 mo)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Sex", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Male", "Female").forEach { s ->
                    FilterChip(selected = sex == s, onClick = { sex = if (sex == s) "" else s }, label = { Text(s) })
                }
            }
            Field("Contact number", contact, keyboardType = KeyboardType.Phone) { contact = it }
            Field("Address", address, capitalization = KeyboardCapitalization.Words) { address = it }
            Field("Diagnosis", diagnosis, singleLine = false) { diagnosis = it }
            DateRow("First seen", firstSeen) { firstSeen = it }
            OutlinedTextField(
                value = notes, onValueChange = { notes = it },
                label = { Text("Notes / history") },
                minLines = 4,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
            if (existing != null) {
                OutlinedButton(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete patient") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete patient?") },
            text = { Text("This permanently deletes ${existing?.name ?: "this patient"} and all their photos from this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    repo.deletePatient(patientId)
                    onDeleted()
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

// ---------------------------------------------------------------- patient details + photos

@Composable
private fun InfoRow(label: String, value: String) {
    if (value.isBlank()) return
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(label, modifier = Modifier.width(96.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun PatientDetailScreen(
    repo: Repo,
    patientId: Long,
    version: Int,
    bump: () -> Unit,
    onEdit: () -> Unit,
    onOpenPhoto: (Long) -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val patient = remember(version, patientId) { repo.patient(patientId) }
    val photos = remember(version, patientId) { repo.photos(patientId) }
    var filter by rememberSaveable { mutableStateOf("All") }
    var pending by rememberSaveable { mutableStateOf("") } // image uris waiting for a category, one per line
    var pendingFromCamera by rememberSaveable { mutableStateOf(false) }
    var pendingDate by rememberSaveable { mutableStateOf(0L) }
    var cameraDay by rememberSaveable { mutableStateOf(0L) } // day chosen for a "Save + next" series
    var movingDay by remember { mutableStateOf<List<PatientPhoto>?>(null) }
    var lastCategory by rememberSaveable { mutableStateOf(Categories.all[0]) }
    var saving by remember { mutableStateOf(false) }

    val captureFile = remember { File(File(ctx.filesDir, "capture").apply { mkdirs() }, "capture.jpg") }
    val captureUri = remember { FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", captureFile) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) {
            val now = System.currentTimeMillis()
            pendingDate = if (cameraDay != 0L) withPickedDay(now, utcMidnightOf(cameraDay)) else now
            pendingFromCamera = true
            pending = captureUri.toString()
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        if (uris.isNotEmpty()) {
            pendingDate = ImageUtils.photoDate(ctx, uris.first()) ?: System.currentTimeMillis()
            pendingFromCamera = false
            pending = uris.joinToString("\n") { it.toString() }
        }
    }

    fun openCamera() {
        try {
            camera.launch(captureUri)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, "No camera app found", Toast.LENGTH_LONG).show()
        }
    }

    if (patient == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val shown = if (filter == "All") photos else photos.filter { it.category == filter }
    val dayFormat = remember { SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault()) }
    val groups = shown.groupBy { dayFormat.format(Date(it.takenAt)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(patient.name, maxLines = 1) },
                navigationIcon = { BackButton(onBack) },
                actions = { IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Edit patient") } },
            )
        },
    ) { pad ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(110.dp),
            modifier = Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        InfoRow("HRN", patient.hrn)
                        InfoRow("Age", patient.age)
                        InfoRow("Sex", patient.sex)
                        InfoRow("Birthdate", patient.birthdate)
                        InfoRow("Contact", patient.contact)
                        InfoRow("Address", patient.address)
                        InfoRow("Diagnosis", patient.diagnosis)
                        InfoRow("Notes", patient.notes)
                        Text(
                            "First seen ${formatDate(patient.createdAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { openCamera() }, modifier = Modifier.weight(1f)) { Text("Take photo") }
                    OutlinedButton(
                        onClick = {
                            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("From gallery") }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf("All") + Categories.all).forEach { c ->
                        val n = if (c == "All") photos.size else photos.count { it.category == c }
                        FilterChip(selected = filter == c, onClick = { filter = c }, label = { Text("$c ($n)") })
                    }
                }
            }
            if (shown.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "No photos yet. Take a photo of the chart or the patient's eye.",
                        modifier = Modifier.padding(vertical = 24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            groups.forEach { (day, list) ->
                item(span = { GridItemSpan(maxLineSpan) }, key = "day_$day") {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(day, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            // all photos of this day, whatever the filter
                            movingDay = photos.filter { dayFormat.format(Date(it.takenAt)) == day }
                        }) { Text("Change date") }
                    }
                }
                items(list, key = { it.id }) { ph ->
                    Box(
                        Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp)).clickable { onOpenPhoto(ph.id) }
                    ) {
                        FileImage(repo.photoFile(ph), 360, Modifier.fillMaxSize(), ContentScale.Crop)
                        Text(
                            Categories.short(ph.category),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(topEnd = 6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }

    if (pending.isNotEmpty()) {
        val uris = pending.split("\n")
        PhotoInfoDialog(
            title = if (uris.size > 1) "Save ${uris.size} photos as" else "Save photo as",
            initialCategory = lastCategory,
            initialCaption = "",
            initialDate = if (pendingDate != 0L) pendingDate else System.currentTimeMillis(),
            showTakeAnother = pendingFromCamera,
            showUseOwnDates = !pendingFromCamera && uris.size > 1,
            onDismiss = { pending = ""; cameraDay = 0L; captureFile.delete() },
            onSave = { info ->
                val cat = info.category
                val cap = info.caption
                val again = info.takeAnother
                lastCategory = cat
                cameraDay = if (again) info.takenAt else 0L
                pending = ""
                saving = true
                scope.launch {
                    val failed = withContext(Dispatchers.IO) {
                        var f = 0
                        for (u in uris) {
                            try {
                                val dest = repo.newPhotoFile()
                                val uri = Uri.parse(u)
                                val takenAt = if (info.useOwnDates) ImageUtils.photoDate(ctx, uri) ?: info.takenAt else info.takenAt
                                ImageUtils.importImage(ctx, uri, dest)
                                repo.addPhoto(
                                    PatientPhoto(patientId = patientId, fileName = dest.name, category = cat, caption = cap, takenAt = takenAt)
                                )
                            } catch (e: Exception) {
                                f++
                            }
                        }
                        captureFile.delete()
                        f
                    }
                    saving = false
                    bump()
                    if (failed > 0) Toast.makeText(ctx, "$failed photo(s) could not be saved", Toast.LENGTH_LONG).show()
                    if (again) openCamera()
                }
            },
        )
    }
    if (saving) BusyDialog("Saving photo…")

    movingDay?.let { list ->
        if (list.isNotEmpty()) {
            PickDateDialog(list.first().takenAt, onDismiss = { movingDay = null }) { picked ->
                list.forEach { ph -> repo.updatePhoto(ph.copy(takenAt = withPickedDay(ph.takenAt, picked))) }
                bump()
                Toast.makeText(ctx, "Moved ${list.size} photo(s) to ${formatDate(withPickedDay(list.first().takenAt, picked))}", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

// ---------------------------------------------------------------- full-screen photo (swipe between photos)

/** One photo that can be pinch-zoomed. One-finger swipes are left for the pager unless zoomed in. */
@Composable
private fun ZoomablePhoto(file: File, isCurrent: Boolean, onZoomChange: (Boolean) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(isCurrent) {
        if (!isCurrent) {
            scale = 1f
            offset = Offset.Zero
        }
    }
    LaunchedEffect(scale > 1f, isCurrent) { if (isCurrent) onZoomChange(scale > 1f) }

    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers >= 2 || scale > 1f) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 8f)
                            offset = if (scale == 1f) Offset.Zero else offset + event.calculatePan()
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    scale = if (scale > 1f) 1f else 3f
                    offset = Offset.Zero
                })
            },
    ) {
        FileImage(
            file, 2400,
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
            ContentScale.Fit,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotoViewerScreen(repo: Repo, photoId: Long, version: Int, bump: () -> Unit, onBack: () -> Unit) {
    val start = remember(photoId) { repo.photo(photoId) }
    if (start == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val photos = remember(version, start.patientId) { repo.photos(start.patientId) }
    if (photos.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val initialPage = remember { photos.indexOfFirst { it.id == photoId }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = initialPage) { photos.size }
    var zoomed by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var focusId by remember { mutableStateOf(photoId) }

    val pageIndex = pager.currentPage.coerceIn(0, photos.size - 1)
    val current = photos[pageIndex]

    LaunchedEffect(pageIndex) {
        zoomed = false
        focusId = photos[pageIndex].id
    }
    // after a date change re-orders the photos, stay on the same photo
    LaunchedEffect(photos) {
        val i = photos.indexOfFirst { it.id == focusId }
        if (i >= 0 && i != pager.currentPage) pager.scrollToPage(i)
    }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(current.category)
                        Text("${pageIndex + 1} of ${photos.size}", style = MaterialTheme.typography.labelSmall)
                    }
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    IconButton(onClick = { editing = true }) { Icon(Icons.Filled.Edit, contentDescription = "Edit") }
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                userScrollEnabled = !zoomed,
                beyondViewportPageCount = 1,
                key = { photos[it].id },
            ) { page ->
                ZoomablePhoto(
                    repo.photoFile(photos[page]),
                    isCurrent = page == pager.currentPage,
                    onZoomChange = { zoomed = it },
                )
            }
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(formatDateTime(current.takenAt), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                if (current.caption.isNotBlank()) {
                    Text(current.caption, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                }
                Text(
                    "Swipe for next/previous • pinch or double-tap to zoom",
                    color = Color.Gray,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }

    if (editing) {
        PhotoInfoDialog(
            title = "Edit photo",
            initialCategory = current.category,
            initialCaption = current.caption,
            initialDate = current.takenAt,
            showTakeAnother = false,
            onDismiss = { editing = false },
            onSave = { info ->
                focusId = current.id
                repo.updatePhoto(current.copy(category = info.category, caption = info.caption, takenAt = info.takenAt))
                editing = false
                bump()
            },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete photo?") },
            text = { Text("This photo will be permanently removed from this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    val wasLast = photos.size <= 1
                    focusId = photos.getOrNull(pageIndex + 1)?.id ?: photos.getOrNull(pageIndex - 1)?.id ?: 0L
                    repo.deletePhoto(current)
                    bump()
                    if (wasLast) onBack()
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
