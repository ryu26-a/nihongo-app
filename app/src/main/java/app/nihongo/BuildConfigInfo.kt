package app.nihongo

import android.content.Context

/** Versione dell'app letta dal sistema (cosi' non serve generare BuildConfig). */
object BuildConfigInfo {
    fun versionName(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
}
