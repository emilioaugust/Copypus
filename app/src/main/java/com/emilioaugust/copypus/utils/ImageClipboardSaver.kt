package com.emilioaugust.copypus.utils

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import android.content.ContentResolver
import android.graphics.BitmapFactory
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale

data class SavedImage(
    val file: File,
    val hash: String
)

object ImageClipboardSaver {

    private const val DEFAULT_MAX_BYTES = 20L * 1024 * 1024
    private const val MAX_IMAGE_WIDTH = 12_000
    private const val MAX_IMAGE_HEIGHT = 12_000
    private const val MAX_IMAGE_PIXELS = 40_000_000L

    private data class ImageFormat(
        val mimeType: String,
        val extension: String
    )

    suspend fun save(
        context: Context,
        uri: Uri,
        maxBytes: Long = DEFAULT_MAX_BYTES
    ): SavedImage = withContext(Dispatchers.IO) {

        require(uri.scheme == ContentResolver.SCHEME_CONTENT) {
            "Unsupported URI scheme"
        }

        require(maxBytes > 0) {
            "Invalid maximum file size"
        }

        val resolver = context.contentResolver

        val declaredMimeType = resolver.getType(uri)
            ?.substringBefore(";")
            ?.trim()
            ?.lowercase(Locale.ROOT)

        val imagesDir = File(
            context.filesDir,
            "clipboard_images"
        )

        if (!imagesDir.exists() && !imagesDir.mkdirs()) {
            throw IOException("Cannot create images directory")
        }

        if (!imagesDir.isDirectory) {
            throw IOException("Images path is not a directory")
        }

        val tempFile = File(
            imagesDir,
            ".${UUID.randomUUID()}.tmp"
        )

        var finalFile: File? = null

        try {
            val digest = MessageDigest.getInstance("SHA-256")

            var totalBytes = 0L

            val inputStream = resolver.openInputStream(uri)
                ?: throw IOException("Cannot open image URI")

            inputStream.use { input ->

                FileOutputStream(tempFile).use { output ->

                    val buffer = ByteArray(8192)

                    while (true) {
                        val bytesRead = input.read(buffer)

                        if (bytesRead == -1) break

                        totalBytes += bytesRead

                        if (totalBytes > maxBytes) {
                            throw IOException(
                                "Image exceeds maximum allowed size"
                            )
                        }

                        digest.update(
                            buffer,
                            0,
                            bytesRead
                        )

                        output.write(
                            buffer,
                            0,
                            bytesRead
                        )
                    }

                    output.flush()
                    output.fd.sync()
                }
            }

            if (totalBytes == 0L) {
                throw IOException("Empty image")
            }

            val format = detectImageFormat(tempFile)

            if (
                declaredMimeType != null &&
                declaredMimeType.startsWith("image/") &&
                declaredMimeType != format.mimeType
            ) {
                throw IOException("Image MIME type mismatch")
            }

            validateImageDimensions(tempFile)

            val imageHash = digest.digest().joinToString("") {
                "%02x".format(it)
            }

            finalFile = File(
                imagesDir,
                "image_${UUID.randomUUID()}.${format.extension}"
            )

            if (!tempFile.renameTo(finalFile)) {
                throw IOException("Cannot finalize image file")
            }

            SavedImage(
                file = finalFile,
                hash = imageHash
            )

        } catch (e: Exception) {
            finalFile?.delete()
            throw e
        } finally {
            tempFile.delete()
        }
    }

    private fun detectImageFormat(file: File): ImageFormat {

        val header = ByteArray(12)

        val bytesRead = FileInputStream(file).use {
            it.read(header)
        }

        if (bytesRead < 2) {
            throw IOException("Invalid image file")
        }

        // JPEG
        if (
            bytesRead >= 3 &&
            header[0] == 0xFF.toByte() &&
            header[1] == 0xD8.toByte() &&
            header[2] == 0xFF.toByte()
        ) {
            return ImageFormat("image/jpeg", "jpg")
        }

        // PNG
        if (
            bytesRead >= 8 &&
            header.copyOfRange(0, 8).contentEquals(
                byteArrayOf(
                    0x89.toByte(),
                    0x50,
                    0x4E,
                    0x47,
                    0x0D,
                    0x0A,
                    0x1A,
                    0x0A
                )
            )
        ) {
            return ImageFormat("image/png", "png")
        }

        // GIF
        val gifHeader = String(
            header,
            0,
            minOf(bytesRead, 6),
            Charsets.US_ASCII
        )

        if (
            bytesRead >= 6 &&
            (gifHeader == "GIF87a" || gifHeader == "GIF89a")
        ) {
            return ImageFormat("image/gif", "gif")
        }

        // WebP
        if (
            bytesRead >= 12 &&
            String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(header, 8, 4, Charsets.US_ASCII) == "WEBP"
        ) {
            return ImageFormat("image/webp", "webp")
        }

        // BMP
        if (
            header[0] == 0x42.toByte() &&
            header[1] == 0x4D.toByte()
        ) {
            return ImageFormat("image/bmp", "bmp")
        }

        throw IOException("Unsupported or invalid image format")
    }

    private fun validateImageDimensions(file: File) {

        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }

        BitmapFactory.decodeFile(
            file.absolutePath,
            options
        )

        val width = options.outWidth
        val height = options.outHeight

        if (width <= 0 || height <= 0) {
            throw IOException("Image cannot be decoded")
        }

        if (
            width > MAX_IMAGE_WIDTH ||
            height > MAX_IMAGE_HEIGHT
        ) {
            throw IOException("Image dimensions are too large")
        }

        val pixels = width.toLong() * height.toLong()

        if (pixels > MAX_IMAGE_PIXELS) {
            throw IOException("Image resolution is too large")
        }
    }
}