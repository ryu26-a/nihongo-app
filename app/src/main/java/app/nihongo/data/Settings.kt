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

    // --- Player ---
    fun playerFurigana(ctx: Context) = prefs(ctx).getBoolean("player_furigana", true)
    fun setPlayerFurigana(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("player_furigana", v).apply()

    fun playerTraduzione(ctx: Context) = prefs(ctx).getBoolean("player_traduzione", true)
    fun setPlayerTraduzione(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("player_traduzione", v).apply()

    fun playerPausaFrase(ctx: Context) = prefs(ctx).getBoolean("player_pausa_frase", false)
    fun setPlayerPausaFrase(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("player_pausa_frase", v).apply()

    fun playerVelocita(ctx: Context) = prefs(ctx).getFloat("player_velocita", 1f)
    fun setPlayerVelocita(ctx: Context, v: Float) = prefs(ctx).edit().putFloat("player_velocita", v).apply()

    /** Kanji nuovi al giorno nel ripasso (scelta di Giuseppe: 10; si cambia nelle Impostazioni). */
    fun kanjiAlGiorno(ctx: Context) = prefs(ctx).getInt("kanji_al_giorno", 10)
    fun setKanjiAlGiorno(ctx: Context, v: Int) = prefs(ctx).edit().putInt("kanji_al_giorno", v).apply()

    /** Interrogazione a voce: in basso "Tieni premuto e rispondi" e Misaki legge da sola le sue risposte. */
    fun modoVoce(ctx: Context) = prefs(ctx).getBoolean("modo_voce", false)
    fun setModoVoce(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("modo_voce", v).apply()

    /** Microfono italiano + giapponese: modello veloce (Whisper small) invece di quello preciso (Whisper medium). */
    fun microfonoVeloce(ctx: Context) = prefs(ctx).getBoolean("microfono_veloce", false)
    fun setMicrofonoVeloce(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("microfono_veloce", v).apply()

    /** In classe Misaki legge da sola le sue risposte (italiano e giapponese, ciascuno con la sua voce). */
    fun classeVoce(ctx: Context) = prefs(ctx).getBoolean("classe_voce", true)
    fun setClasseVoce(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("classe_voce", v).apply()

    // --- Voce di Misaki (scelta nel Controllo voce; null = non ancora scelta) ---
    fun misakiMotore(ctx: Context): String? = prefs(ctx).getString("misaki_motore", null)
    fun misakiVoceNome(ctx: Context): String? = prefs(ctx).getString("misaki_voce", null)
    fun setMisakiVoce(ctx: Context, motore: String, voce: String) =
        prefs(ctx).edit().putString("misaki_motore", motore).putString("misaki_voce", voce).apply()
}
