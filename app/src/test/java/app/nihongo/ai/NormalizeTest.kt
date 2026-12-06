package app.nihongo.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class NormalizeTest {
    @Test
    fun togliGliAssistantInizialiEUnisceIRuoliUguali() {
        val out = Claude.normalize(
            listOf(
                Claude.Msg("assistant", "ciao"),
                Claude.Msg("user", "a"),
                Claude.Msg("user", "b"),
                Claude.Msg("assistant", "c"),
            )
        )
        assertEquals(listOf(Claude.Msg("user", "a\n\nb"), Claude.Msg("assistant", "c")), out)
    }

    @Test
    fun listaVuotaRestaVuota() {
        assertEquals(emptyList<Claude.Msg>(), Claude.normalize(emptyList()))
    }
}
