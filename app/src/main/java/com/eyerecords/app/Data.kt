package com.eyerecords.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.Instant
import java.time.Period
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Date
import java.util.Locale

data class Patient(
    val id: Long = 0,
    val name: String = "",
    val hrn: String = "",
    val age: String = "",
    val sex: String = "",
    val birthdate: String = "",
    val contact: String = "",
    val address: String = "",
    val diagnosis: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

data class PatientPhoto(
    val id: Long = 0,
    val patientId: Long,
    val fileName: String,
    val category: String,
    val caption: String = "",
    val takenAt: Long = System.currentTimeMillis(),
    val remoteId: String? = null, // Google Drive file id once uploaded
)

data class PendingDelete(val rowId: Long, val kind: String, val itemId: Long)

object Categories {
    val all = listOf("Chart", "Right eye (OD)", "Left eye (OS)", "Both eyes (OU)", "Other")

    fun short(c: String): String = when (c) {
        "Right eye (OD)" -> "OD"
        "Left eye (OS)" -> "OS"
        "Both eyes (OU)" -> "OU"
        else -> c
    }
}

fun formatDate(t: Long): String = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(t))
fun formatDateTime(t: Long): String = SimpleDateFormat("MMM d, yyyy  h:mm a", Locale.getDefault()).format(Date(t))

/** Birthdate "YYYY-MM-DD" -> age text, e.g. "45" or "8 mo". Null if not a valid date. */
fun computeAge(birth: String): String? = try {
    val p = Period.between(LocalDate.parse(birth.trim()), LocalDate.now())
    when {
        p.isNegative -> null
        p.years >= 1 -> "${p.years}"
        else -> "${p.months} mo"
    }
} catch (e: Exception) {
    null
}

/** Date picker works in UTC midnight; these convert to/from the phone's local day. */
fun utcMidnightOf(ms: Long): Long =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** Moves [original] to the picked day, keeping its time of day. */
fun withPickedDay(original: Long, pickedUtcMidnight: Long): Long {
    val day = Instant.ofEpochMilli(pickedUtcMidnight).atZone(ZoneOffset.UTC).toLocalDate()
    val time = Instant.ofEpochMilli(original).atZone(ZoneId.systemDefault()).toLocalTime()
    return day.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

/** Unique ids (time-based) so records from a reinstall never clash with ones already in Drive. */
fun newId(): Long = System.currentTimeMillis() * 1000 + (0..999).random()

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun lastBackup(c: Context): Long = sp(c).getLong("last_backup", 0L)
    fun setLastBackup(c: Context, t: Long) = sp(c).edit().putLong("last_backup", t).apply()
    fun secureScreen(c: Context): Boolean = sp(c).getBoolean("secure", true)
    fun setSecureScreen(c: Context, v: Boolean) = sp(c).edit().putBoolean("secure", v).apply()

    fun syncUrl(c: Context): String = sp(c).getString("sync_url", "") ?: ""
    fun syncSecret(c: Context): String = sp(c).getString("sync_secret", "") ?: ""
    fun setSync(c: Context, url: String, secret: String) =
        sp(c).edit().putString("sync_url", url).putString("sync_secret", secret).apply()
    fun wifiOnly(c: Context): Boolean = sp(c).getBoolean("wifi_only", false)
    fun setWifiOnly(c: Context, v: Boolean) = sp(c).edit().putBoolean("wifi_only", v).apply()
    fun lastSync(c: Context): Long = sp(c).getLong("last_sync", 0L)
    fun setLastSync(c: Context, t: Long) = sp(c).edit().putLong("last_sync", t).apply()
    fun syncError(c: Context): String = sp(c).getString("sync_error", "") ?: ""
    fun setSyncError(c: Context, e: String) = sp(c).edit().putString("sync_error", e).apply()
}

private class Db(context: Context) : SQLiteOpenHelper(context, "eyerecords.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE patients(id INTEGER PRIMARY KEY, name TEXT NOT NULL, hrn TEXT, " +
                "age TEXT, sex TEXT, birthdate TEXT, contact TEXT, address TEXT, diagnosis TEXT, notes TEXT, " +
                "created_at INTEGER, updated_at INTEGER, dirty INTEGER NOT NULL DEFAULT 1)"
        )
        db.execSQL(
            "CREATE TABLE photos(id INTEGER PRIMARY KEY, patient_id INTEGER NOT NULL, " +
                "file_name TEXT NOT NULL, category TEXT, caption TEXT, taken_at INTEGER, " +
                "remote_id TEXT, dirty INTEGER NOT NULL DEFAULT 1)"
        )
        db.execSQL("CREATE INDEX idx_photos_patient ON photos(patient_id)")
        createDeletes(db)
    }

    private fun createDeletes(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS pending_deletes(id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "kind TEXT NOT NULL, item_id INTEGER NOT NULL)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE patients ADD COLUMN dirty INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE photos ADD COLUMN remote_id TEXT")
            db.execSQL("ALTER TABLE photos ADD COLUMN dirty INTEGER NOT NULL DEFAULT 1")
            createDeletes(db)
        }
    }
}

