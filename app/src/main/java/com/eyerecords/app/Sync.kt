package com.eyerecords.app

import android.content.Context
import android.util.Base64
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** fatal = settings problem (wrong URL / secret): don't keep retrying until the user fixes it. */
class SyncException(message: String, val fatal: Boolean) : Exception(message)

/**
 * Automatic sync to Google Drive through your own Google Apps Script web app
 * (see google-script/Code.gs). Patients go into a Google Sheet, photos into one
 * Drive folder per patient. The phone is the "master" copy: the sync only sends
 * phone changes up, and never deletes anything in Drive unless you deleted it in the app.
 */
object Sync {
    private const val WORK = "eyerecords_sync"
    private const val WORK_PERIODIC = "eyerecords_sync_periodic"

    fun isConfigured(c: Context) = Prefs.syncUrl(c).isNotBlank() && Prefs.syncSecret(c).isNotBlank()

    private fun constraints(c: Context) = Constraints.Builder()
        .setRequiredNetworkType(if (Prefs.wifiOnly(c)) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .build()

    /** Called after every change. Waits a few seconds so several changes go up together. */
    fun request(c: Context) {
        if (!isConfigured(c)) return
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints(c))
            .setInitialDelay(5, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(c).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, req)
    }

    /** "Sync now" button. */
    fun syncNow(c: Context) {
        if (!isConfigured(c)) return
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints(c))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(c).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, req)
    }

    /** Safety net: also sync every 6 hours. */
    fun schedulePeriodic(c: Context) {
        val wm = WorkManager.getInstance(c)
        if (!isConfigured(c)) {
            wm.cancelUniqueWork(WORK_PERIODIC)
            return
        }
        val req = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS).setConstraints(constraints(c)).build()
        wm.enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun turnOff(c: Context) {
        Prefs.setSync(c, "", "")
        Prefs.setSyncError(c, "")
        val wm = WorkManager.getInstance(c)
        wm.cancelUniqueWork(WORK)
        wm.cancelUniqueWork(WORK_PERIODIC)
    }

    // ---------------------------------------------------------------- talking to the Google script

    fun call(url: String, secret: String, action: String, build: JSONObject.() -> Unit = {}): JSONObject {
        val body = JSONObject().apply {
            put("secret", secret)
            put("action", action)
            build()
        }.toString().toByteArray(Charsets.UTF_8)

        var conn = (URL(url.trim()).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            instanceFollowRedirects = false
            connectTimeout = 30_000
            readTimeout = 180_000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setFixedLengthStreamingMode(body.size)
        }
        conn.outputStream.use { it.write(body) }
        var code = conn.responseCode
        // Apps Script answers a POST with a redirect to the actual result, which must be fetched with GET.
        var hops = 0
        while (code in 300..399 && hops < 5) {
            val loc = conn.getHeaderField("Location") ?: break
            conn.disconnect()
            conn = (URL(loc).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 30_000
                readTimeout = 180_000
            }
            code = conn.responseCode
            hops++
        }
        val text = try {
            (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        } finally {
            conn.disconnect()
        }
        if (code == 404) throw SyncException("Web app URL not found. Check the URL you pasted.", fatal = true)
        if (code !in 200..299) throw IOException("Google returned error $code")
        val json = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw SyncException(
                "Unexpected reply from Google. Check the web app URL, and that the sync deployment's " +
                    "\"Who has access\" is set to Anyone.",
                fatal = true
            )
        }
        if (!json.optBoolean("ok")) {
            val err = json.optString("error", "Unknown error")
            throw SyncException(err, fatal = json.optString("code") == "AUTH")
        }
        return json
    }

    private fun call(c: Context, action: String, build: JSONObject.() -> Unit = {}) =
        call(Prefs.syncUrl(c), Prefs.syncSecret(c), action, build)

    private fun patientJson(p: Patient) = JSONObject()
        .put("id", p.id.toString()).put("name", p.name).put("hrn", p.hrn).put("age", p.age).put("sex", p.sex)
        .put("birthdate", p.birthdate).put("contact", p.contact).put("address", p.address)
        .put("diagnosis", p.diagnosis).put("notes", p.notes)
        .put("createdAt", p.createdAt).put("updatedAt", p.updatedAt)

    private fun photoJson(p: PatientPhoto) = JSONObject()
        .put("id", p.id.toString()).put("patientId", p.patientId.toString())
        .put("category", p.category).put("caption", p.caption).put("takenAt", p.takenAt)
        .put("dateLabel", SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(Date(p.takenAt)))

    // ---------------------------------------------------------------- the sync itself

    /** Sends all phone changes to Drive. Throws if something couldn't be sent. */
    fun runSync(c: Context, shouldStop: () -> Boolean) {
        val repo = Repo.get(c)
        var errors = 0
        var lastError = ""

        fun attempt(block: () -> Unit) {
            try {
                block()
            } catch (e: SyncException) {
                if (e.fatal) throw e
                errors++
                lastError = e.message ?: "Unknown error"
            }
        }

        for (pass in 1..3) {
            for (d in repo.pendingDeletes()) {
                if (shouldStop()) return
                attempt {
                    call(c, if (d.kind == "patient") "deletePatient" else "deletePhoto") { put("id", d.itemId.toString()) }
                    repo.removePendingDelete(d.rowId)
                }
            }
            for (p in repo.dirtyPatients()) {
                if (shouldStop()) return
                attempt {
                    call(c, "upsertPatient") { put("patient", patientJson(p)) }
                    repo.markPatientClean(p.id, p.updatedAt)
                }
            }
            for (ph in repo.photosToUpload()) {
                if (shouldStop()) return
                val f = repo.photoFile(ph)
                if (!f.exists()) {
                    repo.markPhotoUploaded(ph.id, "missing", ph.category, ph.caption)
                    continue
                }
                attempt {
                    val data = Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
                    val r = call(c, "uploadPhoto") {
                        put("photo", photoJson(ph))
                        put("data", data)
                    }
                    repo.markPhotoUploaded(ph.id, r.getString("fileId"), ph.category, ph.caption)
                }
            }
            for (ph in repo.photosToUpdate()) {
                if (shouldStop()) return
                attempt {
                    call(c, "updatePhoto") { put("photo", photoJson(ph)) }
                    repo.markPhotoClean(ph.id, ph.category, ph.caption)
                }
            }
            if (repo.pendingCount() == 0) break
        }
        if (errors > 0) throw SyncException(lastError, fatal = false)
    }

    /** Checks the URL and secret. Returns the number of patients already in Drive. */
    fun test(url: String, secret: String): Int = call(url, secret, "ping").optInt("patients", 0)

    /** Replaces everything on the phone with what's in Google Drive. Returns (patients, photos). */
    fun restoreFromDrive(c: Context, progress: (String) -> Unit): Pair<Int, Int> {
        val repo = Repo.get(c)
        progress("Reading records from Google Drive…")
        val r = call(c, "listAll")
        val pa = r.getJSONArray("patients")
        val patients = (0 until pa.length()).map { i ->
            val o = pa.getJSONObject(i)
            Patient(
                id = o.getString("id").toLong(), name = o.optString("name"), hrn = o.optString("hrn"),
                age = o.optString("age"), sex = o.optString("sex"), birthdate = o.optString("birthdate"),
                contact = o.optString("contact"), address = o.optString("address"),
                diagnosis = o.optString("diagnosis"), notes = o.optString("notes"),
                createdAt = o.optLong("createdAt"), updatedAt = o.optLong("updatedAt"),
            )
        }
        val pha = r.getJSONArray("photos")
        val tmpDir = File(c.filesDir, "restore_tmp")
        tmpDir.deleteRecursively()
        tmpDir.mkdirs()
        try {
            val photos = (0 until pha.length()).map { i ->
                val o = pha.getJSONObject(i)
                progress("Downloading photo ${i + 1} of ${pha.length()}…")
                val id = o.getString("id").toLong()
                val fileId = o.getString("fileId")
                val d = call(c, "downloadPhoto") { put("fileId", fileId) }
                val name = "IMG_$id.jpg"
                File(tmpDir, name).writeBytes(Base64.decode(d.getString("data"), Base64.DEFAULT))
                PatientPhoto(
                    id = id, patientId = o.getString("patientId").toLong(), fileName = name,
                    category = o.optString("category"), caption = o.optString("caption"),
                    takenAt = o.optLong("takenAt"), remoteId = fileId,
                )
            }
            progress("Saving…")
            repo.replaceAll(patients, photos, fromDrive = true)
            val photoDir = File(c.filesDir, "photos")
            photoDir.deleteRecursively()
            if (!tmpDir.renameTo(photoDir)) tmpDir.copyRecursively(photoDir, overwrite = true)
            ThumbCache.clear()
            Prefs.setSyncError(c, "")
            Prefs.setLastSync(c, System.currentTimeMillis())
            return patients.size to photos.size
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val c = applicationContext
        if (!Sync.isConfigured(c)) return@withContext Result.success()
        try {
            Sync.runSync(c) { isStopped }
            if (!isStopped) {
                Prefs.setSyncError(c, "")
                Prefs.setLastSync(c, System.currentTimeMillis())
            }
            Result.success()
        } catch (e: SyncException) {
            Prefs.setSyncError(c, e.message ?: "Sync failed")
            if (e.fatal) Result.failure() else Result.retry()
        } catch (e: Exception) {
            Prefs.setSyncError(c, "No connection to Google (${e.javaClass.simpleName}). Will retry.")
            Result.retry()
        }
    }
}
