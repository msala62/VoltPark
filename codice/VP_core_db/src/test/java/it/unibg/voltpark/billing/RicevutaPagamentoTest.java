package it.unibg.voltpark.billing;

import it.unibg.voltpark.model.ProfiloRicarica;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class RicevutaPagamentoTest {

    private static final LocalDateTime ADESSO = LocalDateTime.of(2026, 12, 18, 15, 30);

    @Test
    void creazioneValidaConProfiloEV() {
        RicevutaPagamento ricevuta = new RicevutaPagamento(
                "REC-12345678", "EV-01", "AB123CD", ADESSO,
                90, 15.0, ProfiloRicarica.FAST, 5,
                3.00, 9.75, 1.00, 13.75);

        assertEquals("REC-12345678", ricevuta.idRicevuta());
        assertEquals("EV-01", ricevuta.codiceStallo());
        assertEquals("AB123CD", ricevuta.targaVeicolo());
        assertEquals(ADESSO, ricevuta.istanteEmissione());
        assertEquals(90, ricevuta.minutiSosta());
        assertEquals(15.0, ricevuta.kwhErogati(), 1e-6);
        assertEquals(ProfiloRicarica.FAST, ricevuta.profiloRicarica());
        assertTrue(ricevuta.getProfiloRicaricaOpzionale().isPresent());
        assertEquals(ProfiloRicarica.FAST, ricevuta.getProfiloRicaricaOpzionale().get());
        assertEquals(5, ricevuta.minutiOverstay());
        assertEquals(3.00, ricevuta.costoSosta(), 1e-6);
        assertEquals(9.75, ricevuta.costoEnergia(), 1e-6);
        assertEquals(1.00, ricevuta.penaleOverstay(), 1e-6);
        assertEquals(13.75, ricevuta.importoTotale(), 1e-6);
    }

    @Test
    void creazioneValidaSenzaProfiloPerStalloStandard() {
        RicevutaPagamento ricevuta = new RicevutaPagamento(
                "REC-00000001", "STD-01", "XY987ZT", ADESSO,
                60, 0.0, null, 0,
                1.50, 0.0, 0.0, 1.50);

        assertNull(ricevuta.profiloRicarica());
        assertTrue(ricevuta.getProfiloRicaricaOpzionale().isEmpty());
    }

    @Test
    void rifiutaCampiObbligatoriNulliOVuoti() {
        assertThrows(IllegalArgumentException.class, () ->
                new RicevutaPagamento(null, "STD-01", "AB123CD", ADESSO, 10, 0, null, 0, 0.25, 0, 0, 0.25));
        assertThrows(IllegalArgumentException.class, () ->
                new RicevutaPagamento("   ", "STD-01", "AB123CD", ADESSO, 10, 0, null, 0, 0.25, 0, 0, 0.25));
        assertThrows(IllegalArgumentException.class, () ->
                new RicevutaPagamento("REC-1", "", "AB123CD", ADESSO, 10, 0, null, 0, 0.25, 0, 0, 0.25));
        assertThrows(IllegalArgumentException.class, () ->
                new RicevutaPagamento("REC-1", "STD-01", " ", ADESSO, 10, 0, null, 0, 0.25, 0, 0, 0.25));
        assertThrows(IllegalArgumentException.class, () ->
                new RicevutaPagamento("REC-1", "STD-01", "AB123CD", null, 10, 0, null, 0, 0.25, 0, 0, 0.25));
    }

    @Test
    void rifiutaValoriNumericiNegativiONonFiniti() {
        assertThrows(IllegalArgumentException.class, () ->
                new RicevutaPagamento("REC-1", "STD-01", "AB123CD", ADESSO, -1, 0, null, 0, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new RicevutaPagamento("REC-1", "STD-01", "AB123CD", ADESSO, 0, 0, null, -5, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new RicevutaPagamento("REC-1", "EV-01", "AB123CD", ADESSO, 10, -0.1, ProfiloRicarica.ECO, 0, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new RicevutaPagamento("REC-1", "EV-01", "AB123CD", ADESSO, 10, Double.NaN, ProfiloRicarica.ECO, 0, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new RicevutaPagamento("REC-1", "STD-01", "AB123CD", ADESSO, 10, 0, null, 0, -1.0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new RicevutaPagamento("REC-1", "EV-01", "AB123CD", ADESSO, 10, 0, null, 0, 0, Double.POSITIVE_INFINITY, 0, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new RicevutaPagamento("REC-1", "EV-01", "AB123CD", ADESSO, 10, 0, null, 0, 0, 0, -0.2, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new RicevutaPagamento("REC-1", "STD-01", "AB123CD", ADESSO, 10, 0, null, 0, 0, 0, 0, -0.01));
    }
}
