package com.doclingo.translator.document

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.doclingo.translator.model.DocumentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

/**
 * Safely imports user-selected SAF [Uri]s for PDF and CBZ documents into an app-private
 * cache file and opens the matching [DocumentSession].
 */
class DocumentLoader(private val context: Context) {

    suspend fun openDocument(uri: Uri): Result<DocumentSession> = withContext(Dispatchers.IO) {
        try {
            val displayName = resolveDisplayName(uri) ?: "document"
            val mimeType = context.contentResolver.getType(uri)
            val cacheDir = File(context.cacheDir, "opened_docs").apply { mkdirs() }
            val tempFile = File(cacheDir, "doc_${UUID.randomUUID()}.tmp")

            val sha256 = MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        sha256.update(buffer, 0, read)
                    }
                }
            } ?: throw IOException("Unable to read selected document")

            val docType = DocumentType.detect(displayName, mimeType) ?: sniffFileHeader(tempFile)
                ?: run {
                    tempFile.delete()
                    return@withContext Result.failure(
                        IllegalArgumentException("Unsupported file type. Only PDF and CBZ files are supported.")
                    )
                }

            val docId = sha256.digest().joinToString("") { "%02x".format(it) }.take(16)
            val session: DocumentSession = when (docType) {
                DocumentType.PDF -> PdfDocumentSession(docId, displayName, tempFile)
                DocumentType.CBZ -> CbzDocumentSession(docId, displayName, tempFile)
            }

            if (session.pageCount <= 0) {
                session.close()
                return@withContext Result.failure(
                    IllegalStateException("The selected file contains no readable pages.")
                )
            }

            Result.success(session)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "content") {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        return cursor.getString(idx)
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun sniffFileHeader(file: File): DocumentType? {
        val header = ByteArray(4)
        val bytesRead = file.inputStream().use { it.read(header) }
        if (bytesRead < 4) return null
        // %PDF
        if (header[0] == 0x25.toByte() &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x44.toByte() &&
            header[3] == 0x46.toByte()
        ) {
            return DocumentType.PDF
        }
        // PK\x03\x04 (ZIP / CBZ)
        if (header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() &&
            header[3] == 0x04.toByte()
        ) {
            return DocumentType.CBZ
        }
        return null
    }
}
