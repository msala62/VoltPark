package it.unibg.voltpark.billing;

import it.unibg.voltpark.grid.LoadBalancer;
import it.unibg.voltpark.model.Colonnina;
import it.unibg.voltpark.model.ProfiloRicarica;
import it.unibg.voltpark.model.StalloEV;
import it.unibg.voltpark.model.StalloStandard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class StandardPricingStrategyTest {

    private static final LocalDateTime ADESSO = LocalDateTime.of(2026, 12, 18, 16, 0);
    private StandardPricingStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new StandardPricingStrategy();
    }

    @Test
    void nomeTariffaEStandard() {
        assertEquals("STANDARD", strategy.getNomeTariffa());
        assertEquals(0.20, StandardPricingStrategy.PENALE_OVERSTAY_PER_MINUTO, 1e-9);
    }

    @Test
    void rifiutaParametriNulli() {
        StalloStandard stallo = new StalloStandard("STD-01");
        stallo.occupa("AA111BB");

        assertThrows(IllegalArgumentException.class, () -> strategy.calcolaRicevuta(null, ADESSO));
        assertThrows(IllegalArgumentException.class, () -> strategy.calcolaRicevuta(stallo, null));
    }

    @Test
    void rifiutaStalloNonOccupato() {
        StalloStandard libero = new StalloStandard("STD-01");
        assertThrows(IllegalStateException.class, () -> strategy.calcolaRicevuta(libero, ADESSO));

        StalloStandard prenotato = new StalloStandard("STD-02");
        prenotato.prenota("AA111BB", ADESSO, 30);
        assertThrows(IllegalStateException.class, () -> strategy.calcolaRicevuta(prenotato, ADESSO));

        StalloStandard fuoriServizio = new StalloStandard("STD-03");
        fuoriServizio.mettiFuoriServizio();
        assertThrows(IllegalStateException.class, () -> strategy.calcolaRicevuta(fuoriServizio, ADESSO));
    }

    @Test
    void calcoloRicevutaStalloStandard() {
        StalloStandard stallo = new StalloStandard("STD-01");
        stallo.occupa("AB123CD");
        stallo.avanzaTempoSosta(90);

        RicevutaPagamento ricevuta = strategy.calcolaRicevuta(stallo, ADESSO);

        assertTrue(ricevuta.idRicevuta().startsWith("REC-"));
        assertEquals("STD-01", ricevuta.codiceStallo());
        assertEquals("AB123CD", ricevuta.targaVeicolo());
        assertEquals(ADESSO, ricevuta.istanteEmissione());
        assertEquals(90, ricevuta.minutiSosta());
        assertEquals(0.0, ricevuta.kwhErogati(), 1e-9);
        assertNull(ricevuta.profiloRicarica());
        assertEquals(0, ricevuta.minutiOverstay());
        assertEquals(2.25, ricevuta.costoSosta(), 1e-9);
        assertEquals(0.0, ricevuta.costoEnergia(), 1e-9);
        assertEquals(0.0, ricevuta.penaleOverstay(), 1e-9);
        assertEquals(2.25, ricevuta.importoTotale(), 1e-9);
    }

    @Test
    void calcoloRicevutaStalloStandardSostaZeroMinuti() {
        StalloStandard stallo = new StalloStandard("STD-02");
        stallo.occupa("CC222DD");

        RicevutaPagamento ricevuta = strategy.calcolaRicevuta(stallo, ADESSO);

        assertEquals(0, ricevuta.minutiSosta());
        assertEquals(0.0, ricevuta.costoSosta(), 1e-9);
        assertEquals(0.0, ricevuta.importoTotale(), 1e-9);
    }

    @Test
    void calcoloRicevutaStalloEVSenzaRicaricaAvviata() {
        Colonnina colonnina = new Colonnina("COL-01");
        StalloEV stallo = new StalloEV("EV-01", colonnina);
        stallo.occupa("EV001AA");
        stallo.avanzaTempoSosta(60);

        RicevutaPagamento ricevuta = strategy.calcolaRicevuta(stallo, ADESSO);

        assertEquals("EV-01", ricevuta.codiceStallo());
        assertEquals(60, ricevuta.minutiSosta());
        assertEquals(0.0, ricevuta.kwhErogati(), 1e-9);
        assertNull(ricevuta.profiloRicarica());
        assertEquals(0, ricevuta.minutiOverstay());
        assertEquals(2.00, ricevuta.costoSosta(), 1e-9);
        assertEquals(0.0, ricevuta.costoEnergia(), 1e-9);
        assertEquals(0.0, ricevuta.penaleOverstay(), 1e-9);
        assertEquals(2.00, ricevuta.importoTotale(), 1e-9);
    }

    @Test
    void calcoloRicevutaStalloEVProfiloEcoSenzaOverstay() {
        Colonnina colonnina = new Colonnina("COL-01");
        StalloEV stallo = new StalloEV("EV-01", colonnina);
        stallo.occupa("EV100EC");
        colonnina.configuraEAvviaSessione(50.0, 20.0, ProfiloRicarica.ECO, ADESSO);
        colonnina.setPotenzaAllocataKw(10.0);

        // 60 minuti a 10 kW = 10.0 kWh; ECO = 0.45 EUR/kWh -> 4.50 EUR; sosta = 2.00 EUR
        stallo.avanzaTempoSosta(60);
        colonnina.avanzaSimulazione(60);

        RicevutaPagamento ricevuta = strategy.calcolaRicevuta(stallo, ADESSO);

        assertEquals(60, ricevuta.minutiSosta());
        assertEquals(10.0, ricevuta.kwhErogati(), 1e-6);
        assertEquals(ProfiloRicarica.ECO, ricevuta.profiloRicarica());
        assertEquals(0, ricevuta.minutiOverstay());
        assertEquals(2.00, ricevuta.costoSosta(), 1e-9);
        assertEquals(4.50, ricevuta.costoEnergia(), 1e-9);
        assertEquals(0.0, ricevuta.penaleOverstay(), 1e-9);
        assertEquals(6.50, ricevuta.importoTotale(), 1e-9);
    }

    @Test
    void calcoloRicevutaStalloEVProfiloFastConOverstay() {
        Colonnina colonnina = new Colonnina("COL-02");
        LoadBalancer lb = new LoadBalancer();
        lb.registraColonnina(colonnina);

        StalloEV stallo = new StalloEV("EV-02", colonnina);
        stallo.occupa("EV200FA");
        // Batteria 40 kWh al 50% -> mancano 20.0 kWh; con 1 sola colonnina lb alloca 22 kW
        colonnina.configuraEAvviaSessione(40.0, 50.0, ProfiloRicarica.FAST, ADESSO);

        // 60 min: carica completa a 20.0 kWh (passa a CARICA_COMPLETATA)
        stallo.avanzaTempoSosta(60);
        colonnina.avanzaSimulazione(60);
        assertEquals("CARICA_COMPLETATA", colonnina.getStatoCorrente().getNomeStato());

        // +15 min: dentro il grace period -> nessun overstay
        stallo.avanzaTempoSosta(15);
        colonnina.avanzaSimulazione(15);
        assertEquals(0, colonnina.getMinutiOverstay());

        // +15 min: oltre il grace period -> 15 minuti di overstay (15 * 0.20 = 3.00 EUR)
        stallo.avanzaTempoSosta(15);
        colonnina.avanzaSimulazione(15);
        assertEquals("OCCUPAZIONE_ABUSIVA", colonnina.getStatoCorrente().getNomeStato());
        assertEquals(15, colonnina.getMinutiOverstay());

        RicevutaPagamento ricevuta = strategy.calcolaRicevuta(stallo, ADESSO);

        // Sosta: 90 min * 2.00/60 = 3.00 EUR
        // Energia: 20.0 kWh * 0.65 = 13.00 EUR
        // Overstay: 15 min * 0.20 = 3.00 EUR
        // Totale: 19.00 EUR
        assertEquals(90, ricevuta.minutiSosta());
        assertEquals(20.0, ricevuta.kwhErogati(), 1e-6);
        assertEquals(ProfiloRicarica.FAST, ricevuta.profiloRicarica());
        assertEquals(15, ricevuta.minutiOverstay());
        assertEquals(3.00, ricevuta.costoSosta(), 1e-9);
        assertEquals(13.00, ricevuta.costoEnergia(), 1e-9);
        assertEquals(3.00, ricevuta.penaleOverstay(), 1e-9);
        assertEquals(19.00, ricevuta.importoTotale(), 1e-9);
    }

    @Test
    void arrotondamentoCentesimiEInvarianteSomma() {
        Colonnina colonnina = new Colonnina("COL-03");
        StalloEV stallo = new StalloEV("EV-03", colonnina);
        stallo.occupa("EV300AR");
        colonnina.configuraEAvviaSessione(10.0, 90.0, ProfiloRicarica.ECO, ADESSO);
        colonnina.setPotenzaAllocataKw(10.0);

        // 20 min di sosta EV -> 20/60 * 2.00 = 0.6666... -> 0.67 EUR
        // 1.0 kWh erogato a 0.45 -> 0.45 EUR (carica completata nei primi 6 min)
        stallo.avanzaTempoSosta(20);
        colonnina.avanzaSimulazione(6);
        // 15 min grazia + 3 min overstay (3 * 0.20 = 0.60 EUR senza deriva floating point)
        colonnina.avanzaSimulazione(15);
        colonnina.avanzaSimulazione(3);

        RicevutaPagamento ricevuta = strategy.calcolaRicevuta(stallo, ADESSO);

        assertEquals(0.67, ricevuta.costoSosta(), 1e-9);
        assertEquals(0.45, ricevuta.costoEnergia(), 1e-9);
        assertEquals(0.60, ricevuta.penaleOverstay(), 1e-9);
        assertEquals(1.72, ricevuta.importoTotale(), 1e-9);
    }

    @Test
    void generaIdentificativiUnivociPerRicevuteConsecutive() {
        StalloStandard stallo = new StalloStandard("STD-04");
        stallo.occupa("ZZ999YY");
        stallo.avanzaTempoSosta(30);

        RicevutaPagamento r1 = strategy.calcolaRicevuta(stallo, ADESSO);
        RicevutaPagamento r2 = strategy.calcolaRicevuta(stallo, ADESSO.plusMinutes(1));

        assertNotEquals(r1.idRicevuta(), r2.idRicevuta());
    }

    @ParameterizedTest(name = "{0} minuti: {1} EUR")
    @CsvSource({ "9, 0.23", "11, 0.28", "21, 0.53", "57, 1.43", "60, 1.50" })
    void mezzoCentesimoArrotondatoPerEccesso(int minuti, double costoAtteso) {
        StalloStandard stallo = new StalloStandard("STD-01");
        stallo.occupa("AB123CD");
        stallo.avanzaTempoSosta(minuti);

        assertEquals(costoAtteso, strategy.calcolaRicevuta(stallo, ADESSO).costoSosta(), 1e-9);
    }

    @Test
    void mezzoCentesimoDiEnergiaArrotondatoPerEccesso() {
        Colonnina colonnina = new Colonnina("COL-01");
        StalloEV stallo = new StalloEV("EV-01", colonnina);
        stallo.occupa("EV001AA");
        colonnina.configuraEAvviaSessione(50.0, 20.0, ProfiloRicarica.ECO, ADESSO);
        colonnina.setPotenzaAllocataKw(3.3);
        colonnina.avanzaSimulazione(60);

        // 3,3 kWh * 0,45 = 1,485 EUR
        assertEquals(1.49, strategy.calcolaRicevuta(stallo, ADESSO).costoEnergia(), 1e-9);
    }
}
