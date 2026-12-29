package com.cocktailcraft.android.util

import android.content.Context
import android.net.Uri
import com.cocktailcraft.android.domain.model.BarBackup
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.net.URI
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FilePersistenceHelper @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val archiveCodec = BackupArchiveCodec()

    /**
     * Copies an image from a system Uri to the app's internal storage on Dispatchers.IO.
     * Returns the local Uri of the saved file.
     */
    suspend fun saveImageToInternalStorage(uri: Uri): Uri? = withContext(Dispatchers.IO) {
        val inputStream = context.contentResolver.openInputStream(uri) ?: return@withContext null
        val fileName = "recipe_${UUID.randomUUID()}.jpg"
        val imagesDir = File(context.filesDir, IMAGES_DIR_NAME)

        if (!imagesDir.exists()) {
            imagesDir.mkdirs()
        }

        val file = File(imagesDir, fileName)
        inputStream.use { input ->
            FileOutputStream(file).use { output ->
                input.copyTo(output)
            }
        }

        Uri.fromFile(file)
    }

    suspend fun exportBackupToUri(backup: BarBackup, uri: Uri) = withContext(Dispatchers.IO) {
        val outputStream = context.contentResolver.openOutputStream(uri)
            ?: error("Unable to open output stream for backup destination.")
        outputStream.use { stream ->
            archiveCodec.exportBackupZip(backup, stream)
        }
    }

    suspend fun importBackupFromUri(uri: Uri): BarBackup = withContext(Dispatchers.IO) {
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: error("Unable to open input stream for backup file.")
        val imagesDir = File(context.filesDir, IMAGES_DIR_NAME)
        inputStream.use { stream ->
            archiveCodec.importBackupZip(stream, imagesDir)
        }
    }

    companion object {
        private const val IMAGES_DIR_NAME = "images"
    }
}

/**
 * Pure JVM codec for ZIP and legacy JSON bar backups so it can be unit-tested without Android dependencies.
 */
internal class BackupArchiveCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    fun exportBackupZip(backup: BarBackup, outputStream: OutputStream) {
        val jsonString = json.encodeToString(backup)
        val zipOut = ZipOutputStream(BufferedOutputStream(outputStream))

        // 1. Write backup.json entry
        zipOut.putNextEntry(ZipEntry(BACKUP_JSON_ENTRY))
        zipOut.write(jsonString.toByteArray(Charsets.UTF_8))
        zipOut.closeEntry()

        // 2. Collect only local image files actively referenced by recipes or bottles
        val referencedFiles = linkedMapOf<String, File>()
        val referencedUris = buildList {
            backup.recipes.forEach { it.imageUri?.let(::add) }
            backup.bottles.forEach { it.imageUri?.let(::add) }
        }
        for (uriStr in referencedUris) {
            val file = resolveLocalFile(uriStr)
            if (file != null && file.exists() && file.isFile) {
                referencedFiles.putIfAbsent(file.name, file)
            }
        }

        // 3. Write each referenced image into images/
        for (entry in referencedFiles) {
            try {
                zipOut.putNextEntry(ZipEntry("$IMAGES_PREFIX${entry.key}"))
                entry.value.inputStream().use { input ->
                    input.copyTo(zipOut)
                }
                zipOut.closeEntry()
            } catch (_: Exception) {
                // Skip unreadable image files without failing the entire backup
            }
        }

        zipOut.finish()
        zipOut.flush()
    }

    fun importBackupZip(inputStream: InputStream, imagesDir: File): BarBackup {
        val pushbackStream = PushbackInputStream(BufferedInputStream(inputStream), ZIP_HEADER_SIZE)
        val header = ByteArray(ZIP_HEADER_SIZE)
        val bytesRead = pushbackStream.read(header)
        if (bytesRead > 0) {
            pushbackStream.unread(header, 0, bytesRead)
        }

        val isZip = (bytesRead == ZIP_HEADER_SIZE) &&
            (header[0] == 0x50.toByte()) && // 'P'
            (header[1] == 0x4B.toByte()) && // 'K'
            (header[2] == 0x03.toByte()) &&
            (header[3] == 0x04.toByte())

        if (!isZip) {
            // Fallback for legacy plain JSON backups
            val jsonString = pushbackStream.bufferedReader(Charsets.UTF_8).readText()
            return json.decodeFromString<BarBackup>(jsonString)
        }

        if (!imagesDir.exists()) {
            imagesDir.mkdirs()
        }
        val canonicalImagesDir = imagesDir.canonicalFile

        var backupJsonString: String? = null
        ZipInputStream(pushbackStream).use { zipIn ->
            var entry: ZipEntry? = zipIn.nextEntry
            while (entry != null) {
                val name = entry.name
                if (name == BACKUP_JSON_ENTRY || name.endsWith("/$BACKUP_JSON_ENTRY")) {
                    backupJsonString = zipIn.readBytes().toString(Charsets.UTF_8)
                } else if (name.startsWith(IMAGES_PREFIX) && !entry.isDirectory) {
                    val fileName = File(name).name
                    if (fileName.isNotBlank() && fileName != "." && fileName != "..") {
                        val targetFile = File(imagesDir, fileName)
                        if (targetFile.canonicalFile.parentFile == canonicalImagesDir) {
                            FileOutputStream(targetFile).use { out ->
                                zipIn.copyTo(out)
                            }
                        }
                    }
                }
                zipIn.closeEntry()
                entry = zipIn.nextEntry
            }
        }

        val jsonPayload = backupJsonString
            ?: error("Invalid backup archive: $BACKUP_JSON_ENTRY missing.")

        val rawBackup = json.decodeFromString<BarBackup>(jsonPayload)

        val updatedRecipes = rawBackup.recipes.map { recipe ->
            val remappedUri = remapExtractedImageUri(recipe.imageUri, imagesDir)
            if (remappedUri != recipe.imageUri) recipe.copy(imageUri = remappedUri) else recipe
        }

        val updatedBottles = rawBackup.bottles.map { bottle ->
            val remappedUri = remapExtractedImageUri(bottle.imageUri, imagesDir)
            if (remappedUri != bottle.imageUri) bottle.copy(imageUri = remappedUri) else bottle
        }

        return rawBackup.copy(
            recipes = updatedRecipes,
            bottles = updatedBottles,
        )
    }

    private fun resolveLocalFile(uriStr: String): File? {
        if (!uriStr.startsWith("file:") && !uriStr.startsWith("/")) return null
        return try {
            if (uriStr.startsWith("file:")) File(URI(uriStr)) else File(uriStr)
        } catch (_: Exception) {
            File(uriStr.removePrefix("file://"))
        }
    }

    private fun remapExtractedImageUri(uriStr: String?, imagesDir: File): String? {
        if (uriStr == null) return null
        if (!uriStr.startsWith("file:") && !uriStr.startsWith("/") && !uriStr.startsWith(IMAGES_PREFIX)) {
            return uriStr
        }
        val fileName = resolveLocalFile(uriStr)?.name ?: File(uriStr).name
        if (fileName.isBlank()) return uriStr
        val extractedFile = File(imagesDir, fileName)
        return if (extractedFile.exists()) extractedFile.toURI().toString() else uriStr
    }

    companion object {
        private const val ZIP_HEADER_SIZE = 4
        private const val BACKUP_JSON_ENTRY = "backup.json"
        private const val IMAGES_PREFIX = "images/"
    }
}
