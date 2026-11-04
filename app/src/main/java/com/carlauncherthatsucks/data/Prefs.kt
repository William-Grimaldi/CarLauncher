package com.carlauncherthatsucks.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Contatto preferito mostrato nella griglia del telefono. */
data class FavoriteContact(
    val lookupKey: String,
    val name: String,
    val number: String,
    val photoUri: String?,
) {
    val id: String get() = "$lookupKey|$number"
}

/** Città usata per il meteo quando non c'è una posizione disponibile. */
data class WeatherPlace(
    val label: String,
    val latitude: Double,
    val longitude: Double,
)

/** Sfondo del launcher: quello del tema, un colore a scelta o un'immagine. */
sealed interface LauncherBackground {
    data object Theme : LauncherBackground
    data class Solid(val argb: Int) : LauncherBackground
    /** [version] cambia a ogni nuova immagine, così la UI la ricarica. */
    data class Picture(val version: Long) : LauncherBackground
}

data class Settings(
    val keepScreenOn: Boolean = true,
    /** App fissate nella barra in basso (id = package/activity). */
    val dockApps: List<String> = emptyList(),
    /** Ultime destinazioni cercate, la più recente per prima. */
    val recentDestinations: List<String> = emptyList(),
    val favoriteContacts: List<FavoriteContact> = emptyList(),
    val weatherPlace: WeatherPlace? = null,
    val background: LauncherBackground = LauncherBackground.Theme,
)

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("car_launcher", Context.MODE_PRIVATE)

    init {
        removeOldAssistantData(context)
    }

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private fun read() = Settings(
        keepScreenOn = sp.getBoolean(KEY_SCREEN_ON, true),
        dockApps = sp.getString(KEY_DOCK, "").orEmpty().split(SEP).filter { it.isNotBlank() },
        recentDestinations = sp.getString(KEY_RECENTS, "").orEmpty().split(SEP)
            .filter { it.isNotBlank() },
        favoriteContacts = decodeFavorites(sp.getString(KEY_FAVORITES, null)),
        weatherPlace = decodeWeatherPlace(sp.getString(KEY_WEATHER_PLACE, null)),
        background = when (sp.getString(KEY_BG_KIND, null)) {
            BG_COLOR -> LauncherBackground.Solid(sp.getInt(KEY_BG_COLOR, 0xFF000000.toInt()))
            BG_IMAGE -> LauncherBackground.Picture(sp.getLong(KEY_BG_VERSION, 0L))
            else -> LauncherBackground.Theme
        },
    )

    private fun write(s: Settings) {
        sp.edit()
            .putBoolean(KEY_SCREEN_ON, s.keepScreenOn)
            .putString(KEY_DOCK, s.dockApps.joinToString(SEP))
            .putString(KEY_RECENTS, s.recentDestinations.joinToString(SEP))
            .putString(KEY_FAVORITES, encodeFavorites(s.favoriteContacts))
            .putString(KEY_WEATHER_PLACE, s.weatherPlace?.let { encodeWeatherPlace(it) })
            .apply {
                when (val bg = s.background) {
                    LauncherBackground.Theme -> putString(KEY_BG_KIND, null)
                    is LauncherBackground.Solid -> putString(KEY_BG_KIND, BG_COLOR).putInt(KEY_BG_COLOR, bg.argb)
                    is LauncherBackground.Picture -> putString(KEY_BG_KIND, BG_IMAGE).putLong(KEY_BG_VERSION, bg.version)
                }
            }
            .apply()
        _settings.value = s
    }

    /** Le versioni precedenti avevano un assistente configurabile con chiave API: non resta nulla. */
    private fun removeOldAssistantData(context: Context) {
        if (sp.contains(OLD_KEY_ASSISTANT) || sp.contains(OLD_KEY_API_URL) || sp.contains(OLD_KEY_API_MODEL)) {
            sp.edit().remove(OLD_KEY_ASSISTANT).remove(OLD_KEY_API_URL).remove(OLD_KEY_API_MODEL).apply()
        }
        try {
            context.deleteSharedPreferences(OLD_SECRETS_FILE)
        } catch (_: Exception) {
        }
    }

    fun update(transform: (Settings) -> Settings) = write(transform(_settings.value))

    fun addRecent(destination: String) = update { it.withRecentDestination(destination) }

    fun toggleDock(appId: String) = update { it.withDockToggled(appId) }

    fun toggleFavorite(contact: FavoriteContact) = update { it.withFavoriteToggled(contact) }

    companion object {
        const val MAX_DOCK = 3
        const val MAX_RECENTS = 6
        const val MAX_FAVORITES = 12
        internal const val SEP = "\u001F"
        private const val KEY_SCREEN_ON = "screen_on"
        private const val KEY_DOCK = "dock"
        private const val KEY_RECENTS = "recents"
        private const val KEY_FAVORITES = "favorite_contacts"
        private const val KEY_WEATHER_PLACE = "weather_place"
        private const val KEY_BG_KIND = "background"
        private const val KEY_BG_COLOR = "background_color"
        private const val KEY_BG_VERSION = "background_version"
        private const val BG_COLOR = "color"
        private const val BG_IMAGE = "image"
        private const val OLD_KEY_ASSISTANT = "assistant"
        private const val OLD_KEY_API_URL = "api_base_url"
        private const val OLD_KEY_API_MODEL = "api_model"
        private const val OLD_SECRETS_FILE = "assistant_secrets"
    }
}

