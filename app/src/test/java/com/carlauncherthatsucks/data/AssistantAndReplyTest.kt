package com.carlauncherthatsucks.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AssistantAndReplyTest {

    @Test
    fun `prima le risposte del telefono, poi quelle dell'app, senza doppioni`() {
        assertEquals(
            listOf("Sì", "Arrivo", "No"),
            mergeSuggestions(listOf("Sì", " Arrivo "), listOf("sì", "No", "Dopo")),
        )
    }

    @Test
    fun `suggerimenti vuoti ignorati e limitati`() {
        assertEquals(emptyList<String>(), mergeSuggestions(listOf(" ", ""), emptyList()))
        assertEquals(MAX_SUGGESTIONS, mergeSuggestions(listOf("a", "b", "c", "d", "e"), emptyList()).size)
    }

    @Test
    fun `pacchetto dell'assistente predefinito`() {
        assertEquals(
            "com.google.android.googlequicksearchbox",
            assistantPackageFrom(
                "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService"
            ),
        )
        assertEquals("com.example.assistant", assistantPackageFrom("com.example.assistant"))
        assertNull(assistantPackageFrom(""))
        assertNull(assistantPackageFrom(null))
    }

    @Test
    fun `scorciatoia vocale di Claude`() {
        val shortcuts = listOf(
            ShortcutCandidate("new_chat", "Nuova chat", null),
            ShortcutCandidate("camera", "Fotocamera", null),
            ShortcutCandidate("sc_3", "Modalità vocale", null),
        )
        assertEquals("sc_3", pickVoiceShortcut(shortcuts)?.id)
        assertEquals("voice_mode", pickVoiceShortcut(listOf(ShortcutCandidate("voice_mode", null, null)))?.id)
        assertNull(pickVoiceShortcut(shortcuts.take(2)))
    }
}
