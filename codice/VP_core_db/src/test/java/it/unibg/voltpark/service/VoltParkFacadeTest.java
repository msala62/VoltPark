package it.unibg.voltpark.service;

import it.unibg.voltpark.billing.RicevutaPagamento;
import it.unibg.voltpark.billing.StandardPricingStrategy;
import it.unibg.voltpark.grid.LoadBalancer;
import it.unibg.voltpark.grid.PriorityTierStrategy;
import it.unibg.voltpark.model.Colonnina;
import it.unibg.voltpark.model.ProfiloRicarica;
import it.unibg.voltpark.model.Stallo;
import it.unibg.voltpark.model.StalloEV;
import it.unibg.voltpark.model.StatoStallo;
import it.unibg.voltpark.persistence.H2RicevutaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class VoltParkFacadeTest {

    private static final LocalDateTime ORARIO_INIZIALE = LocalDateTime.of(2026, 12, 28, 9, 0);

    private VoltParkFacade facade;
    private H2RicevutaRepository repository;

    @BeforeEach
    void setUp() {
        String dbUrl = "jdbc:h2:mem:voltpark_facade_" + UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1";
        repository = new H2RicevutaRepository(dbUrl, "sa", "");
        facade = new VoltParkFacade(new LoadBalancer(), new StandardPricingStrategy(), repository, ORARIO_INIZIALE);
    }

    @Test
    void inizializzaDieciStalliESeiColonnineRegistrate() {
        List<Stallo> stalli = facade.getStalli();
        assertEquals(10, stalli.size());
        assertEquals(4, stalli.stream().filter(s -> !s.supportaRicaricaEV()).count());
        assertEquals(6, stalli.stream().filter(Stallo::supportaRicaricaEV).count());
        assertEquals(6, facade.getLoadBalancer().getColonnineRegistrate().size());
        assertEquals(ORARIO_INIZIALE, facade.getOrarioSimulato());
        assertTrue(facade.trovaStallo("STD-01").isPresent());
        assertTrue(facade.trovaStallo("ev-06").isPresent());
        assertTrue(facade.trovaStallo("INESISTENTE").isEmpty());
        assertTrue(facade.trovaStallo(" ").isEmpty());
        assertTrue(facade.trovaStallo(null).isEmpty());
    }

    @Test
    void costruttoreRifiutaDipendenzeNulle() {
        LoadBalancer lb = new LoadBalancer();
        StandardPricingStrategy ps = new StandardPricingStrategy();
        assertThrows(IllegalArgumentException.class, () -> new VoltParkFacade(null, ps, repository, ORARIO_INIZIALE));
        assertThrows(IllegalArgumentException.class, () -> new VoltParkFacade(lb, null, repository, ORARIO_INIZIALE));
        assertThrows(IllegalArgumentException.class, () -> new VoltParkFacade(lb, ps, null, ORARIO_INIZIALE));
        assertThrows(IllegalArgumentException.class, () -> new VoltParkFacade(lb, ps, repository, null));
    }

    @Test
    void prenotazioneIngressoEScadenzaAutomatica() {
        facade.prenotaStallo("EV-02", "ab123cd");
        Stallo ev02 = facade.trovaStallo("EV-02").orElseThrow();
        assertEquals(StatoStallo.PRENOTATO, ev02.getStato());
        assertEquals("PRENOTATA", ((StalloEV) ev02).getColonnina().getStatoCorrente().getNomeStato());

        // Doppia prenotazione per la stessa targa rifiutata
        assertThrows(IllegalStateException.class, () -> facade.prenotaStallo("EV-03", "AB123CD"));

        // Ingresso con targa prenotata assegna esattamente EV-02
        Stallo assegnato = facade.registraIngresso("ab123cd", true);
        assertEquals("EV-02", assegnato.getCodice());
        assertEquals(StatoStallo.OCCUPATO, assegnato.getStato());

        // Prenotazione su STD-01 che scade dopo 31 minuti
        facade.prenotaStallo("STD-01", "ZZ999YY");
        facade.avanzaTempoSimulato(31);
        assertEquals(StatoStallo.LIBERO, facade.trovaStallo("STD-01").orElseThrow().getStato());
        assertEquals(ORARIO_INIZIALE.plusMinutes(31), facade.getOrarioSimulato());
    }

    @Test
    void flussoCompletoStalloStandardEStoricoH2() {
        Stallo stallo = facade.registraIngresso("AA111BB", false);
        assertEquals("STD-01", stallo.getCodice());
        assertThrows(IllegalStateException.class, () -> facade.registraIngresso("aa111bb", false));

        facade.avanzaTempoSimulato(60);
        RicevutaPagamento ricevuta = facade.effettuaCheckout("STD-01");

        assertEquals("STD-01", ricevuta.codiceStallo());
        assertEquals("AA111BB", ricevuta.targaVeicolo());
        assertEquals(60, ricevuta.minutiSosta());
        assertEquals(1.50, ricevuta.costoSosta(), 1e-9);
        assertEquals(0.0, ricevuta.costoEnergia(), 1e-9);
        assertEquals(1.50, ricevuta.importoTotale(), 1e-9);
        assertNull(ricevuta.profiloRicarica());
        assertEquals(StatoStallo.LIBERO, stallo.getStato());

        List<RicevutaPagamento> storico = facade.getStoricoRicevute();
        assertEquals(1, storico.size());
        assertEquals(ricevuta, storico.get(0));
    }

    @Test
    void flussoCompletoRicaricaEVLoadBalancingOverstayECheckout() {
        Stallo ev1 = facade.registraIngresso("EV001EC", true);
        Stallo ev2 = facade.registraIngresso("EV002FA", true);

        // PriorityTier + Pmax=10 kW, Pmin=6 kW -> puo' servire solo 1 colonnina (FAST vince su ECO)
        facade.cambiaStrategiaBilanciamento(new PriorityTierStrategy());
        facade.aggiornaSogliaMinimaRete(6.0);
        facade.aggiornaPotenzaMassimaRete(10.0);

        facade.avviaRicarica(ev1.getCodice(), 50.0, 50.0, ProfiloRicarica.ECO);
        facade.avviaRicarica(ev2.getCodice(), 20.0, 50.0, ProfiloRicarica.FAST);

        Colonnina col1 = ((StalloEV) ev1).getColonnina();
        Colonnina col2 = ((StalloEV) ev2).getColonnina();
        assertEquals("SOSPESA_PER_SOVRACCARICO", col1.getStatoCorrente().getNomeStato());
        assertEquals(0.0, col1.getPotenzaAllocataKw(), 1e-6);
        assertEquals("IN_EROGAZIONE", col2.getStatoCorrente().getNomeStato());
        assertEquals(10.0, col2.getPotenzaAllocataKw(), 1e-6);

        // 60 minuti: ev2 completa i 10 kWh mancanti (SoC 100%) -> libera rete -> ev1 si riattiva a 10 kW!
        facade.avanzaTempoSimulato(60);
        assertEquals("CARICA_COMPLETATA", col2.getStatoCorrente().getNomeStato());
        assertEquals("IN_EROGAZIONE", col1.getStatoCorrente().getNomeStato());
        assertEquals(10.0, col1.getPotenzaAllocataKw(), 1e-6);

        // Altri 25 minuti: ev2 supera i 15 min di grazia -> 10 min di overstay (2.00 EUR)
        facade.avanzaTempoSimulato(25);
        assertEquals("OCCUPAZIONE_ABUSIVA", col2.getStatoCorrente().getNomeStato());
        assertEquals(10, col2.getMinutiOverstay());

        RicevutaPagamento recEv2 = facade.effettuaCheckout(ev2.getCodice());
        // Sosta EV2: 85 min * 2.00/60 = 2.83 EUR; Energia: 10 kWh * 0.65 = 6.50 EUR; Overstay: 10 * 0.20 = 2.00 EUR
        assertEquals(2.83, recEv2.costoSosta(), 1e-9);
        assertEquals(6.50, recEv2.costoEnergia(), 1e-9);
        assertEquals(2.00, recEv2.penaleOverstay(), 1e-9);
        assertEquals(11.33, recEv2.importoTotale(), 1e-9);
        assertEquals(StatoStallo.LIBERO, ev2.getStato());
        assertEquals("LIBERA", col2.getStatoCorrente().getNomeStato());
        assertEquals(1, facade.getStoricoRicevute().size());
    }

    @Test
    void manutenzioneStalloEControlliErrori() {
        facade.impostaManutenzioneStallo("STD-01", true);
        assertEquals(StatoStallo.FUORI_SERVIZIO, facade.trovaStallo("STD-01").orElseThrow().getStato());

        facade.impostaManutenzioneStallo("STD-01", false);
        assertEquals(StatoStallo.LIBERO, facade.trovaStallo("STD-01").orElseThrow().getStato());

        // Avvio ricarica su stallo standard o libero rifiutato
        facade.registraIngresso("ST001AA", false);
        assertThrows(IllegalArgumentException.class,
                () -> facade.avviaRicarica("STD-01", 50.0, 20.0, ProfiloRicarica.ECO));
        assertThrows(IllegalStateException.class,
                () -> facade.avviaRicarica("EV-01", 50.0, 20.0, ProfiloRicarica.ECO));
        assertThrows(IllegalArgumentException.class,
                () -> facade.avviaRicarica("EV-01", 50.0, 20.0, null));

        // Checkout su stallo libero o inesistente rifiutato
        assertThrows(IllegalStateException.class, () -> facade.effettuaCheckout("EV-01"));
        assertThrows(IllegalArgumentException.class, () -> facade.effettuaCheckout("NO-99"));

        // Avanzamento tempo non positivo rifiutato
        assertThrows(IllegalArgumentException.class, () -> facade.avanzaTempoSimulato(0));
        assertThrows(IllegalArgumentException.class, () -> facade.avanzaTempoSimulato(-5));

        // Targa vuota rifiutata
        assertThrows(IllegalArgumentException.class, () -> facade.registraIngresso("  ", false));
    }

    @Test
    void parcheggioStandardPienoRifiutaNuoviIngressi() {
        facade.registraIngresso("S1", false);
        facade.registraIngresso("S2", false);
        facade.registraIngresso("S3", false);
        facade.registraIngresso("S4", false);

        assertThrows(IllegalStateException.class, () -> facade.registraIngresso("S5", false));
    }

    // Rete da 20 kW: due auto in carica ricevono 10 kW ciascuna. In 30 minuti una finisce,
    // l'altra deve ricevere 10 kW * 0,5 h = 5 kWh qualunque sia l'ordine degli stalli.

    @Test
    void seFinisceLaPrimaLaSecondaAvanzaConLaPotenzaCheAveva() {
        preparaDueAutoConReteDa20Kw();
        facade.avviaRicarica("EV-01", 10.0, 50.0, ProfiloRicarica.ECO);
        facade.avviaRicarica("EV-02", 100.0, 50.0, ProfiloRicarica.ECO);

        verificaMezzOraDiCarica(colonnina("EV-01"), colonnina("EV-02"));
    }

    @Test
    void seFinisceLaSecondaLaPrimaAvanzaConLaPotenzaCheAveva() {
        preparaDueAutoConReteDa20Kw();
        facade.avviaRicarica("EV-01", 100.0, 50.0, ProfiloRicarica.ECO);
        facade.avviaRicarica("EV-02", 10.0, 50.0, ProfiloRicarica.ECO);

        verificaMezzOraDiCarica(colonnina("EV-02"), colonnina("EV-01"));
    }

    @Test
    void colonninaSospesaRiprendeSenzaEnergiaPerIlTempoGiaPassato() {
        // Pmax 10 e Pmin 6: carica solo EV-01 (FAST), EV-02 (ECO) resta sospesa
        facade.registraIngresso("AA111AA", true);
        facade.registraIngresso("BB222BB", true);
        facade.cambiaStrategiaBilanciamento(new PriorityTierStrategy());
        facade.aggiornaSogliaMinimaRete(6.0);
        facade.aggiornaPotenzaMassimaRete(10.0);
        facade.avviaRicarica("EV-01", 10.0, 50.0, ProfiloRicarica.FAST);
        facade.avviaRicarica("EV-02", 100.0, 50.0, ProfiloRicarica.ECO);
        Colonnina sospesa = colonnina("EV-02");
        assertEquals("SOSPESA_PER_SOVRACCARICO", sospesa.getStatoCorrente().getNomeStato());

        facade.avanzaTempoSimulato(30);

        assertEquals("IN_EROGAZIONE", sospesa.getStatoCorrente().getNomeStato());
        assertEquals(10.0, sospesa.getPotenzaAllocataKw(), 1e-9);
        assertEquals(0.0, sospesa.getKwhTotaliErogati(), 1e-9);
    }

    @Test
    void ricaricaParteAllOrarioSimulato() {
        facade.registraIngresso("AA111AA", true);
        facade.avanzaTempoSimulato(10);

        facade.avviaRicarica("EV-01", 60.0, 20.0, ProfiloRicarica.ECO);

        assertEquals(facade.getOrarioSimulato(), colonnina("EV-01").getTimestampAvvioRicarica());
    }

    @Test
    void secondoAvvioRifiutatoNonCambiaLaRicevuta() {
        facade.registraIngresso("AA111AA", true);
        facade.avviaRicarica("EV-01", 44.0, 50.0, ProfiloRicarica.FAST);
        facade.avanzaTempoSimulato(30); // 22 kW per mezz'ora = 11 kWh

        assertThrows(IllegalStateException.class,
                () -> facade.avviaRicarica("EV-01", 60.0, 10.0, ProfiloRicarica.ECO));

        RicevutaPagamento ricevuta = facade.effettuaCheckout("EV-01");
        assertEquals(ProfiloRicarica.FAST, ricevuta.profiloRicarica());
        assertEquals(7.15, ricevuta.costoEnergia(), 1e-9); // 11 kWh * 0,65
    }

    @Test
    void targaConSpaziRiconosciutaComeLaStessaAuto() {
        facade.prenotaStallo("STD-02", "AB 123 CD");

        Stallo stallo = facade.registraIngresso("ab123cd", false);

        assertEquals("STD-02", stallo.getCodice());
        assertThrows(IllegalStateException.class, () -> facade.registraIngresso("AB 123 CD", false));
    }

    @Test
    void checkoutDuranteLaRicaricaLiberaPotenzaPerLeAltre() {
        preparaDueAutoConReteDa20Kw();
        facade.avviaRicarica("EV-01", 60.0, 20.0, ProfiloRicarica.ECO);
        facade.avviaRicarica("EV-02", 60.0, 20.0, ProfiloRicarica.ECO);
        assertEquals(10.0, colonnina("EV-02").getPotenzaAllocataKw(), 1e-9);

        facade.effettuaCheckout("EV-01");

        assertEquals(20.0, colonnina("EV-02").getPotenzaAllocataKw(), 1e-9);
    }

    @Test
    void seIlSalvataggioFallisceLoStalloRestaOccupato() {
        H2RicevutaRepository nonSalva = new H2RicevutaRepository("jdbc:h2:mem:", "sa", "") {
            @Override
            public void salva(RicevutaPagamento ricevuta) {
                throw new IllegalStateException("Database non disponibile.");
            }
        };
        facade = new VoltParkFacade(new LoadBalancer(), new StandardPricingStrategy(), nonSalva, ORARIO_INIZIALE);
        facade.registraIngresso("AA111AA", true);
        facade.avviaRicarica("EV-01", 60.0, 20.0, ProfiloRicarica.FAST);
        facade.avanzaTempoSimulato(30);

        assertThrows(IllegalStateException.class, () -> facade.effettuaCheckout("EV-01"));

        // niente ricevuta, quindi l'auto e i dati della ricarica devono restare
        assertEquals(StatoStallo.OCCUPATO, facade.trovaStallo("EV-01").orElseThrow().getStato());
        assertEquals(11.0, colonnina("EV-01").getKwhTotaliErogati(), 1e-9);
    }

    private void preparaDueAutoConReteDa20Kw() {
        facade.aggiornaPotenzaMassimaRete(20.0);
        facade.registraIngresso("AA111AA", true); // EV-01
        facade.registraIngresso("BB222BB", true); // EV-02
    }

    private void verificaMezzOraDiCarica(Colonnina cheFinisce, Colonnina cheContinua) {
        assertEquals(10.0, cheFinisce.getPotenzaAllocataKw(), 1e-9);
        assertEquals(10.0, cheContinua.getPotenzaAllocataKw(), 1e-9);

        facade.avanzaTempoSimulato(30);

        assertEquals("CARICA_COMPLETATA", cheFinisce.getStatoCorrente().getNomeStato());
        assertEquals(5.0, cheFinisce.getKwhTotaliErogati(), 1e-9);
        assertEquals(5.0, cheContinua.getKwhTotaliErogati(), 1e-9);
        // la potenza liberata vale dal prossimo avanzamento
        assertEquals(20.0, cheContinua.getPotenzaAllocataKw(), 1e-9);
    }

    private Colonnina colonnina(String codiceStallo) {
        return ((StalloEV) facade.trovaStallo(codiceStallo).orElseThrow()).getColonnina();
    }
}
