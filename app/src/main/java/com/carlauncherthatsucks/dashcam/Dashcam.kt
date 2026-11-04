package com.carlauncherthatsucks.dashcam

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dashcam: registra con la fotocamera posteriore in un servizio in primo piano, quindi continua
 * anche con CoMaps aperto o lo schermo spento. Registra a spezzoni di [SEGMENT_MS] e tiene solo
 * gli ultimi [MAX_SEGMENTS] (registrazione in loop): i più vecchi vengono cancellati.
 *
 * I video vanno in galleria, in Movies/[FOLDER] (Android 10+), oppure nella cartella dell'app
 * Android/data/…/files/Movies sulle versioni precedenti.
 */
object Dashcam {
    const val FOLDER = "CarLauncher Dashcam"
    const val SEGMENT_MS = 3 * 60_000L
    const val MAX_SEGMENTS = 10
    /** "Salva": gli ultimi minuti finiscono qui, dove la registrazione in loop non cancella. */
    const val SAVED_FOLDER = "CarLauncher Dashcam Salvati"
    const val SAVE_WINDOW_MS = 10 * 60_000L
    private const val PREFIX = "dashcam_"

    /** Inizio della registrazione (System.currentTimeMillis), null se ferma. */
    private val _recordingSince = MutableStateFlow<Long?>(null)
    val recordingSince: StateFlow<Long?> = _recordingSince.asStateFlow()

    internal fun setRecording(since: Long?) {
        _recordingSince.value = since
    }

    fun hasCameraPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    fun start(context: Context) {
        ContextCompat.startForegroundService(context, Intent(context, DashcamService::class.java))
    }

    fun hasMicPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun stop(context: Context) {
        context.startService(Intent(context, DashcamService::class.java).setAction(DashcamService.ACTION_STOP))
    }

    /** Chiude lo spezzone in corso e mette al sicuro gli ultimi [SAVE_WINDOW_MS]. */
    fun saveRecent(context: Context) {
        context.startService(Intent(context, DashcamService::class.java).setAction(DashcamService.ACTION_SAVE))
    }

    /** Sposta nella cartella dei salvati gli spezzoni degli ultimi minuti; ritorna quanti. */
    fun moveRecentToSaved(context: Context, nowMs: Long): Int = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveMediaStore(context, nowMs) else saveFiles(context, nowMs)
    } catch (_: Exception) {
        0
    }

    private fun saveMediaStore(context: Context, nowMs: Long): Int {
        val resolver = context.contentResolver
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val segments = ArrayList<Pair<Long, Long>>() // id, inizio in ms
        resolver.query(
            collection,
            arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DATE_ADDED),
            "${MediaStore.Video.Media.RELATIVE_PATH} IN (?, ?) AND ${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?",
            arrayOf(LOOP_PATH, LOOP_PATH.trimEnd('/'), "$PREFIX%"),
            null,
        )?.use { c ->
            while (c.moveToNext()) segments.add(c.getLong(0) to c.getLong(1) * 1000)
        }
        val chosen = segmentsToSave(segments, nowMs, SAVE_WINDOW_MS, SEGMENT_MS) { it.second }
        var moved = 0
        for ((id, _) in chosen) {
            val values = android.content.ContentValues().apply {
                put(MediaStore.Video.Media.RELATIVE_PATH, SAVED_PATH)
            }
            if (resolver.update(ContentUris.withAppendedId(collection, id), values, null, null) > 0) moved++
        }
        return moved
    }

    private fun saveFiles(context: Context, nowMs: Long): Int {
        val files = legacyDir(context).listFiles { f -> f.name.startsWith(PREFIX) }.orEmpty().toList()
        val target = File(legacyDir(context).parentFile, "Salvati").apply { mkdirs() }
        // Il nome contiene l'ora di inizio; lastModified è la fine: usiamo la fine meno la durata.
        val chosen = segmentsToSave(files, nowMs, SAVE_WINDOW_MS, SEGMENT_MS) { it.lastModified() - SEGMENT_MS }
        return chosen.count { it.renameTo(File(target, it.name)) }
    }

    /** Percorsi MediaStore (con la barra finale, come li salva Android). */
    internal const val LOOP_PATH = "Movies/$FOLDER/"
    private const val SAVED_PATH = "Movies/$SAVED_FOLDER/"

    fun segmentName(timeMs: Long): String =
        PREFIX + SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date(timeMs))

    internal fun legacyDir(context: Context): File =
        File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "Dashcam").apply { mkdirs() }

    /** Registrazione in loop: cancella gli spezzoni oltre gli ultimi [MAX_SEGMENTS]. */
    fun cleanup(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) cleanupMediaStore(context) else cleanupFiles(context)
        } catch (_: Exception) {
        }
    }

    private fun cleanupMediaStore(context: Context) {
        val resolver = context.contentResolver
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        // Vediamo (e possiamo cancellare) solo i video creati da questa app.
        val ids = ArrayList<Long>()
        resolver.query(
            collection,
            arrayOf(MediaStore.Video.Media._ID),
            "${MediaStore.Video.Media.RELATIVE_PATH} IN (?, ?) AND ${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?",
            arrayOf(LOOP_PATH, LOOP_PATH.trimEnd('/'), "$PREFIX%"),
            "${MediaStore.Video.Media.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext()) ids.add(c.getLong(0))
        }
        segmentsToDelete(ids, MAX_SEGMENTS).forEach { id ->
            resolver.delete(ContentUris.withAppendedId(collection, id), null, null)
        }
    }

    private fun cleanupFiles(context: Context) {
        val files = legacyDir(context).listFiles { f -> f.name.startsWith(PREFIX) }.orEmpty()
            .sortedByDescending { it.lastModified() }
        segmentsToDelete(files, MAX_SEGMENTS).forEach { it.delete() }
    }
}

/** Dagli spezzoni ordinati dal più recente, quelli da cancellare per tenerne [keep]. */
fun <T> segmentsToDelete(newestFirst: List<T>, keep: Int): List<T> = newestFirst.drop(keep)

/**
 * Spezzoni che contengono almeno un pezzo degli ultimi [windowMs] prima di [nowMs]: quelli
 * iniziati dopo (now − finestra − durata di uno spezzone), così è coperto anche l'inizio.
 */
fun <T> segmentsToSave(segments: List<T>, nowMs: Long, windowMs: Long, segmentMs: Long, startOf: (T) -> Long): List<T> =
    segments.filter { startOf(it) > nowMs - windowMs - segmentMs && startOf(it) <= nowMs }
