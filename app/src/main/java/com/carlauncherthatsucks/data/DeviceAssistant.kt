package com.carlauncherthatsucks.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast

/**
 * Assistente digitale del telefono (Gemini, Google Assistant, Bixby, …): lo stesso che si apre
 * tenendo premuto il tasto di accensione.
 *
 * Le app non possono aprire direttamente la sessione dell'assistente come fa il sistema; la cosa
 * più vicina è l'intent ASSIST, indirizzato all'app scelta in "Assistente digitale predefinito".
 */
object DeviceAssistant {

    fun launch(context: Context) {
        val pkg = defaultAssistantPackage(context)
        val attempts = listOfNotNull(
            pkg?.let { Intent(Intent.ACTION_ASSIST).setPackage(it) },
            pkg?.let { Intent(Intent.ACTION_VOICE_COMMAND).setPackage(it) },
            Intent(Intent.ACTION_ASSIST),
            Intent(Intent.ACTION_VOICE_COMMAND),
        )
        for (intent in attempts) {
            if (start(context, intent)) return
        }
        Toast.makeText(
            context,
            "Nessun assistente: sceglilo in Impostazioni → App → App predefinite",
            Toast.LENGTH_LONG,
        ).show()
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /** Pacchetto dell'assistente predefinito (impostazione di sistema "assistant"), se leggibile. */
    private fun defaultAssistantPackage(context: Context): String? = try {
        assistantPackageFrom(Settings.Secure.getString(context.contentResolver, "assistant"))
    } catch (_: Exception) {
        null
    }
}

/** "pacchetto/classe" → pacchetto; vuoto o non valido → null. */
fun assistantPackageFrom(setting: String?): String? {
    return setting?.substringBefore('/')?.trim()?.takeIf { it.isNotEmpty() }
}
