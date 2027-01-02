package it.unibg.voltpark.model;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Test di unita' per {@link SessioneRicarica}. I limiti di capacita' e SoC
 * sono gia' provati in {@link ColonninaTest}.
 */
@DisplayName("SessioneRicarica")
class SessioneRicaricaTest {

    private static final double DELTA = 1e-9;
    private static final LocalDateTime AVVIO = LocalDateTime.of(2027, 1, 10, 9, 0);

    private final SessioneRicarica sessione = new SessioneRicarica(40.0, 50.0, ProfiloRicarica.FAST, AVVIO);

    @Test
    @DisplayName("appena creata ha i dati ricevuti e i contatori a zero")
    void statoIniziale() {
        assertAll(
                () -> assertEquals(40.0, sessione.getCapacitaBatteriaKwh(), DELTA),
                () -> assertEquals(50.0, sessione.getSocPercentuale(), DELTA),
                () -> assertEquals(ProfiloRicarica.FAST, sessione.getProfilo()),
                () -> assertEquals(AVVIO, sessione.getIstanteAvvio()),
                () -> assertEquals(0.0, sessione.getKwhTotaliErogati(), DELTA),
                () -> assertEquals(0, sessione.getMinutiPostCarica()),
                () -> assertEquals(0, sessione.getMinutiOverstay()),
                () -> assertFalse(sessione.isCompletata()));
    }

    @Test
    @DisplayName("profilo e istante di avvio sono obbligatori")
    void profiloEIstanteObbligatori() {
        assertAll(
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new SessioneRicarica(50.0, 20.0, null, AVVIO)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new SessioneRicarica(50.0, 20.0, ProfiloRicarica.ECO, null)));
    }

    @Test
    @DisplayName("l'energia aumenta il SoC e si ferma al 100%")
    void energiaLimitataAlCentoPerCento() {
        sessione.incrementaEnergia(10.0);
        assertEquals(75.0, sessione.getSocPercentuale(), DELTA);
        assertFalse(sessione.isCompletata());

        sessione.incrementaEnergia(50.0); // ne mancano solo 10
        assertAll(
                () -> assertEquals(20.0, sessione.getKwhTotaliErogati(), DELTA),
                () -> assertEquals(100.0, sessione.getSocPercentuale(), DELTA),
                () -> assertTrue(sessione.isCompletata()));
    }
}
