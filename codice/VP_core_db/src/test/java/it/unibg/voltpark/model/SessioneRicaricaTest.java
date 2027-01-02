package it.unibg.voltpark.model;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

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

    @ParameterizedTest(name = "{0} kWh dal {1}%: pieno dopo {2} incrementi da {3} kWh")
    @CsvSource({ "60, 45, 3, 11", "10, 6, 1, 11", "55, 0, 30, 1.8333333333333333" })
    @DisplayName("quando l'energia basta a riempire la batteria il SoC e' esattamente 100")
    void nessunResiduoDiArrotondamento(double capacita, double soc, int incrementi, double kwh) {
        SessioneRicarica ricarica = new SessioneRicarica(capacita, soc, ProfiloRicarica.ECO, AVVIO);
        for (int i = 0; i < incrementi; i++) {
            ricarica.incrementaEnergia(kwh);
        }
        assertTrue(ricarica.isCompletata(), "SoC = " + ricarica.getSocPercentuale());
    }

    @Test
    @DisplayName("se manca ancora energia la ricarica non risulta completata")
    void quasiPienaNonCompletata() {
        sessione.incrementaEnergia(19.999);
        assertFalse(sessione.isCompletata());
    }
}
