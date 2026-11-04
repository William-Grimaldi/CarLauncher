package com.carlauncherthatsucks.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator

data class AppInfo(
    val label: String,
    val packageName: String,
    val activityName: String,
    val icon: Bitmap?,
) {
    val id: String get() = "$packageName/$activityName"
}

object AppsRepository {
    suspend fun load(context: Context): List<AppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val collator = Collator.getInstance()
        pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { ri ->
                AppInfo(
                    label = ri.loadLabel(pm).toString(),
                    packageName = ri.activityInfo.packageName,
                    activityName = ri.activityInfo.name,
                    icon = try {
                        ri.loadIcon(pm).toBitmap(144, 144)
                    } catch (_: Exception) {
                        null
                    },
                )
            }
            .distinctBy { it.id }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    /**
     * Solo la forma dell'icona di un'app (canale alfa), da colorare come le altre icone del footer:
     * il livello "monocromatico" delle icone a tema (Android 13+) oppure il primo piano dell'icona
     * adattiva, senza lo sfondo colorato. Null se l'app non ha un'icona adattiva.
     */
    suspend fun iconShape(context: Context, pkg: String, sizePx: Int = 144): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val icon = context.packageManager.getApplicationIcon(pkg) as? AdaptiveIconDrawable
                ?: return@withContext null
            val layer: Drawable = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) icon.monochrome else null)
                ?: icon.foreground
                ?: return@withContext null
            // Il livello è 108dp con il disegno nei 72dp centrali: lo ingrandiamo per riempire l'icona.
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val pad = sizePx / 4
            layer.setBounds(-pad, -pad, sizePx + pad, sizePx + pad)
            layer.draw(Canvas(bitmap))
            bitmap
        } catch (_: Exception) {
            null
        }
    }

    fun launch(context: Context, app: AppInfo) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(app.packageName, app.activityName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            context.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
                context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
