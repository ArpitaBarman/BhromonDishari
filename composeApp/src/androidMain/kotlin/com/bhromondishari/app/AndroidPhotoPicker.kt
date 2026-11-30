package com.bhromondishari.app

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
actual fun rememberPhotoPicker(onResult: (PhotoPickerResult) -> Unit): () -> Unit {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val report by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri == null) {
            report(PhotoPickerResult.Cancelled)
        } else {
            scope.launch {
                report(withContext(Dispatchers.IO) { resolver.readLandmarkPhoto(uri) })
            }
        }
    }
    return { launcher.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
}

private fun ContentResolver.readLandmarkPhoto(uri: Uri): PhotoPickerResult {
    val bytes = try {
        openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (output.size() <= MaxLandmarkPhotoBytes) {
                val limit = (MaxLandmarkPhotoBytes + 1 - output.size()).coerceAtMost(buffer.size)
                val count = input.read(buffer, 0, limit)
                if (count <= 0) break
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } ?: return PhotoPickerResult.Rejected(PhotoRejection.UNREADABLE)

    if (bytes.size > MaxLandmarkPhotoBytes) {
        return PhotoPickerResult.Rejected(PhotoRejection.TOO_LARGE)
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val mimeType = bounds.outMimeType
    val extension = when (mimeType) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> return PhotoPickerResult.Rejected(PhotoRejection.UNSUPPORTED)
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        return PhotoPickerResult.Rejected(PhotoRejection.UNREADABLE)
    }
    return PhotoPickerResult.Selected(LandmarkPhoto("landmark." + extension, mimeType, bytes))
}