package com.carlauncherthatsucks.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import android.widget.Toast

/**
 * Registrazione video con l'app fotocamera del telefono, già in modalità video: basta premere
 * il pulsante di registrazione. Il video finisce nella galleria come gli altri.
 */
object VideoCamera {
    fun open(context: Context) {
        val attempts = listOf(
            Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA),
            Intent(MediaStore.ACTION_VIDEO_CAPTURE),
        )
        for (intent in attempts) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        Toast.makeText(context, "Nessuna app fotocamera per i video", Toast.LENGTH_SHORT).show()
    }
}
