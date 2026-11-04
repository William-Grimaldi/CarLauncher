package com.carlauncherthatsucks.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * Immagine di sfondo scelta dall'utente: la copiamo ridimensionata nei file dell'app, così resta
 * anche se l'originale viene spostato o cancellato e non servono permessi sulla galleria.
 */
object BackgroundImage {
    private const val FILE = "background.jpg"
    /** Lato lungo massimo: basta per lo schermo di un telefono e pesa poco in memoria. */
    private const val MAX_SIDE = 2400

    private fun file(context: Context) = File(context.filesDir, FILE)

    /** Importa l'immagine da [uri]; true se è andata a buon fine. */
    suspend fun import(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val bitmap = decode(context, uri) ?: return@withContext false
            val tmp = File(context.filesDir, "$FILE.tmp")
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bitmap.recycle()
            tmp.renameTo(file(context))
        } catch (_: Exception) {
            false
        }
    }

    suspend fun load(context: Context): Bitmap? = withContext(Dispatchers.IO) {
        try {
            BitmapFactory.decodeFile(file(context).path)
        } catch (_: Exception) {
            null
        }
    }

    fun delete(context: Context) {
        file(context).delete()
    }

    private fun decode(context: Context, uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // ImageDecoder applica anche la rotazione EXIF delle foto.
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val (w, h) = info.size.width to info.size.height
                val scale = MAX_SIDE.toFloat() / max(w, h)
                if (scale < 1f) decoder.setTargetSize((w * scale).toInt(), (h * scale).toInt())
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }
}
