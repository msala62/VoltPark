package it.unibg.voltpark.state;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Test di unita' dei 7 stati della colonnina (pattern State), presi uno alla
 * volta. Al posto della vera {@code Colonnina} si usa uno stub di
 * {@link ColonninaContext}: cosi' i test non dipendono dal package model e
 * verificano solo la logica di ciascuno stato.
 */
@DisplayName("Stati della colonnina")
class StatiColonninaTest {

    private static final double DELTA = 1e-9;
    private static final double GRAZIA = 15.0;

    /** Stub del contesto: memorizza stato, potenza, contatori e notifiche. */
    private static final class ContestoFinto implements ColonninaContext {
        StatoColonnina stato;
        double potenzaKw;
        double soc;
        int minutiPostCarica;
        int minutiOverstay;
        int notifiche;

        ContestoFinto(StatoColonnina statoIniziale, double potenzaKw) {
            this.stato = statoIniziale;
            this.potenzaKw = potenzaKw;
        }

        String nomeStato() { return stato.getNomeStato(); }

        @Override public String getIdColonnina() { return "COL-TEST"; }
        @Override public double getPotenzaAllocataKw() { return potenzaKw; }
        @Override public void setPotenzaAllocataKw(double kw) { potenzaKw = kw; }
        @Override public double getSocPercentuale() { return soc; }
        @Override public void incrementaEnergiaESoc(double kwhErogati) { soc += kwhErogati; }
        @Override public int getMinutiPostCarica() { return minutiPostCarica; }
        @Override public void incrementaMinutiPostCarica(int minuti) { minutiPostCarica += minuti; }
        @Override public int getMinutiOverstay() { return minutiOverstay; }
        @Override public void incrementaMinutiOverstay(int minuti) { minutiOverstay += minuti; }
        @Override public void setStatoCorrente(StatoColonnina nuovoStato) { stato = nuovoStato; }
        @Override public void notificaCambiamentoRete() { notifiche++; }
    }

    // ---------------------------------------------------------------- LIBERA

    @Test
    @DisplayName("LIBERA: prenota, va in manutenzione e ignora il tempo, senza notifiche")
    void liberaTransizioniAmmesse() {
        ContestoFinto ctx = new ContestoFinto(new StatoLibera(), 0.0);
        ctx.stato.avanzaTempo(ctx, 30, GRAZIA);
        ctx.stato.terminaSessione(ctx);
        assertEquals("LIBERA", ctx.nomeStato());

        ctx.stato.prenota(ctx);
        assertEquals("PRENOTATA", ctx.nomeStato());

        ContestoFinto ctx2 = new ContestoFinto(new StatoLibera(), 0.0);
        ctx2.stato.impostaManutenzione(ctx2);
        assertEquals("FUORI_SERVIZIO", ctx2.nomeStato());

        assertEquals(0, ctx.notifiche + ctx2.notifiche);
    }

