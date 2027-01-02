package it.unibg.voltpark.model;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Test di unita' per {@link Colonnina}: ciclo di vita di una sessione di
 * ricarica attraverso gli stati (pattern State) e notifiche alla rete
 * (pattern Observer).
 */
@DisplayName("Colonnina")
class ColonninaTest {

    private static final double DELTA = 1e-9;
    private static final LocalDateTime AVVIO = LocalDateTime.of(2027, 1, 10, 9, 0);

    private Colonnina colonnina;
    private List<String> notifiche;

    @BeforeEach
    void setUp() {
        colonnina = new Colonnina("COL-01");
        notifiche = new ArrayList<>();
        colonnina.addGridEventListener((id, motivo) -> notifiche.add(id + ":" + motivo));
    }

    private String stato() {
        return colonnina.getStatoCorrente().getNomeStato();
    }

    /** Avvia una sessione da 44 kWh al 50% e assegna 22 kW. */
    private void avviaA22kW(ProfiloRicarica profilo) {
        colonnina.configuraEAvviaSessione(44.0, 50.0, profilo, AVVIO);
        colonnina.getStatoCorrente().riprendiErogazione(colonnina, 22.0);
    }

    @Test
    @DisplayName("una colonnina nuova e' libera, a 0 kW e senza sessione")
    void statoIniziale() {
        assertAll(
                () -> assertEquals("COL-01", colonnina.getIdColonnina()),
                () -> assertEquals("LIBERA", stato()),
                () -> assertEquals(0.0, colonnina.getPotenzaAllocataKw(), DELTA),
                () -> assertEquals(0.0, colonnina.getSocPercentuale(), DELTA),
                () -> assertEquals(0.0, colonnina.getKwhTotaliErogati(), DELTA),
                () -> assertNull(colonnina.getTimestampAvvioRicarica()),
                () -> assertFalse(colonnina.richiedePotenza()));
    }

    @ParameterizedTest(name = "capacita'={0} kWh, SoC={1}%")
    @CsvSource({ "0, 50", "-10, 50", "50, -1", "50, 100", "NaN, 50", "50, NaN", "Infinity, 50" })
    @DisplayName("parametri batteria non validi: sessione rifiutata, colonnina resta libera")
    void parametriNonValidi(double capacita, double soc) {
        assertThrows(IllegalArgumentException.class,
                () -> colonnina.configuraEAvviaSessione(capacita, soc, ProfiloRicarica.ECO, AVVIO));
        assertEquals("LIBERA", stato());
        assertTrue(notifiche.isEmpty());
    }

    @Test
    @DisplayName("avvio della sessione: IN_EROGAZIONE e una notifica alla rete")
    void avvioSessione() {
        colonnina.configuraEAvviaSessione(60.0, 20.0, ProfiloRicarica.FAST, AVVIO);

        assertAll(
                () -> assertEquals("IN_EROGAZIONE", stato()),
                () -> assertTrue(colonnina.richiedePotenza()),
                () -> assertEquals(ProfiloRicarica.FAST, colonnina.getProfiloRicarica()),
                () -> assertEquals(20.0, colonnina.getSocPercentuale(), DELTA),
                () -> assertEquals(AVVIO, colonnina.getTimestampAvvioRicarica()),
                () -> assertEquals(List.of("COL-01:IN_EROGAZIONE"), notifiche));
    }

    @Test
    @DisplayName("listener null o gia' registrati vengono ignorati")
    void listenerDuplicatiENull() {
        GridEventListener listener = (id, motivo) -> notifiche.add("secondo");
        colonnina.addGridEventListener(listener);
        colonnina.addGridEventListener(listener);
        colonnina.addGridEventListener(null);

        colonnina.notificaCambiamentoRete();

        assertEquals(List.of("COL-01:LIBERA", "secondo"), notifiche);
    }

    @Test
    @DisplayName("la potenza allocata resta tra 0 e 22 kW")
    void limitiPotenza() {
        colonnina.setPotenzaAllocataKw(30.0);
        assertEquals(Colonnina.POTENZA_MASSIMA_NOMINALE_KW, colonnina.getPotenzaAllocataKw(), DELTA);

        colonnina.setPotenzaAllocataKw(-5.0);
        assertEquals(0.0, colonnina.getPotenzaAllocataKw(), DELTA);
    }

