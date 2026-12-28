package it.unibg.voltpark.persistence;

import it.unibg.voltpark.billing.RicevutaPagamento;
import it.unibg.voltpark.model.ProfiloRicarica;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class H2RicevutaRepositoryTest {

    private H2RicevutaRepository repository;
    private String dbUrl;

    @BeforeEach
    void setUp() {
        dbUrl = "jdbc:h2:mem:voltpark_test_" + UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1";
        repository = new H2RicevutaRepository(dbUrl, "sa", "");
    }

    @Test
    void defaultJdbcUrlUsaPercorsoRelativo() {
        assertEquals("jdbc:h2:./data/voltpark_db", H2RicevutaRepository.DEFAULT_JDBC_URL);
        assertTrue(H2RicevutaRepository.DEFAULT_JDBC_URL.startsWith("jdbc:h2:./"));
    }

    @Test
    void costruttoreRifiutaParametriInvalidi() {
        assertThrows(IllegalArgumentException.class, () -> new H2RicevutaRepository(null, "sa", ""));
        assertThrows(IllegalArgumentException.class, () -> new H2RicevutaRepository("   ", "sa", ""));
        assertThrows(IllegalArgumentException.class, () -> new H2RicevutaRepository(dbUrl, null, ""));
        assertThrows(IllegalArgumentException.class, () -> new H2RicevutaRepository(dbUrl, "sa", null));
    }

    @Test
    void inizializzazioneIdempotenteSuDatabaseEsistente() {
        RicevutaPagamento r = creaRicevutaEV("REC-IDEMP01", "AB123CD", LocalDateTime.of(2026, 12, 21, 10, 0), ProfiloRicarica.ECO);
        repository.salva(r);

        // Una seconda istanza sullo stesso DB non deve perdere i dati esistenti
        H2RicevutaRepository secondaIstanza = new H2RicevutaRepository(dbUrl, "sa", "");
        Optional<RicevutaPagamento> trovata = secondaIstanza.trovaPerId("REC-IDEMP01");

        assertTrue(trovata.isPresent());
        assertEquals(r, trovata.get());
    }

    @Test
    void salvaETrovaPerIdRoundTripConProfiloEV() {
        RicevutaPagamento originale = new RicevutaPagamento(
                "REC-EV00001", "EV-02", "EV200FA",
                LocalDateTime.of(2026, 12, 21, 11, 15, 30),
                90, 20.5, ProfiloRicarica.FAST, 10,
                3.00, 13.33, 2.00, 18.33);

        repository.salva(originale);
        Optional<RicevutaPagamento> letta = repository.trovaPerId("REC-EV00001");

        assertTrue(letta.isPresent());
        assertEquals(originale, letta.get());
    }

    @Test
    void salvaETrovaPerIdConProfiloNulloPerStalloStandard() {
        RicevutaPagamento standard = new RicevutaPagamento(
                "REC-STD0001", "STD-01", "AA111BB",
                LocalDateTime.of(2026, 12, 21, 9, 45),
                60, 0.0, null, 0,
                1.50, 0.0, 0.0, 1.50);

        repository.salva(standard);
        Optional<RicevutaPagamento> letta = repository.trovaPerId("REC-STD0001");

        assertTrue(letta.isPresent());
        assertNull(letta.get().profiloRicarica());
        assertTrue(letta.get().getProfiloRicaricaOpzionale().isEmpty());
        assertEquals(standard, letta.get());
    }

    @Test
    void salvaRifiutaNullEChiaveDuplicata() {
        assertThrows(IllegalArgumentException.class, () -> repository.salva(null));

        RicevutaPagamento r = creaRicevutaEV("REC-DUP0001", "AB123CD", LocalDateTime.of(2026, 12, 21, 12, 0), ProfiloRicarica.ECO);
        repository.salva(r);
        assertThrows(IllegalStateException.class, () -> repository.salva(r));
    }

    @Test
    void trovaTutteRestituisceOrdineDecrescentePerIstanteEmissione() {
        assertTrue(repository.trovaTutte().isEmpty());

        RicevutaPagamento prima = creaRicevutaEV("REC-001", "AA111AA", LocalDateTime.of(2026, 12, 21, 8, 0), ProfiloRicarica.ECO);
        RicevutaPagamento terza = creaRicevutaEV("REC-003", "CC333CC", LocalDateTime.of(2026, 12, 21, 14, 30), ProfiloRicarica.FAST);
        RicevutaPagamento seconda = creaRicevutaEV("REC-002", "BB222BB", LocalDateTime.of(2026, 12, 21, 11, 15), ProfiloRicarica.ECO);

        repository.salva(prima);
        repository.salva(terza);
        repository.salva(seconda);

        List<RicevutaPagamento> tutte = repository.trovaTutte();
        assertEquals(3, tutte.size());
        assertEquals("REC-003", tutte.get(0).idRicevuta());
        assertEquals("REC-002", tutte.get(1).idRicevuta());
        assertEquals("REC-001", tutte.get(2).idRicevuta());
    }

    @Test
    void trovaPerIdGestisceInesistenteENullOVuoto() {
        assertTrue(repository.trovaPerId(null).isEmpty());
        assertTrue(repository.trovaPerId("   ").isEmpty());
        assertTrue(repository.trovaPerId("REC-INESISTENTE").isEmpty());
    }

    @Test
    void trovaPerTargaCaseInsensitiveEOrdinatoDecrescente() {
        RicevutaPagamento r1 = creaRicevutaEV("REC-T1", "AB123CD", LocalDateTime.of(2026, 12, 21, 9, 0), ProfiloRicarica.ECO);
        RicevutaPagamento rAltra = creaRicevutaEV("REC-T2", "ZZ999YY", LocalDateTime.of(2026, 12, 21, 10, 0), ProfiloRicarica.FAST);
        RicevutaPagamento r2 = creaRicevutaEV("REC-T3", "AB123CD", LocalDateTime.of(2026, 12, 21, 15, 0), ProfiloRicarica.FAST);

        repository.salva(r1);
        repository.salva(rAltra);
        repository.salva(r2);

        List<RicevutaPagamento> trovate = repository.trovaPerTarga("  ab123cd ");
        assertEquals(2, trovate.size());
        assertEquals("REC-T3", trovate.get(0).idRicevuta());
        assertEquals("REC-T1", trovate.get(1).idRicevuta());

        assertTrue(repository.trovaPerTarga(null).isEmpty());
        assertTrue(repository.trovaPerTarga(" ").isEmpty());
        assertTrue(repository.trovaPerTarga("NON-ESISTE").isEmpty());
    }

    @Test
    void persistenzaSuFileEmbeddedSopravviveAlRiavvio(@TempDir Path tempDir) {
        String fileUrl = "jdbc:h2:" + tempDir.resolve("voltpark_temp_db").toAbsolutePath();
        H2RicevutaRepository repo1 = new H2RicevutaRepository(fileUrl, "sa", "");
        RicevutaPagamento salvata = creaRicevutaEV("REC-FILE01", "BG2026VP", LocalDateTime.of(2026, 12, 21, 16, 45), ProfiloRicarica.FAST);
        repo1.salva(salvata);

        H2RicevutaRepository repo2 = new H2RicevutaRepository(fileUrl, "sa", "");
        Optional<RicevutaPagamento> riletta = repo2.trovaPerId("REC-FILE01");

        assertTrue(riletta.isPresent());
        assertEquals(salvata, riletta.get());
    }

    private static RicevutaPagamento creaRicevutaEV(String id, String targa, LocalDateTime istante, ProfiloRicarica profilo) {
        return new RicevutaPagamento(
                id, "EV-01", targa, istante,
                60, 10.0, profilo, 0,
                2.00, 10.0 * profilo.getCostoPerKwh(), 0.0,
                2.00 + 10.0 * profilo.getCostoPerKwh());
    }
}
