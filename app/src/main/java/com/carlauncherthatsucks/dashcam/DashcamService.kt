package com.carlauncherthatsucks.dashcam

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.carlauncherthatsucks.MainActivity
import com.carlauncherthatsucks.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * Servizio in primo piano che registra con la fotocamera posteriore (senza audio), a spezzoni
 * consecutivi: quando uno raggiunge la durata massima ne parte subito un altro.
 */
class DashcamService : LifecycleService() {

    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var stopping = false
    /** "Salva" premuto: alla chiusura dello spezzone in corso spostiamo gli ultimi minuti. */
    private var saveRequested = false
    private var withAudio = false
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        withAudio = Dashcam.hasMicPermission(this)
        if (!Dashcam.hasCameraPermission(this) || !startAsForeground()) {
            stopSelf()
            return
        }
        Dashcam.setRecording(System.currentTimeMillis())
        bindCamera()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> requestStop()
            ACTION_SAVE -> requestSave()
        }
        return START_NOT_STICKY
    }

    /** Chiude lo spezzone in corso (così è completo e incluso), poi salva e riparte. */
    private fun requestSave() {
        val r = recording
        if (r == null) {
            saveNow()
        } else {
            saveRequested = true
            r.stop()
        }
    }

    private fun saveNow() {
        val now = System.currentTimeMillis()
        lifecycleScope.launch(Dispatchers.IO) {
            val count = Dashcam.moveRecentToSaved(this@DashcamService, now)
            launch(Dispatchers.Main) {
                Toast.makeText(
                    this@DashcamService,
                    if (count > 0) {
                        "Salvati gli ultimi ${Dashcam.SAVE_WINDOW_MS / 60_000} minuti in Movies/${Dashcam.SAVED_FOLDER}"
                    } else {
                        "Nessun video da salvare"
                    },
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    /** Chiude lo spezzone in corso (così il file è completo) e poi ferma il servizio. */
    private fun requestStop() {
        stopping = true
        val r = recording
        if (r == null) {
            stopSelf()
            return
        }
        r.stop()
        // Se la chiusura del file non arriva, fermiamo comunque.
        handler.postDelayed({ stopSelf() }, 4_000)
    }

    override fun onDestroy() {
        stopping = true
        handler.removeCallbacksAndMessages(null)
        recording?.stop()
        recording = null
        Dashcam.setRecording(null)
        super.onDestroy()
    }

    private fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))
                    )
                    .build()
                val capture = VideoCapture.withOutput(recorder)
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, capture)
                videoCapture = capture
                startSegment()
            } catch (_: Exception) {
                fail("Fotocamera non disponibile")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    @SuppressLint("MissingPermission") // CAMERA e (se usato) RECORD_AUDIO verificati in onCreate
    private fun startSegment() {
        val capture = videoCapture ?: return
        if (stopping) return
        val name = Dashcam.segmentName(System.currentTimeMillis())
        val pending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/${Dashcam.FOLDER}")
            }
            val options = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                .setContentValues(values)
                .setDurationLimitMillis(Dashcam.SEGMENT_MS)
                .build()
            capture.output.prepareRecording(this, options)
        } else {
            val options = FileOutputOptions.Builder(File(Dashcam.legacyDir(this), "$name.mp4"))
                .setDurationLimitMillis(Dashcam.SEGMENT_MS)
                .build()
            capture.output.prepareRecording(this, options)
        }
        if (withAudio) pending.withAudioEnabled()
        recording = try {
            pending.start(ContextCompat.getMainExecutor(this)) { event ->
                if (event is VideoRecordEvent.Finalize) onSegmentFinished(event)
            }
        } catch (_: Exception) {
            fail("Impossibile avviare la registrazione")
            null
        }
    }

    private fun onSegmentFinished(event: VideoRecordEvent.Finalize) {
        recording = null
        if (saveRequested) {
            saveRequested = false
            saveNow()
        }
        lifecycleScope.launch(Dispatchers.IO) { Dashcam.cleanup(this@DashcamService) }
        if (stopping) {
            stopSelf()
            return
        }
        when (event.error) {
            VideoRecordEvent.Finalize.ERROR_NONE,
            VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED,
            VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED -> startSegment()
            VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE -> fail("Dashcam ferma: memoria piena")
            // Es. un'altra app ha preso la fotocamera.
            else -> fail("Dashcam ferma: fotocamera non più disponibile")
        }
    }

    private fun fail(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        stopping = true
        stopSelf()
    }

    private fun startAsForeground(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Dashcam", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, DashcamService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val save = PendingIntent.getService(
            this, 3, Intent(this, DashcamService::class.java).setAction(ACTION_SAVE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(if (withAudio) "Dashcam in registrazione (con audio)" else "Dashcam in registrazione")
            .setContentText("Ultimi ${Dashcam.MAX_SEGMENTS * Dashcam.SEGMENT_MS / 60_000} minuti in Movies/${Dashcam.FOLDER}")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Salva ultimi ${Dashcam.SAVE_WINDOW_MS / 60_000} min", save)
            .addAction(0, "Ferma", stop)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Il tipo "microfono" solo se il permesso c'è, altrimenti Android rifiuta il servizio.
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                (if (withAudio) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        } else {
            0
        }
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
            true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        const val ACTION_STOP = "com.carlauncherthatsucks.STOP_DASHCAM"
        const val ACTION_SAVE = "com.carlauncherthatsucks.SAVE_DASHCAM"
        private const val CHANNEL = "dashcam"
        private const val NOTIFICATION_ID = 43
    }
}
