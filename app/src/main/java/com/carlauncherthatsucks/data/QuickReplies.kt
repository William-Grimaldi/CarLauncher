package com.carlauncherthatsucks.data

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle

/** Quante risposte suggerite mostrare per notifica: poche, da leggere con un'occhiata. */
const val MAX_SUGGESTIONS = 3

/**
 * Trova l'azione "Rispondi" di una notifica: un'azione con un campo di testo (RemoteInput),
 * preferendo quella marcata come risposta; poi cerca anche tra le azioni per smartwatch,
 * dove alcune app mettono la risposta.
 */
fun findReplyAction(n: Notification): Notification.Action? {
    val candidates = (n.actions.orEmpty().toList() + wearableActions(n))
        .filter { a -> a.actionIntent != null && !a.remoteInputs.isNullOrEmpty() }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        candidates.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY }
            ?.let { return it }
    }
    return candidates.firstOrNull()
}

private fun wearableActions(n: Notification): List<Notification.Action> = try {
    Notification.WearableExtender(n).actions.orEmpty()
} catch (_: Exception) {
    emptyList()
}

/** Costruisce la risposta rapida (senza suggerimenti di sistema, che arrivano dal ranking). */
fun quickReplyOf(n: Notification, smartReplies: List<CharSequence>): QuickReply? {
    val action = findReplyAction(n) ?: return null
    val inputs = action.remoteInputs ?: return null
    // Il campo libero è quello a cui si riferiscono le risposte intelligenti del sistema.
    val input = inputs.firstOrNull { it.allowFreeFormInput } ?: inputs.first()
    val choices = inputs.flatMap { it.choices?.toList().orEmpty() }.map { it.toString() }
    return QuickReply(
        sender = RemoteInputSender(action.actionIntent, input),
        appChoices = choices,
        suggestions = mergeSuggestions(smartReplies, choices),
    )
}

/**
 * Unisce le risposte intelligenti del telefono e quelle dell'app: prima quelle del telefono,
 * senza vuoti né doppioni (ignorando maiuscole e spazi), al massimo [max].
 */
fun mergeSuggestions(
    smart: List<CharSequence>,
    appChoices: List<CharSequence>,
    max: Int = MAX_SUGGESTIONS,
): List<String> {
    val seen = HashSet<String>()
    return (smart + appChoices)
        .map { it.toString().trim() }
        .filter { it.isNotEmpty() && seen.add(it.lowercase()) }
        .take(max)
}

/** Compila il campo di risposta dell'app con il testo scelto e lo invia. */
private class RemoteInputSender(
    private val actionIntent: PendingIntent,
    private val input: RemoteInput,
) : ReplySender {
    override fun send(context: Context, text: String): Boolean = try {
        val fillIn = Intent()
        RemoteInput.addResultsToIntent(
            arrayOf(input),
            fillIn,
            Bundle().apply { putCharSequence(input.resultKey, text) },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            RemoteInput.setResultsSource(fillIn, RemoteInput.SOURCE_CHOICE)
        }
        // Di solito è un broadcast; se l'app apre un'activity, da Android 14 va consentito esplicitamente.
        val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ActivityOptions.makeBasic().apply {
                setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            }.toBundle()
        } else {
            null
        }
        actionIntent.send(context, 0, fillIn, null, null, null, options)
        true
    } catch (_: Exception) {
        false
    }
}
