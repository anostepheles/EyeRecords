package com.eyerecords.app

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class WrongPasswordException : Exception("Wrong password")

/**
 * Backup file (.eyerec) = "EYEREC" + flag byte (0 = plain, 1 = password-protected)
 * [+ salt(16) + iv(16) + password check(32)] + ZIP (data.json + photos/...).
 * Password-protected backups are AES-256 encrypted, key derived from the password.
 *
 * The file is written to / read from whatever location you pick in Android's file
 * picker - choose Google Drive there to keep the backup in your Drive.
 */
object Backup {
    private val MAGIC = "EYEREC".toByteArray()
    private const val ITERATIONS = 120_000

    private fun derive(password: String, salt: ByteArray): Pair<SecretKeySpec, ByteArray> {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 512)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(bytes.copyOfRange(0, 32), "AES") to bytes.copyOfRange(32, 64)
    }

    private fun random(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }

    private fun readFully(inp: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = inp.read(buf, off, buf.size - off)
            if (n < 0) throw IOException("This is not an EyeRecords backup file.")
            off += n
        }
    }

    /** Returns (patients, photos) written. */
    fun export(context: Context, repo: Repo, uri: Uri, password: String?): Pair<Int, Int> {
        val patients = repo.patients()
        val photos = repo.allPhotos()

        val root = JSONObject()
        root.put("app", "EyeRecords")
        root.put("format", 1)
        root.put("createdAt", System.currentTimeMillis())
        val pa = JSONArray()
        for (p in patients) pa.put(patientToJson(p))
        root.put("patients", pa)
        val ph = JSONArray()
        for (p in photos) ph.put(photoToJson(p))
        root.put("photos", ph)

        var photoCount = 0
        val raw = context.contentResolver.openOutputStream(uri) ?: throw IOException("Cannot open the backup location")
        raw.use {
            val buffered = BufferedOutputStream(raw, 64 * 1024)
            buffered.write(MAGIC)
            val body: OutputStream = if (password.isNullOrEmpty()) {
                buffered.write(0)
                buffered
            } else {
                buffered.write(1)
                val salt = random(16)
                val iv = random(16)
                val (key, check) = derive(password, salt)
                buffered.write(salt)
                buffered.write(iv)
                buffered.write(check)
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(iv))
                CipherOutputStream(buffered, cipher)
            }
            ZipOutputStream(body).use { zip ->
                zip.putNextEntry(ZipEntry("data.json"))
                zip.write(root.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                for (p in photos) {
                    val f = repo.photoFile(p)
                    if (!f.exists()) continue
                    zip.putNextEntry(ZipEntry("photos/${p.fileName}"))
                    f.inputStream().use { input -> input.copyTo(zip) }
                    zip.closeEntry()
                    photoCount++
                }
            }
        }
        return patients.size to photoCount
    }

    fun isEncrypted(context: Context, uri: Uri): Boolean {
        val inp = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open the file")
        return inp.use {
            val m = ByteArray(MAGIC.size)
            readFully(it, m)
            if (!m.contentEquals(MAGIC)) throw IOException("This is not an EyeRecords backup file.")
            when (it.read()) {
                0 -> false
                1 -> true
                else -> throw IOException("This backup was made by a newer version of the app.")
            }
        }
    }

    /** Replaces everything in the app with the backup's contents. Returns (patients, photos). */
    fun restore(context: Context, repo: Repo, uri: Uri, password: String?): Pair<Int, Int> {
        val tmpDir = File(context.filesDir, "restore_tmp")
        tmpDir.deleteRecursively()
        tmpDir.mkdirs()
        try {
            var json: String? = null
            val raw = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open the file")
            raw.use {
                val inp = BufferedInputStream(raw, 64 * 1024)
                val m = ByteArray(MAGIC.size)
                readFully(inp, m)
                if (!m.contentEquals(MAGIC)) throw IOException("This is not an EyeRecords backup file.")
                val body: InputStream = when (inp.read()) {
                    0 -> inp
                    1 -> {
                        if (password.isNullOrEmpty()) throw WrongPasswordException()
                        val salt = ByteArray(16).also { b -> readFully(inp, b) }
                        val iv = ByteArray(16).also { b -> readFully(inp, b) }
                        val check = ByteArray(32).also { b -> readFully(inp, b) }
                        val (key, expected) = derive(password, salt)
                        if (!MessageDigest.isEqual(check, expected)) throw WrongPasswordException()
                        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                        cipher.init(Cipher.DECRYPT_MODE, key, IvParameterSpec(iv))
                        CipherInputStream(inp, cipher)
                    }
                    else -> throw IOException("This backup was made by a newer version of the app.")
                }
                ZipInputStream(body).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        if (e.name == "data.json") {
                            json = zip.readBytes().toString(Charsets.UTF_8)
                        } else if (e.name.startsWith("photos/") && !e.isDirectory) {
                            val name = File(e.name).name // strips any folder parts
                            File(tmpDir, name).outputStream().use { out -> zip.copyTo(out) }
                        }
                        zip.closeEntry()
                    }
                }
            }

            val data = JSONObject(json ?: throw IOException("The backup file is incomplete."))
            val pa = data.getJSONArray("patients")
            val patients = (0 until pa.length()).map { patientFromJson(pa.getJSONObject(it)) }
            val ph = data.getJSONArray("photos")
            val photos = (0 until ph.length()).map { photoFromJson(ph.getJSONObject(it)) }

            repo.replaceAll(patients, photos, fromDrive = false)
            val photoDir = File(context.filesDir, "photos")
            photoDir.deleteRecursively()
            if (!tmpDir.renameTo(photoDir)) {
                tmpDir.copyRecursively(photoDir, overwrite = true)
            }
            ThumbCache.clear()
            return patients.size to photos.size
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    private fun patientToJson(p: Patient) = JSONObject()
        .put("id", p.id).put("name", p.name).put("hrn", p.hrn).put("age", p.age).put("sex", p.sex)
        .put("birthdate", p.birthdate).put("contact", p.contact).put("address", p.address)
        .put("diagnosis", p.diagnosis).put("notes", p.notes)
        .put("createdAt", p.createdAt).put("updatedAt", p.updatedAt)

    private fun patientFromJson(o: JSONObject) = Patient(
        id = o.getLong("id"), name = o.optString("name"), hrn = o.optString("hrn"), age = o.optString("age"),
        sex = o.optString("sex"), birthdate = o.optString("birthdate"), contact = o.optString("contact"),
        address = o.optString("address"), diagnosis = o.optString("diagnosis"), notes = o.optString("notes"),
        createdAt = o.optLong("createdAt"), updatedAt = o.optLong("updatedAt"),
    )

    private fun photoToJson(p: PatientPhoto) = JSONObject()
        .put("id", p.id).put("patientId", p.patientId).put("fileName", p.fileName)
        .put("category", p.category).put("caption", p.caption).put("takenAt", p.takenAt)

    private fun photoFromJson(o: JSONObject) = PatientPhoto(
        id = o.getLong("id"), patientId = o.getLong("patientId"), fileName = o.getString("fileName"),
        category = o.optString("category"), caption = o.optString("caption"), takenAt = o.optLong("takenAt"),
    )
}