private fun Cursor.str(col: String): String = getString(getColumnIndexOrThrow(col)) ?: ""
private fun Cursor.lng(col: String): Long = getLong(getColumnIndexOrThrow(col))

private fun Cursor.toPatient() = Patient(
    id = lng("id"), name = str("name"), hrn = str("hrn"), age = str("age"), sex = str("sex"),
    birthdate = str("birthdate"), contact = str("contact"), address = str("address"),
    diagnosis = str("diagnosis"), notes = str("notes"),
    createdAt = lng("created_at"), updatedAt = lng("updated_at"),
)

private fun Cursor.toPhoto(): PatientPhoto {
    val ri = getColumnIndexOrThrow("remote_id")
    return PatientPhoto(
        id = lng("id"), patientId = lng("patient_id"), fileName = str("file_name"),
        category = str("category"), caption = str("caption"), takenAt = lng("taken_at"),
        remoteId = if (isNull(ri)) null else getString(ri),
    )
}

private fun Patient.toValues() = ContentValues().apply {
    put("name", name); put("hrn", hrn); put("age", age); put("sex", sex)
    put("birthdate", birthdate); put("contact", contact); put("address", address)
    put("diagnosis", diagnosis); put("notes", notes)
    put("created_at", createdAt); put("updated_at", updatedAt)
}

private fun PatientPhoto.toValues() = ContentValues().apply {
    put("patient_id", patientId); put("file_name", fileName); put("category", category)
    put("caption", caption); put("taken_at", takenAt)
}

/**
 * All records live in the app's private storage on the phone. Every change is
 * flagged ("dirty") and the background sync sends it to Google Drive.
 */
class Repo private constructor(private val context: Context) {
    private val helper = Db(context)

    companion object {
        @Volatile private var instance: Repo? = null
        fun get(context: Context): Repo = instance ?: synchronized(this) {
            instance ?: Repo(context.applicationContext).also { instance = it }
        }
    }

    private fun changed() = Sync.request(context)

    val photoDir: File get() = File(context.filesDir, "photos").apply { mkdirs() }
    fun photoFile(p: PatientPhoto) = File(photoDir, p.fileName)
    fun newPhotoFile() = File(photoDir, "IMG_${System.currentTimeMillis()}_${(1000..9999).random()}.jpg")

    // ------------------------------------------------------------ reading

    fun patients(query: String = ""): List<Patient> {
        val db = helper.readableDatabase
        val c = if (query.isBlank()) {
            db.rawQuery("SELECT * FROM patients ORDER BY updated_at DESC", null)
        } else {
            val q = "%${query.trim()}%"
            db.rawQuery(
                "SELECT * FROM patients WHERE name LIKE ? OR hrn LIKE ? OR diagnosis LIKE ? ORDER BY updated_at DESC",
                arrayOf(q, q, q)
            )
        }
        return c.use { cur -> buildList { while (cur.moveToNext()) add(cur.toPatient()) } }
    }

