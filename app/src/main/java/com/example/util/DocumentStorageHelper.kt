package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class SavedDocumentInfo(
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256Hex: String,
    val localPath: String,
    val pageCount: Int
)

object DocumentStorageHelper {
    const val MAX_FILE_SIZE_BYTES = 25L * 1024L * 1024L // 25 MB
    val SUPPORTED_MIME_TYPES = setOf("application/pdf", "image/jpeg", "image/png")

    private fun vaultDir(context: Context): File {
        return File(context.filesDir, "shyamprint_vault").apply {
            if (!exists()) mkdirs()
        }
    }

    fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(80)
        return cleaned.ifBlank { "document" }
    }

    fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${"%.1f".format(bytes / 1024.0)} KB"
            else -> "${"%.2f".format(bytes / (1024.0 * 1024.0))} MB"
        }
    }

    suspend fun importAndValidateDocument(
        context: Context,
        sourceUri: Uri,
        orderId: String
    ): Result<SavedDocumentInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val displayName = resolveDisplayName(context, sourceUri)
            val declaredMime = resolver.getType(sourceUri)?.lowercase().orEmpty()

            val tempFile = File(vaultDir(context), "${orderId}_tmp_${System.currentTimeMillis()}")
            var totalRead = 0L
            val digest = MessageDigest.getInstance("SHA-256")
            val header = ByteArray(8)
            var headerBytes = 0

            resolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        if (headerBytes < header.size) {
                            val toCopy = minOf(read, header.size - headerBytes)
                            System.arraycopy(buffer, 0, header, headerBytes, toCopy)
                            headerBytes += toCopy
                        }
                        totalRead += read
                        if (totalRead > MAX_FILE_SIZE_BYTES) {
                            tempFile.delete()
                            throw IllegalArgumentException("File exceeds the 25 MB upload limit.")
                        }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                }
            } ?: throw IllegalStateException("Unable to read the selected document.")

            if (totalRead == 0L) {
                tempFile.delete()
                throw IllegalArgumentException("The selected file is empty.")
            }

            val detectedMime = detectMimeFromMagicBytes(header, headerBytes, declaredMime, displayName)
                ?: run {
                    tempFile.delete()
                    throw IllegalArgumentException("Only valid PDF, JPG, and PNG files are allowed.")
                }

            val safeExt = when (detectedMime) {
                "application/pdf" -> ".pdf"
                "image/jpeg" -> ".jpg"
                "image/png" -> ".png"
                else -> ""
            }
            val safeName = sanitizeFileName(displayName).let { name ->
                if (name.endsWith(safeExt, ignoreCase = true)) name else "$name$safeExt"
            }
            val finalFile = File(vaultDir(context), "${orderId}_$safeName")
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }

            val pageCount = when (detectedMime) {
                "application/pdf" -> countPdfPages(finalFile)
                else -> {
                    validateImageFile(finalFile)
                    1
                }
            }

            val sha256Hex = digest.digest().joinToString("") { "%02x".format(it) }
            SavedDocumentInfo(
                fileName = safeName,
                mimeType = detectedMime,
                sizeBytes = totalRead,
                sha256Hex = sha256Hex,
                localPath = finalFile.absolutePath,
                pageCount = pageCount.coerceAtLeast(1)
            )
        }
    }

    suspend fun saveStreamToVault(
        context: Context,
        orderId: String,
        fileName: String,
        bytes: ByteArray
    ): File = withContext(Dispatchers.IO) {
        val safeName = sanitizeFileName(fileName)
        val outFile = File(vaultDir(context), "${orderId}_$safeName")
        FileOutputStream(outFile).use { it.write(bytes) }
        outFile
    }

    suspend fun copyDocumentToUri(
        context: Context,
        localFilePath: String,
        destinationUri: Uri
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(localFilePath)
            require(file.exists()) { "Document file is not available locally." }
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                file.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: throw IllegalStateException("Could not open destination for saving.")
            Unit
        }
    }

    suspend fun renderPdfPageBitmap(
        filePath: String,
        pageIndex: Int,
        targetWidthPx: Int = 1080
    ): Result<Pair<Bitmap, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(filePath)
            require(file.exists()) { "PDF file not found on device." }
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val count = renderer.pageCount.coerceAtLeast(1)
                    val safeIndex = pageIndex.coerceIn(0, count - 1)
                    renderer.openPage(safeIndex).use { page ->
                        val scale = targetWidthPx.toFloat() / page.width.coerceAtLeast(1)
                        val height = (page.height * scale).toInt().coerceIn(200, 2400)
                        val bitmap = Bitmap.createBitmap(targetWidthPx, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap to count
                    }
                }
            }
        }
    }

    suspend fun decodeImagePreview(
        filePath: String,
        maxDimension: Int = 1280
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(filePath)
            require(file.exists()) { "Image file not found on device." }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeFile(file.absolutePath, opts)
                ?: throw IllegalStateException("Unable to decode image preview.")
        }
    }

    private fun detectMimeFromMagicBytes(
        header: ByteArray,
        bytesRead: Int,
        declaredMime: String,
        fileName: String
    ): String? {
        if (bytesRead >= 5 &&
            header[0] == 0x25.toByte() && // %
            header[1] == 0x50.toByte() && // P
            header[2] == 0x44.toByte() && // D
            header[3] == 0x46.toByte() && // F
            header[4] == 0x2D.toByte()    // -
        ) return "application/pdf"

        if (bytesRead >= 3 &&
            header[0] == 0xFF.toByte() &&
            header[1] == 0xD8.toByte() &&
            header[2] == 0xFF.toByte()
        ) return "image/jpeg"

        if (bytesRead >= 8 &&
            header[0] == 0x89.toByte() &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() &&
            header[3] == 0x47.toByte() &&
            header[4] == 0x0D.toByte() &&
            header[5] == 0x0A.toByte() &&
            header[6] == 0x1A.toByte() &&
            header[7] == 0x0A.toByte()
        ) return "image/png"

        // Fallback only if strictly consistent with supported types
        val lower = fileName.lowercase()
        return when {
            declaredMime == "application/pdf" && lower.endsWith(".pdf") -> "application/pdf"
            else -> null
        }
    }

    private fun countPdfPages(file: File): Int {
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { it.pageCount.coerceAtLeast(1) }
            }
        } catch (_: Exception) {
            1
        }
    }

    private fun validateImageFile(file: File) {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) {
            file.delete()
            throw IllegalArgumentException("Selected image file is corrupted or unsupported.")
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "upload_document"
    }
}
