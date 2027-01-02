package it.unibg.voltpark.model;

import it.unibg.voltpark.state.ColonninaContext;
import it.unibg.voltpark.state.StatoColonnina;
import it.unibg.voltpark.state.StatoLibera;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class Colonnina implements ColonninaContext {
    private static final Logger logger = LogManager.getLogger(Colonnina.class);
    public static final double POTENZA_MASSIMA_NOMINALE_KW = 22.0;
    public static final double MINUTI_GRAZIA_DEFAULT = 15.0;

    private final String idColonnina;
    private StatoColonnina statoCorrente;
    private final List<GridEventListener> listeners = new ArrayList<>();

    private double potenzaAllocataKw;
    private SessioneRicarica sessioneCorrente; // null quando non c'e' nessuna ricarica

    public Colonnina(String idColonnina) {
        this.idColonnina = idColonnina;
        this.statoCorrente = new StatoLibera();
    }

    public void addGridEventListener(GridEventListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void configuraEAvviaSessione(double capacitaBatteriaKwh, double socIniziale, ProfiloRicarica profilo,
            LocalDateTime istanteAvvio) {
        SessioneRicarica sessionePrecedente = sessioneCorrente;
        // La nuova sessione va impostata prima dell'avvio: la rete, quando viene notificata, ne legge i dati.
        sessioneCorrente = new SessioneRicarica(capacitaBatteriaKwh, socIniziale, profilo, istanteAvvio);
        try {
            statoCorrente.avviaRicarica(this);
        } catch (IllegalStateException e) {
            // avvio rifiutato dallo stato: la sessione in corso resta com'era
            sessioneCorrente = sessionePrecedente;
            throw e;
        }
    }

    public void avanzaSimulazione(int minuti) {
        this.statoCorrente.avanzaTempo(this, minuti, MINUTI_GRAZIA_DEFAULT);
    }

    public void chiudiSessione() {
        this.statoCorrente.terminaSessione(this);
        this.potenzaAllocataKw = 0.0;
        this.sessioneCorrente = null;
    }

    public Optional<SessioneRicarica> getSessioneCorrente() {
        return Optional.ofNullable(sessioneCorrente);
    }

    @Override
    public void incrementaEnergiaESoc(double kwhErogati) {
        getSessioneCorrente().ifPresent(s -> s.incrementaEnergia(kwhErogati));
    }

    @Override
    public void notificaCambiamentoRete() {
        logger.info("Colonnina {} notifica cambiamento stato rete: {}", idColonnina, statoCorrente.getNomeStato());
        for (GridEventListener listener : listeners) {
            listener.onGridStateChanged(idColonnina, statoCorrente.getNomeStato());
        }
    }

    @Override
    public String getIdColonnina() { return idColonnina; }
    @Override
    public double getPotenzaAllocataKw() { return potenzaAllocataKw; }
    @Override
    public void setPotenzaAllocataKw(double kw) { this.potenzaAllocataKw = Math.max(0.0, Math.min(kw, POTENZA_MASSIMA_NOMINALE_KW)); }
    @Override
    public double getSocPercentuale() { return getSessioneCorrente().map(SessioneRicarica::getSocPercentuale).orElse(0.0); }
    @Override
    public int getMinutiPostCarica() { return getSessioneCorrente().map(SessioneRicarica::getMinutiPostCarica).orElse(0); }
    @Override
    public void incrementaMinutiPostCarica(int minuti) { getSessioneCorrente().ifPresent(s -> s.incrementaMinutiPostCarica(minuti)); }
    @Override
    public int getMinutiOverstay() { return getSessioneCorrente().map(SessioneRicarica::getMinutiOverstay).orElse(0); }
    @Override
    public void incrementaMinutiOverstay(int minuti) { getSessioneCorrente().ifPresent(s -> s.incrementaMinutiOverstay(minuti)); }

    @Override
    public void setStatoCorrente(StatoColonnina nuovoStato) {
        logger.info("Transizione Colonnina {}: {} -> {}", idColonnina,
                this.statoCorrente.getNomeStato(), nuovoStato.getNomeStato());
        this.statoCorrente = nuovoStato;
    }

    public StatoColonnina getStatoCorrente() { return statoCorrente; }
    public double getKwhTotaliErogati() { return getSessioneCorrente().map(SessioneRicarica::getKwhTotaliErogati).orElse(0.0); }
    public ProfiloRicarica getProfiloRicarica() { return getSessioneCorrente().map(SessioneRicarica::getProfilo).orElse(ProfiloRicarica.ECO); }
    public LocalDateTime getTimestampAvvioRicarica() { return getSessioneCorrente().map(SessioneRicarica::getIstanteAvvio).orElse(null); }

    public boolean richiedePotenza() {
        String nome = statoCorrente.getNomeStato();
        return "IN_EROGAZIONE".equals(nome) || "SOSPESA_PER_SOVRACCARICO".equals(nome);
    }
}