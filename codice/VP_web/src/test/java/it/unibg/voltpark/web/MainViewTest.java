package it.unibg.voltpark.web;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.html.Span;

import it.unibg.voltpark.billing.StandardPricingStrategy;
import it.unibg.voltpark.grid.LoadBalancer;
import it.unibg.voltpark.persistence.H2RicevutaRepository;
import it.unibg.voltpark.service.VoltParkFacade;

class MainViewTest {

    @Test
    @DisplayName("All'apertura la pagina mostra l'orario simulato e i 10 stalli della facade")
    void mostraOrarioSimulatoEStalli() {
        String dbUrl = "jdbc:h2:mem:voltpark_web_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        VoltParkFacade facade = new VoltParkFacade(new LoadBalancer(), new StandardPricingStrategy(),
                new H2RicevutaRepository(dbUrl, "sa", ""), LocalDateTime.of(2027, 1, 7, 9, 30));

        MainView vista = new MainView(facade);

        List<String> testi = vista.getChildren()
                .filter(Span.class::isInstance)
                .map(componente -> ((Span) componente).getText())
                .toList();
        assertTrue(testi.contains("Orario simulato: 07/01/2027 09:30"), testi.toString());
        assertTrue(testi.contains("Stalli: 10"), testi.toString());
    }
}
