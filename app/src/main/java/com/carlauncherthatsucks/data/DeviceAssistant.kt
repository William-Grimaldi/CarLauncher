package com.carlauncherthatsucks.data

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Process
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
    const val CLAUDE_PACKAGE = "com.anthropic.claude"
    /** Overlay "assistente" di Claude: quello che si apre quando Claude è l'assistente di sistema. */
    private const val CLAUDE_ASSIST_OVERLAY = "com.anthropic.claude.assist.mainactivity.AppOnlyAssistantOverlay"

    /** Se Claude è installato apre la sua modalità vocale, altrimenti l'assistente del telefono. */
    fun launch(context: Context) {
        if (isInstalled(context, CLAUDE_PACKAGE)) startClaudeVoice(context) else launchSystemAssistant(context)
    }

    fun isInstalled(context: Context, pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        context.packageManager.getLaunchIntentForPackage(pkg) != null
    }

    /**
     * Assistente di Claude, anche se non è l'assistente predefinito: l'intent ASSIST indirizzato
     * a Claude (apre il suo overlay), poi l'overlay per nome, poi la scorciatoia "vocale" dell'app
     * (serve essere il launcher predefinito), infine l'app.
     */
    private fun startClaudeVoice(context: Context) {
        if (start(context, Intent(Intent.ACTION_ASSIST).setPackage(CLAUDE_PACKAGE))) return
        if (start(context, Intent().setComponent(ComponentName(CLAUDE_PACKAGE, CLAUDE_ASSIST_OVERLAY)))) return
        if (startVoiceShortcut(context, CLAUDE_PACKAGE)) return
        val launch = context.packageManager.getLaunchIntentForPackage(CLAUDE_PACKAGE)
        if (launch != null && start(context, launch)) {
            Toast.makeText(context, "Tocca l'icona della voce per parlare con Claude", Toast.LENGTH_SHORT).show()
        } else {
            launchSystemAssistant(context)
        }
    }

    private fun startVoiceShortcut(context: Context, pkg: String): Boolean {
        val la = context.getSystemService(LauncherApps::class.java) ?: return false
        return try {
            if (!la.hasShortcutHostPermission()) return false
            val query = LauncherApps.ShortcutQuery()
                .setPackage(pkg)
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                )
            val shortcuts = la.getShortcuts(query, Process.myUserHandle()).orEmpty()
            val voice = pickVoiceShortcut(
                shortcuts.map { ShortcutCandidate(it.id, it.shortLabel?.toString(), it.longLabel?.toString()) }
            ) ?: return false
            la.startShortcut(shortcuts.first { it.id == voice.id }, null, null)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Assistente digitale predefinito, come tenendo premuto il tasto di accensione. */
    private fun launchSystemAssistant(context: Context) {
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

data class ShortcutCandidate(val id: String, val shortLabel: String?, val longLabel: String?)

private val VOICE_WORDS = listOf("voice", "voce", "vocal", "talk", "parla", "speak")

/** Sceglie la scorciatoia che sembra avviare la modalità vocale (per id o etichetta). */
fun pickVoiceShortcut(candidates: List<ShortcutCandidate>): ShortcutCandidate? =
    candidates.firstOrNull { c ->
        listOfNotNull(c.id, c.shortLabel, c.longLabel).any { text ->
            VOICE_WORDS.any { text.contains(it, ignoreCase = true) }
        }
    }
