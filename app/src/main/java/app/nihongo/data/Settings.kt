package app.nihongo.data

import android.content.Context
import app.nihongo.ai.Claude

/** Impostazioni semplici (non segrete). */
object Settings {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("impostazioni", Context.MODE_PRIVATE)

    /** Modello per la conversazione con Misaki: Sonnet di base (piu' preciso sulle sfumature). */
    fun senseiModel(ctx: Context): String = prefs(ctx).getString("model_sensei", Claude.SONNET) ?: Claude.SONNET

    fun setSenseiModel(ctx: Context, model: String) {
        prefs(ctx).edit().putString("model_sensei", model).apply()
    }

    /** Traduzione italiana sotto le frasi di Misaki. */
    fun showTranslation(ctx: Context): Boolean = prefs(ctx).getBoolean("show_translation", true)

    fun setShowTranslation(ctx: Context, value: Boolean) {
        prefs(ctx).edit().putBoolean("show_translation", value).apply()
    }
}
