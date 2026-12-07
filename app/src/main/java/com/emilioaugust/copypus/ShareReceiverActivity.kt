package com.emilioaugust.copypus

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.emilioaugust.copypus.data.database.AppDatabase
import com.emilioaugust.copypus.data.datastore.SettingsDataStore
import com.emilioaugust.copypus.data.entity.ClipboardItem
import com.emilioaugust.copypus.data.repository.ClipboardRepository
import com.emilioaugust.copypus.utils.ImageClipboardSaver
import com.emilioaugust.copypus.utils.LocaleHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Locale

class ShareReceiverActivity : ComponentActivity() {

    private lateinit var repository: ClipboardRepository

    companion object {
        private const val TAG = "ShareReceiverActivity"
        private const val MAX_IMAGE_SIZE = 20L * 1024 * 1024
        const val MAX_TEXT_LENGTH = 10_000

        private val ALLOWED_IMAGE_TYPES = setOf(
            "image/jpeg",
            "image/png",
            "image/webp",
            "image/gif",
            "image/bmp"
        )
    }

    override fun attachBaseContext(newBase: Context) {
        val language = runBlocking {
            SettingsDataStore(newBase).language.first()
        }

        super.attachBaseContext(
            LocaleHelper.setLocale(newBase, language.code)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        repository = ClipboardRepository(
            this,
            AppDatabase
                .getInstance(this)
                .clipboardDao()
        )

        handleShareIntent(intent)

        setContent {
            ShareReceiverScreen()
        }
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) {
            finish()
            return
        }

        val uri = getSharedUri(intent)

        if (uri != null) {
            handleImage(uri)
            return
        }

        handleText(intent)
    }

    private fun getSharedUri(intent: Intent): Uri? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(
                    Intent.EXTRA_STREAM,
                    Uri::class.java
                )
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to retrieve shared URI", e)
            null
        }
    }

    private fun handleImage(uri: Uri) {
        lifecycleScope.launch {
            try {
                validateImageUri(uri)

                val savedImage = ImageClipboardSaver.save(
                    context = this@ShareReceiverActivity,
                    uri = uri,
                    maxBytes = MAX_IMAGE_SIZE
                )

                val imageFile = savedImage.file
                val imageHash = savedImage.hash

                val existingImage =
                    repository.getImageByHash(imageHash)

                if (existingImage == null) {
                    repository.saveImage(
                        imageFileName = imageFile.name,
                        imagePath = imageFile.absolutePath,
                        imageHash = imageHash
                    )
                    finish()
                } else {
                    imageFile.delete()
                }

                showSavedToast()

            } catch (e: Exception) {
                Log.e(TAG, "Failed to save shared image", e)
            } finally {
                finish()
            }
        }
    }

    private fun validateImageUri(uri: Uri) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            throw SecurityException("Unsupported URI scheme")
        }

        val mimeType = contentResolver.getType(uri)
            ?.lowercase(Locale.ROOT)
            ?.substringBefore(";")
            ?.trim()

        if (mimeType !in ALLOWED_IMAGE_TYPES) {
            throw SecurityException("Unsupported image MIME type")
        }

        val size = getUriSize(uri)

        if (size != null && size > MAX_IMAGE_SIZE) {
            throw SecurityException("Image is too large")
        }
    }

    private fun getUriSize(uri: Uri): Long? {
        return try {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(
                        OpenableColumns.SIZE
                    )

                    if (index >= 0 && !cursor.isNull(index)) {
                        cursor.getLong(index)
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not determine URI size", e)
            null
        }
    }

    private fun handleText(intent: Intent) {
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
            ?.toString()

        if (text.isNullOrBlank()) {
            finish()
            return
        }

        val textLength = text.codePointCount(0, text.length)
        if (textLength > MAX_TEXT_LENGTH) {
            Toast.makeText(
                this,
                getString(R.string.text_too_long, MAX_TEXT_LENGTH, textLength),
                Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }

        lifecycleScope.launch {
            try {
                repository.insertItem(
                    ClipboardItem(
                        text = text,
                        type = "TEXT",
                        timestamp = System.currentTimeMillis()
                    )
                )

                showSavedToast()
                finish()

            } catch (e: Exception) {
                Log.e(TAG, "Failed to save shared text", e)
            } finally {
                finish()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    private fun showSavedToast() {
        Toast.makeText(
            this,
            getString(R.string.saved_to_copypus),
            Toast.LENGTH_SHORT
        ).show()
    }
}

@Composable
fun ShareReceiverScreen() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Card(
            elevation = CardDefaults.cardElevation(8.dp),
            colors = CardDefaults.cardColors(
                containerColor = Color.White
            )
        ) {
            Row(
                modifier = Modifier.padding(
                    horizontal = 24.dp,
                    vertical = 18.dp
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = Color(0xFF4CAF50)
                )

                Spacer(Modifier.width(12.dp))

                Text(
                    text = stringResource(R.string.saved_to_copypus),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }
}