    @Test
    @DisplayName("LIBERA: non si puo' sospendere ne' riprendere l'erogazione")
    void liberaOperazioniNonAmmesse() {
        ContestoFinto ctx = new ContestoFinto(new StatoLibera(), 0.0);
        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.sospendiPerSovraccarico(ctx)),
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.riprendiErogazione(ctx, 11.0)));
    }

    // ------------------------------------------------------------- PRENOTATA

    @Test
    @DisplayName("PRENOTATA: avvio ricarica con notifica oppure annullamento verso LIBERA")
    void prenotataTransizioniAmmesse() {
        ContestoFinto avvio = new ContestoFinto(new StatoPrenotata(), 0.0);
        avvio.stato.avviaRicarica(avvio);
        assertEquals("IN_EROGAZIONE", avvio.nomeStato());
        assertEquals(1, avvio.notifiche);

        ContestoFinto annullo = new ContestoFinto(new StatoPrenotata(), 0.0);
        annullo.stato.avanzaTempo(annullo, 40, GRAZIA);
        assertEquals("PRENOTATA", annullo.nomeStato());
        annullo.stato.terminaSessione(annullo);
        assertEquals("LIBERA", annullo.nomeStato());
        assertEquals(0, annullo.notifiche);

        ContestoFinto guasto = new ContestoFinto(new StatoPrenotata(), 0.0);
        guasto.stato.impostaManutenzione(guasto);
        assertEquals("FUORI_SERVIZIO", guasto.nomeStato());
    }

    @Test
    @DisplayName("PRENOTATA: niente doppia prenotazione, sospensione o ripresa")
    void prenotataOperazioniNonAmmesse() {
        ContestoFinto ctx = new ContestoFinto(new StatoPrenotata(), 0.0);
        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.prenota(ctx)),
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.sospendiPerSovraccarico(ctx)),
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.riprendiErogazione(ctx, 11.0)));
    }

    // --------------------------------------------------------- IN_EROGAZIONE

    @Test
    @DisplayName("IN_EROGAZIONE: non si prenota e non si avvia una seconda ricarica")
    void inErogazioneOperazioniNonAmmesse() {
        ContestoFinto ctx = new ContestoFinto(new StatoInErogazione(), 22.0);
        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.prenota(ctx)),
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.avviaRicarica(ctx)));
    }

    @Test
    @DisplayName("IN_EROGAZIONE: sotto il 100% resta in erogazione e aggiorna l'energia")
    void inErogazioneSottoIlCento() {
        ContestoFinto ctx = new ContestoFinto(new StatoInErogazione(), 22.0);
        ctx.stato.avanzaTempo(ctx, 30, GRAZIA);

        assertEquals("IN_EROGAZIONE", ctx.nomeStato());
        assertEquals(11.0, ctx.soc, DELTA); // lo stub somma i kWh: 22 kW x 0,5 h
        assertEquals(0, ctx.notifiche);
    }

    // ---------------------------------------------- SOSPESA_PER_SOVRACCARICO

    @Test
    @DisplayName("SOSPESA: resta a 0 kW; chiusura e manutenzione notificano la rete")
    void sospesaTransizioniAmmesse() {
        ContestoFinto ctx = new ContestoFinto(new StatoSospesaSovraccarico(), 5.0);
        ctx.stato.sospendiPerSovraccarico(ctx);
        assertEquals("SOSPESA_PER_SOVRACCARICO", ctx.nomeStato());
        assertEquals(0.0, ctx.potenzaKw, DELTA);

        ctx.stato.terminaSessione(ctx);
        assertEquals("LIBERA", ctx.nomeStato());
        assertEquals(1, ctx.notifiche);

        ContestoFinto guasto = new ContestoFinto(new StatoSospesaSovraccarico(), 0.0);
        guasto.stato.impostaManutenzione(guasto);
        assertEquals("FUORI_SERVIZIO", guasto.nomeStato());
        assertEquals(1, guasto.notifiche);
    }

    @Test
    @DisplayName("SOSPESA: non si prenota e non si avvia una nuova ricarica")
    void sospesaOperazioniNonAmmesse() {
        ContestoFinto ctx = new ContestoFinto(new StatoSospesaSovraccarico(), 0.0);
        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.prenota(ctx)),
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.avviaRicarica(ctx)));
    }

    // ----------------------------------------------------- CARICA_COMPLETATA

    @Test
    @DisplayName("CARICA_COMPLETATA: non assorbe potenza e torna libera senza notifica")
    void caricaCompletataTransizioniAmmesse() {
        ContestoFinto ctx = new ContestoFinto(new StatoCaricaCompletata(), 0.0);
        ctx.stato.riprendiErogazione(ctx, 22.0);
        ctx.stato.sospendiPerSovraccarico(ctx);
        assertEquals(0.0, ctx.potenzaKw, DELTA);
        assertEquals("CARICA_COMPLETATA", ctx.nomeStato());

        ctx.stato.terminaSessione(ctx);
        assertEquals("LIBERA", ctx.nomeStato());
        assertEquals(0, ctx.notifiche);

        ContestoFinto guasto = new ContestoFinto(new StatoCaricaCompletata(), 0.0);
        guasto.stato.impostaManutenzione(guasto);
        assertEquals("FUORI_SERVIZIO", guasto.nomeStato());
    }

    @Test
    @DisplayName("CARICA_COMPLETATA: non si prenota e non si riavvia la ricarica")
    void caricaCompletataOperazioniNonAmmesse() {
        ContestoFinto ctx = new ContestoFinto(new StatoCaricaCompletata(), 0.0);
        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.prenota(ctx)),
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.avviaRicarica(ctx)));
    }

    // --------------------------------------------------- OCCUPAZIONE_ABUSIVA

    @Test
    @DisplayName("OCCUPAZIONE_ABUSIVA: conta i minuti di penale, resta a 0 kW e si chiude senza notifica")
    void occupazioneAbusivaTransizioniAmmesse() {
        ContestoFinto ctx = new ContestoFinto(new StatoOccupazioneAbusiva(), 0.0);
        ctx.stato.avanzaTempo(ctx, 10, GRAZIA);
        ctx.stato.riprendiErogazione(ctx, 22.0);
        ctx.stato.sospendiPerSovraccarico(ctx);
        assertAll(
                () -> assertEquals(10, ctx.minutiOverstay),
                () -> assertEquals(10, ctx.minutiPostCarica),
                () -> assertEquals(0.0, ctx.potenzaKw, DELTA),
                () -> assertEquals("OCCUPAZIONE_ABUSIVA", ctx.nomeStato()));

        ctx.stato.terminaSessione(ctx);
        assertEquals("LIBERA", ctx.nomeStato());
        assertEquals(0, ctx.notifiche);

        ContestoFinto guasto = new ContestoFinto(new StatoOccupazioneAbusiva(), 0.0);
        guasto.stato.impostaManutenzione(guasto);
        assertEquals("FUORI_SERVIZIO", guasto.nomeStato());
    }

    @Test
    @DisplayName("OCCUPAZIONE_ABUSIVA: non si prenota e non si avvia la ricarica")
    void occupazioneAbusivaOperazioniNonAmmesse() {
        ContestoFinto ctx = new ContestoFinto(new StatoOccupazioneAbusiva(), 0.0);
        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.prenota(ctx)),
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.avviaRicarica(ctx)));
    }

    // -------------------------------------------------------- FUORI_SERVIZIO

    @Test
    @DisplayName("FUORI_SERVIZIO: ignora tempo e nuova manutenzione, poi torna libera")
    void fuoriServizioTransizioniAmmesse() {
        ContestoFinto ctx = new ContestoFinto(new StatoFuoriServizio(), 0.0);
        ctx.stato.avanzaTempo(ctx, 60, GRAZIA);
        ctx.stato.impostaManutenzione(ctx);
        ctx.stato.sospendiPerSovraccarico(ctx);
        assertEquals("FUORI_SERVIZIO", ctx.nomeStato());
        assertEquals(0.0, ctx.potenzaKw, DELTA);

        ctx.stato.terminaSessione(ctx);
        assertEquals("LIBERA", ctx.nomeStato());
        assertEquals(0, ctx.notifiche);
    }

    @Test
    @DisplayName("FUORI_SERVIZIO: niente prenotazione, avvio o ripresa")
    void fuoriServizioOperazioniNonAmmesse() {
        ContestoFinto ctx = new ContestoFinto(new StatoFuoriServizio(), 0.0);
        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.prenota(ctx)),
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.avviaRicarica(ctx)),
                () -> assertThrows(IllegalStateException.class, () -> ctx.stato.riprendiErogazione(ctx, 11.0)));
    }
}