    private fun count(sql: String): Int =
        helper.readableDatabase.rawQuery(sql, null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun patientCount(): Int = count("SELECT COUNT(*) FROM patients")

    fun patient(id: Long): Patient? =
        helper.readableDatabase.rawQuery("SELECT * FROM patients WHERE id=?", arrayOf(id.toString()))
            .use { if (it.moveToFirst()) it.toPatient() else null }

    fun photoCounts(): Map<Long, Int> =
        helper.readableDatabase.rawQuery("SELECT patient_id, COUNT(*) FROM photos GROUP BY patient_id", null)
            .use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getInt(1)) } }

    private fun photoQuery(sql: String, args: Array<String>? = null): List<PatientPhoto> =
        helper.readableDatabase.rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(c.toPhoto()) } }

    fun photos(patientId: Long) =
        photoQuery("SELECT * FROM photos WHERE patient_id=? ORDER BY taken_at DESC", arrayOf(patientId.toString()))

    fun allPhotos() = photoQuery("SELECT * FROM photos")

    fun photo(id: Long): PatientPhoto? =
        photoQuery("SELECT * FROM photos WHERE id=?", arrayOf(id.toString())).firstOrNull()

    // ------------------------------------------------------------ user changes (trigger sync)

    fun savePatient(p: Patient): Long {
        val db = helper.writableDatabase
        val values = p.copy(updatedAt = System.currentTimeMillis()).toValues()
        values.put("dirty", 1)
        val id = if (p.id == 0L) {
            val newOne = newId()
            values.put("id", newOne)
            db.insertOrThrow("patients", null, values)
            newOne
        } else {
            db.update("patients", values, "id=?", arrayOf(p.id.toString()))
            p.id
        }
        changed()
        return id
    }

    fun deletePatient(id: Long) {
        photos(id).forEach { photoFile(it).delete() }
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("photos", "patient_id=?", arrayOf(id.toString()))
            db.delete("patients", "id=?", arrayOf(id.toString()))
            db.insert("pending_deletes", null, ContentValues().apply { put("kind", "patient"); put("item_id", id) })
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    fun addPhoto(p: PatientPhoto): Long {
        val db = helper.writableDatabase
        val id = newId()
        val values = p.toValues()
        values.put("id", id)
        values.put("dirty", 1)
        db.insertOrThrow("photos", null, values)
        val touch = ContentValues().apply { put("updated_at", System.currentTimeMillis()) }
        db.update("patients", touch, "id=?", arrayOf(p.patientId.toString()))
        changed()
        return id
    }

    fun updatePhoto(p: PatientPhoto) {
        val values = ContentValues().apply {
            put("category", p.category); put("caption", p.caption); put("taken_at", p.takenAt); put("dirty", 1)
        }
        helper.writableDatabase.update("photos", values, "id=?", arrayOf(p.id.toString()))
        changed()
    }

    fun deletePhoto(p: PatientPhoto) {
        photoFile(p).delete()
        val db = helper.writableDatabase
        db.delete("photos", "id=?", arrayOf(p.id.toString()))
        db.insert("pending_deletes", null, ContentValues().apply { put("kind", "photo"); put("item_id", p.id) })
        changed()
    }

    // ------------------------------------------------------------ used by the sync (no new sync trigger)

    fun dirtyPatients(): List<Patient> =
        helper.readableDatabase.rawQuery("SELECT * FROM patients WHERE dirty=1", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.toPatient()) } }

    /** Only marks clean if the patient wasn't edited again while uploading. */
    fun markPatientClean(id: Long, updatedAt: Long) {
        val v = ContentValues().apply { put("dirty", 0) }
        helper.writableDatabase.update("patients", v, "id=? AND updated_at=?", arrayOf(id.toString(), updatedAt.toString()))
    }

    fun photosToUpload() = photoQuery("SELECT * FROM photos WHERE remote_id IS NULL ORDER BY taken_at")
    fun photosToUpdate() = photoQuery("SELECT * FROM photos WHERE remote_id IS NOT NULL AND dirty=1")

    fun markPhotoUploaded(id: Long, remoteId: String, sent: PatientPhoto) {
        val db = helper.writableDatabase
        db.update("photos", ContentValues().apply { put("remote_id", remoteId) }, "id=?", arrayOf(id.toString()))
        markPhotoClean(id, sent)
    }

    /** Only marks clean if the photo wasn't edited again while uploading. */
    fun markPhotoClean(id: Long, sent: PatientPhoto) {
        helper.writableDatabase.update(
            "photos", ContentValues().apply { put("dirty", 0) },
            "id=? AND category=? AND caption=? AND taken_at=?",
            arrayOf(id.toString(), sent.category, sent.caption, sent.takenAt.toString())
        )
    }

    fun pendingDeletes(): List<PendingDelete> =
        helper.readableDatabase.rawQuery("SELECT * FROM pending_deletes ORDER BY id", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(PendingDelete(c.getLong(c.getColumnIndexOrThrow("id")), c.getString(c.getColumnIndexOrThrow("kind")), c.getLong(c.getColumnIndexOrThrow("item_id"))))
                }
            }
        }

    fun removePendingDelete(rowId: Long) {
        helper.writableDatabase.delete("pending_deletes", "id=?", arrayOf(rowId.toString()))
    }

    /** Number of changes not yet sent to Google Drive. */
    fun pendingCount(): Int =
        count("SELECT COUNT(*) FROM patients WHERE dirty=1") +
            count("SELECT COUNT(*) FROM photos WHERE remote_id IS NULL OR dirty=1") +
            count("SELECT COUNT(*) FROM pending_deletes")

    /**
     * Restore: wipes the database and loads records.
     * fromDrive = true: records came from Google Drive, so they're already synced.
     * fromDrive = false: from a backup file, so everything is queued to sync.
     */
    fun replaceAll(patients: List<Patient>, photos: List<PatientPhoto>, fromDrive: Boolean) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("photos", null, null)
            db.delete("patients", null, null)
            db.delete("pending_deletes", null, null)
            for (p in patients) {
                val v = p.toValues()
                v.put("id", p.id)
                v.put("dirty", if (fromDrive) 0 else 1)
                db.insertOrThrow("patients", null, v)
            }
            for (ph in photos) {
                val v = ph.toValues()
                v.put("id", ph.id)
                v.put("dirty", if (fromDrive) 0 else 1)
                if (fromDrive && ph.remoteId != null) v.put("remote_id", ph.remoteId) else v.putNull("remote_id")
                db.insertOrThrow("photos", null, v)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (!fromDrive) changed()
    }
}
