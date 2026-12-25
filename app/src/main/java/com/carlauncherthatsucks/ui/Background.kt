package com.carlauncherthatsucks.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.carlauncherthatsucks.data.BackgroundImage
import com.carlauncherthatsucks.data.LauncherBackground
import com.carlauncherthatsucks.data.formatHexColor
import com.carlauncherthatsucks.data.parseHexColor

/**
 * Tema chiaro o scuro da usare con lo sfondo scelto: con un colore decide la sua luminosità
 * (testo scuro su colori chiari e viceversa); altrimenti segue il sistema.
 */
fun darkThemeFor(background: LauncherBackground, systemDark: Boolean): Boolean = when (background) {
    is LauncherBackground.Solid -> Color(background.argb).luminance() < 0.5f
    else -> systemDark
}

/**
 * Fondo del launcher a tutto schermo (anche sotto le barre di sistema). Sopra un'immagine
 * c'è un velo del colore del tema: i numeri devono restare leggibili con un'occhiata.
 */
@Composable
fun LauncherBackdrop(background: LauncherBackground, content: @Composable BoxScope.() -> Unit) {
    val context = LocalContext.current
    var picture by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(background) {
        picture = (background as? LauncherBackground.Picture)?.let { BackgroundImage.load(context) }
    }
    val base = when (background) {
        is LauncherBackground.Solid -> Color(background.argb)
        else -> Dash.Asphalt
    }
    Surface(color = base, contentColor = Dash.Numeral) {
        Box(Modifier.fillMaxSize()) {
            picture?.let {
                Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Dash.Asphalt.copy(alpha = IMAGE_SCRIM))
                )
            }
            content()
        }
    }
}

private const val IMAGE_SCRIM = 0.55f

/** Colori proposti: scuri e calmi per la notte, più due chiari. */
private val SWATCHES = listOf(
    0xFF000000, 0xFF1C1F22, 0xFF0E1A2B, 0xFF10201A, 0xFF2A1014, 0xFF2B2118, 0xFFE8E0D2, 0xFFFFFFFF,
).map { it.toInt() }

/** Sezione "Sfondo" delle impostazioni. */
@Composable
fun BackgroundSettings(
    background: LauncherBackground,
    onBackground: (LauncherBackground) -> Unit,
    onPickImage: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Swatch(
                selected = background == LauncherBackground.Theme,
                color = Dash.Panel,
                label = "Sfondo del tema",
                onClick = { onBackground(LauncherBackground.Theme) },
            ) { Icon(Icons.Filled.Palette, null, tint = Dash.Label, modifier = Modifier.size(22.dp)) }
            Swatch(
                selected = background is LauncherBackground.Picture,
                color = Dash.Panel,
                label = "Immagine",
                onClick = onPickImage,
            ) { Icon(Icons.Filled.Image, null, tint = Dash.Label, modifier = Modifier.size(22.dp)) }
            SWATCHES.forEach { argb ->
                Swatch(
                    selected = (background as? LauncherBackground.Solid)?.argb == argb,
                    color = Color(argb),
                    label = formatHexColor(argb),
                    onClick = { onBackground(LauncherBackground.Solid(argb)) },
                )
            }
        }

        var hex by remember(background) {
            mutableStateOf((background as? LauncherBackground.Solid)?.let { formatHexColor(it.argb) }.orEmpty())
        }
        val parsed = parseHexColor(hex)
        val apply = { parsed?.let { onBackground(LauncherBackground.Solid(it)) } }
        OutlinedTextField(
            value = hex,
            onValueChange = { hex = it.take(9) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(20.dp),
            label = { Text("Colore personalizzato") },
            placeholder = { Text("#1C1F22") },
            leadingIcon = {
                Box(
                    Modifier
                        .size(24.dp)
                        .background(parsed?.let { Color(it) } ?: Color.Transparent, CircleShape)
                        .border(1.dp, Dash.Note, CircleShape)
                )
            },
            isError = hex.isNotBlank() && parsed == null,
            trailingIcon = {
                IconButton(onClick = { apply() }, enabled = parsed != null) { Icon(Icons.Filled.Check, "Applica") }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { apply() }),
        )
    }
}

@Composable
private fun Swatch(
    selected: Boolean,
    color: Color,
    label: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit = {},
) {
    // Selezionato: anello nel colore del testo, staccato dal campione.
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Transparent,
        modifier = Modifier
            .size(52.dp)
            .then(if (selected) Modifier.border(2.dp, Dash.Numeral, CircleShape) else Modifier),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(5.dp)
                .background(color, CircleShape)
                .border(1.dp, Dash.Note.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            content()
            if (selected && color != Dash.Panel) {
                Icon(
                    Icons.Filled.Check,
                    label,
                    tint = if (color.luminance() < 0.5f) Color.White else Color.Black,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