    @Test
    @DisplayName("erogazione: 22 kW per 30 minuti caricano 11 kWh")
    void erogazioneParziale() {
        avviaA22kW(ProfiloRicarica.ECO);

        colonnina.avanzaSimulazione(30);

        assertAll(
                () -> assertEquals(11.0, colonnina.getKwhTotaliErogati(), DELTA),
                () -> assertEquals(75.0, colonnina.getSocPercentuale(), DELTA),
                () -> assertEquals("IN_EROGAZIONE", stato()));
    }

    @Test
    @DisplayName("al 100% di SoC: CARICA_COMPLETATA, 0 kW e notifica alla rete")
    void caricaCompletata() {
        avviaA22kW(ProfiloRicarica.ECO);

        colonnina.avanzaSimulazione(90);

        assertAll(
                () -> assertEquals(22.0, colonnina.getKwhTotaliErogati(), DELTA),
                () -> assertEquals(100.0, colonnina.getSocPercentuale(), DELTA),
                () -> assertEquals("CARICA_COMPLETATA", stato()),
                () -> assertEquals(0.0, colonnina.getPotenzaAllocataKw(), DELTA),
                () -> assertFalse(colonnina.richiedePotenza()),
                () -> assertEquals(List.of("COL-01:IN_EROGAZIONE", "COL-01:CARICA_COMPLETATA"), notifiche));
    }

    @Test
    @DisplayName("dopo 15 minuti di tolleranza scatta l'occupazione abusiva")
    void tolleranzaEOverstay() {
        avviaA22kW(ProfiloRicarica.ECO);
        colonnina.avanzaSimulazione(60);
        assertEquals("CARICA_COMPLETATA", stato());

        colonnina.avanzaSimulazione(15);
        assertEquals("CARICA_COMPLETATA", stato());
        assertEquals(0, colonnina.getMinutiOverstay());

        colonnina.avanzaSimulazione(5);
        assertEquals("OCCUPAZIONE_ABUSIVA", stato());
        assertEquals(5, colonnina.getMinutiOverstay());

        colonnina.avanzaSimulazione(10);
        assertEquals(15, colonnina.getMinutiOverstay());
        assertEquals(30, colonnina.getMinutiPostCarica());
    }

    @Test
    @DisplayName("sospesa per sovraccarico: 0 kW, SoC fermo, poi riprende")
    void sospensioneERipresa() {
        avviaA22kW(ProfiloRicarica.ECO);

        colonnina.getStatoCorrente().sospendiPerSovraccarico(colonnina);
        colonnina.avanzaSimulazione(60);

        assertAll(
                () -> assertEquals("SOSPESA_PER_SOVRACCARICO", stato()),
                () -> assertEquals(0.0, colonnina.getPotenzaAllocataKw(), DELTA),
                () -> assertEquals(50.0, colonnina.getSocPercentuale(), DELTA),
                () -> assertTrue(colonnina.richiedePotenza()));

        colonnina.getStatoCorrente().riprendiErogazione(colonnina, 11.0);

        assertEquals("IN_EROGAZIONE", stato());
        assertEquals(11.0, colonnina.getPotenzaAllocataKw(), DELTA);
    }

    @Test
    @DisplayName("chiusura durante l'erogazione: torna libera, notifica e azzera la sessione")
    void chiusuraInErogazione() {
        avviaA22kW(ProfiloRicarica.FAST);
        colonnina.avanzaSimulazione(30);

        colonnina.chiudiSessione();

        assertAll(
                () -> assertEquals("LIBERA", stato()),
                () -> assertEquals(0.0, colonnina.getPotenzaAllocataKw(), DELTA),
                () -> assertEquals(0.0, colonnina.getKwhTotaliErogati(), DELTA),
                () -> assertEquals(0.0, colonnina.getSocPercentuale(), DELTA),
                () -> assertNull(colonnina.getTimestampAvvioRicarica()),
                () -> assertEquals(ProfiloRicarica.ECO, colonnina.getProfiloRicarica()),
                () -> assertEquals(List.of("COL-01:IN_EROGAZIONE", "COL-01:LIBERA"), notifiche));
    }

    @Test
    @DisplayName("chiusura a carica completata: torna libera senza nuova notifica (era gia' a 0 kW)")
    void chiusuraACaricaCompletata() {
        avviaA22kW(ProfiloRicarica.ECO);
        colonnina.avanzaSimulazione(60);
        int notificheFinoACompletamento = notifiche.size();

        colonnina.chiudiSessione();

        assertEquals("LIBERA", stato());
        assertEquals(notificheFinoACompletamento, notifiche.size());
    }