/** Aggiunge una destinazione in cima alla cronologia, senza duplicati (ignorando maiuscole). */
fun Settings.withRecentDestination(destination: String): Settings {
    val d = destination.trim().replace(Prefs.SEP, " ")
    if (d.isEmpty()) return this
    val others = recentDestinations.filter { !it.equals(d, ignoreCase = true) }
    return copy(recentDestinations = (listOf(d) + others).take(Prefs.MAX_RECENTS))
}

/** Fissa o rimuove un'app dalla barra in basso; oltre [Prefs.MAX_DOCK] app non ne aggiunge altre. */
fun Settings.withDockToggled(appId: String): Settings = when {
    appId in dockApps -> copy(dockApps = dockApps - appId)
    dockApps.size >= Prefs.MAX_DOCK -> this
    else -> copy(dockApps = dockApps + appId)
}

/** Aggiunge o toglie un contatto dai preferiti (oltre [Prefs.MAX_FAVORITES] non ne aggiunge). */
fun Settings.withFavoriteToggled(contact: FavoriteContact): Settings = when {
    favoriteContacts.any { it.id == contact.id } ->
        copy(favoriteContacts = favoriteContacts.filterNot { it.id == contact.id })
    favoriteContacts.size >= Prefs.MAX_FAVORITES -> this
    else -> copy(favoriteContacts = favoriteContacts + contact)
}

fun encodeFavorites(list: List<FavoriteContact>): String = JSONArray().apply {
    list.forEach { c ->
        put(
            JSONObject()
                .put("lookup", c.lookupKey)
                .put("name", c.name)
                .put("number", c.number)
                .put("photo", c.photoUri ?: "")
        )
    }
}.toString()

fun decodeFavorites(json: String?): List<FavoriteContact> {
    if (json.isNullOrBlank()) return emptyList()
    return try {
        val arr = JSONArray(json)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            FavoriteContact(
                lookupKey = o.optString("lookup"),
                name = o.optString("name"),
                number = o.optString("number"),
                photoUri = o.optString("photo").ifBlank { null },
            )
        }.filter { it.number.isNotBlank() }
    } catch (_: Exception) {
        emptyList()
    }
}

fun encodeWeatherPlace(p: WeatherPlace): String = JSONObject()
    .put("label", p.label)
    .put("lat", p.latitude)
    .put("lon", p.longitude)
    .toString()

fun decodeWeatherPlace(json: String?): WeatherPlace? {
    if (json.isNullOrBlank()) return null
    return try {
        val o = JSONObject(json)
        WeatherPlace(o.getString("label"), o.getDouble("lat"), o.getDouble("lon"))
    } catch (_: Exception) {
        null
    }
}

/** "#RRGGBB", "RRGGBB" o "#AARRGGBB" → colore ARGB opaco; null se non valido. */
fun parseHexColor(text: String): Int? {
    val hex = text.trim().removePrefix("#")
    if (hex.length != 6 && hex.length != 8) return null
    val v = hex.toLongOrNull(16) ?: return null
    return (0xFF000000L or (v and 0xFFFFFFL)).toInt()
}

fun formatHexColor(argb: Int): String = String.format("#%06X", argb and 0xFFFFFF)