    @Test
    @DisplayName("energia nulla o negativa non cambia il SoC")
    void energiaNonPositivaIgnorata() {
        colonnina.configuraEAvviaSessione(50.0, 40.0, ProfiloRicarica.ECO, AVVIO);

        colonnina.incrementaEnergiaESoc(0.0);
        colonnina.incrementaEnergiaESoc(-3.0);

        assertEquals(40.0, colonnina.getSocPercentuale(), DELTA);
        assertEquals(0.0, colonnina.getKwhTotaliErogati(), DELTA);
    }

    @Test
    @DisplayName("manutenzione durante l'erogazione: FUORI_SERVIZIO, notifica e nessuna nuova sessione")
    void manutenzioneInErogazione() {
        avviaA22kW(ProfiloRicarica.ECO);

        colonnina.getStatoCorrente().impostaManutenzione(colonnina);

        assertAll(
                () -> assertEquals("FUORI_SERVIZIO", stato()),
                () -> assertEquals(0.0, colonnina.getPotenzaAllocataKw(), DELTA),
                () -> assertEquals(List.of("COL-01:IN_EROGAZIONE", "COL-01:FUORI_SERVIZIO"), notifiche));
        assertThrows(IllegalStateException.class,
                () -> colonnina.configuraEAvviaSessione(40.0, 10.0, ProfiloRicarica.FAST, AVVIO));
    }

    @ParameterizedTest(name = "SoC iniziale={0}%")
    @CsvSource({ "0", "99" })
    @DisplayName("SoC iniziale ai limiti dell'intervallo ammesso: la sessione parte")
    void socInizialeAiLimitiAmmessi(double soc) {
        colonnina.configuraEAvviaSessione(50.0, soc, ProfiloRicarica.ECO, AVVIO);

        assertEquals("IN_EROGAZIONE", stato());
        assertEquals(soc, colonnina.getSocPercentuale(), DELTA);
    }

    @Test
    @DisplayName("secondo avvio rifiutato durante l'erogazione: la sessione in corso non cambia")
    void avvioRifiutatoInErogazione() {
        avviaA22kW(ProfiloRicarica.FAST);
        colonnina.avanzaSimulazione(30);

        assertThrows(IllegalStateException.class,
                () -> colonnina.configuraEAvviaSessione(60.0, 10.0, ProfiloRicarica.ECO, AVVIO));

        assertAll(
                () -> assertEquals("IN_EROGAZIONE", stato()),
                () -> assertEquals(11.0, colonnina.getKwhTotaliErogati(), DELTA),
                () -> assertEquals(75.0, colonnina.getSocPercentuale(), DELTA),
                () -> assertEquals(ProfiloRicarica.FAST, colonnina.getProfiloRicarica()));
    }

    @Test
    @DisplayName("secondo avvio rifiutato in occupazione abusiva: i minuti di overstay restano")
    void avvioRifiutatoInOccupazioneAbusiva() {
        avviaA22kW(ProfiloRicarica.ECO);
        colonnina.avanzaSimulazione(60); // carica completata
        colonnina.avanzaSimulazione(45); // 15 minuti di tolleranza + 30 di overstay

        assertThrows(IllegalStateException.class,
                () -> colonnina.configuraEAvviaSessione(60.0, 10.0, ProfiloRicarica.FAST, AVVIO));

        assertAll(
                () -> assertEquals("OCCUPAZIONE_ABUSIVA", stato()),
                () -> assertEquals(30, colonnina.getMinutiOverstay()),
                () -> assertEquals(22.0, colonnina.getKwhTotaliErogati(), DELTA));
    }

    @Test
    @DisplayName("quando la rete viene avvisata dell'avvio, i dati della sessione ci sono gia'")
    void datiDisponibiliAllaNotificaDiAvvio() {
        List<ProfiloRicarica> profiliVistiDallaRete = new ArrayList<>();
        colonnina.addGridEventListener((id, motivo) -> profiliVistiDallaRete.add(colonnina.getProfiloRicarica()));

        colonnina.configuraEAvviaSessione(60.0, 20.0, ProfiloRicarica.FAST, AVVIO);

        assertEquals(List.of(ProfiloRicarica.FAST), profiliVistiDallaRete);
    }
}
