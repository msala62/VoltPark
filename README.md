# VoltPark — Smart Parking & EV Charging

![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)
![Maven](https://img.shields.io/badge/Maven-3.x-C71A36?logo=apachemaven&logoColor=white)
![JUnit 5](https://img.shields.io/badge/JUnit-5.10.2-25A162?logo=junit5&logoColor=white)
![JaCoCo](https://img.shields.io/badge/JaCoCo-0.8.12-0E7C7B)
![H2 Database](https://img.shields.io/badge/H2-Embedded_2.2.224-123456)
![Log4j2](https://img.shields.io/badge/Log4j2-2.23.1-4A5568)
![StarUML](https://img.shields.io/badge/StarUML-v5_%2B_Rebel-5A4FCF)

Sistema software per la gestione automatizzata di un parcheggio intelligente dotato di stalli standard e postazioni di ricarica per veicoli elettrici (EV), governato da un motore di **Smart Grid Load Balancing** dinamico.

Progetto sviluppato nell'ambito del corso di **Ingegneria del Software — A.A. 2026/27** presso l'**Università degli Studi di Bergamo** (Docenti: Prof. Angelo Gargantini, Dott.ssa Silvia Bonfanti).

---

## Indice

1. [Team e organizzazione](#team-e-organizzazione)
2. [Panoramica del dominio](#panoramica-del-dominio)
3. [Architettura software e design pattern](#architettura-software-e-design-pattern)
4. [Struttura del repository](#struttura-del-repository)
5. [Stack tecnologico](#stack-tecnologico)
6. [Come importare ed eseguire il progetto](#come-importare-ed-eseguire-il-progetto)
7. [Documentazione e modelli UML](#documentazione-e-modelli-uml)
8. [Workflow collaborativo GitHub](#workflow-collaborativo-github)

---

## Team e organizzazione

Il gruppo opera secondo il modello organizzativo **Democratic Decentralized** (*egoless programming*), combinando decisioni architetturali per consenso e responsabilità primarie definite per ciascun modulo:

| Componente | Account GitHub | Responsabilità primarie |
| :--- | :--- | :--- |
| **Matteo Sala** | [`@msala62`](https://github.com/msala62) | Coordinamento, architettura DAG, logica core `VP_core_db` (`grid`, `billing`, `service`), co-sviluppo test JUnit 5; Doc 1, Doc 2, Class Diagram (Parte 1), Sequence, Package e Component Diagram. |
| **Niccolò Angotti** | [`@NickAngo`](https://github.com/NickAngo) | Entità di dominio (`Stallo`, `Colonnina`, State Pattern), strato di persistenza H2, co-sviluppo UI Vaadin (`VP_web`); Doc 3, Doc 4, Use Case, Class Diagram (Parte 3) e State Machine Diagram. |
| **Davide Donini** | [`@d-donini`](https://github.com/d-donini) | Suite test JUnit 5, coverage JaCoCo, analisi statica (SonarLint, PMD, JDepend), complessità di McCabe, refactoring, co-sviluppo UI Vaadin (`VP_web`); Doc 5, Doc 6, Class Diagram (Parte 2), Activity e Timing Diagram. |

---

## Panoramica del dominio

VoltPark modella il ciclo di vita completo della sosta e della ricarica EV nel rispetto costante dei limiti della rete elettrica:

* **Gestione stalli (10 postazioni predefinite):**
  * 4 stalli standard (`STD-01` .. `STD-04`), tariffa oraria **1,50 €/h**.
  * 6 stalli EV (`EV-01` .. `EV-06`), tariffa oraria **2,00 €/h**, ciascuno dotato di una `Colonnina` da potenza nominale massima $P_{\text{nom}} = 22\text{ kW}$.
  * Prenotazione associata alla targa con validità predefinita di **30 minuti** e scadenza automatica; gestione stato di manutenzione (`FUORI_SERVIZIO` / rimessa in servizio).
* **Sessioni di ricarica EV e gestione overstay:**
  * Profili selezionabili: `ECO` (priorità `1`, **0,45 €/kWh**) e `FAST` (priorità `2`, **0,65 €/kWh**).
  * Avanzamento del tempo simulato con aggiornamento energetico $\Delta E = P_{\text{allocata}} \cdot \Delta t$ e stato di carica (`SoC`) fino al 100%.
  * Al raggiungimento del **100% di `SoC`**: potenza azzerata, transizione a `CARICA_COMPLETATA`, notifica alla rete e **grace period di 15 minuti**; oltre la soglia di grazia senza checkout, passaggio a `OCCUPAZIONE_ABUSIVA` con accumulo minuti di penale.
* **Smart Grid Load Balancing:**
  * Tetto massimo di potenza complessiva $P_{\max}$ (default **60,0 kW**, modificabile a runtime) con invariante $\sum_i P_i \le P_{\max}$ e $P_i \le 22\text{ kW}$.
  * Soglia minima tecnica garantita $P_{\min}$ configurabile in **[1,5 kW – 11,0 kW]** (default **3,7 kW**, vincolo $P_{\min} \le P_{\max}$).
  * **Sospensione sotto soglia:** nessuna colonnina eroga mai potenza sub-soglia; se la quota calcolata è inferiore a $P_{\min}$, la colonnina passa in `SOSPESA_PER_SOVRACCARICO` (0 kW) e si riattiva automaticamente non appena si libera potenza $\ge P_{\min}$.
  * **3 strategie intercambiabili a runtime:** `EqualSplitStrategy`, `PriorityTierStrategy` (Strict Priority Tier `FAST`/`ECO`) e `FCFSStrategy` (*First Come First Served*).
* **Tariffazione e persistenza embedded:**
  * Calcolo ricevuta al checkout: $C_{\text{tot}} = (T_{\text{ore}} \cdot c_{\text{ora}}) + (E_{\text{kWh}} \cdot c_{\text{kWh}}) + (\text{minutiOverstay} \cdot 0\text{,}20\text{ €/min})$.
  * Persistenza dello storico su database embedded **H2** con percorso relativo (`jdbc:h2:./data/voltpark_db`), senza alcun DBMS o servizio esterno da installare.

---

## Architettura software e design pattern

Il sistema adotta uno stile **Layered (multistrato)** affiancato da un meccanismo **Event-Driven / Publish-Subscribe** tra le colonnine EV e il motore di bilanciamento. Le dipendenze tra package formano un **grafo aciclico diretto (DAG, 0 cicli)**:

```mermaid
flowchart TD
    web["it.unibg.voltpark.web (VP_web)"]
    service["it.unibg.voltpark.service"]
    grid["it.unibg.voltpark.grid"]
    billing["it.unibg.voltpark.billing"]
    persistence["it.unibg.voltpark.persistence"]
    model["it.unibg.voltpark.model"]
    state["it.unibg.voltpark.state"]

    web --> service
    service --> grid
    service --> billing
    service --> persistence
    service --> model
    persistence --> billing
    grid --> model
    billing --> model
    model --> state
```

### Design pattern GoF e approccio MDA
1. **State Pattern (`it.unibg.voltpark.state`):** interfaccia `StatoColonnina` + 7 stati concreti (`StatoLibera`, `StatoPrenotata`, `StatoInErogazione`, `StatoSospesaSovraccarico`, `StatoCaricaCompletata`, `StatoOccupazioneAbusiva`, `StatoFuoriServizio`), disaccoppiati dal package `model` tramite l'interfaccia `ColonninaContext` per evitare cicli.
2. **Strategy Pattern (`grid` e `billing`):** `LoadBalancingStrategy` (`EqualSplitStrategy`, `PriorityTierStrategy`, `FCFSStrategy`) e `PricingStrategy` (`StandardPricingStrategy`).
3. **Observer Pattern (`model` e `grid`):** `Colonnina` notifica i `GridEventListener` registrati (`LoadBalancer`) a ogni variazione rilevante di stato.
4. **Model-Driven Architecture (MDA):** i moduli di dominio vengono modellati in `documenti/diagrammi/VoltPark_Model.mdj` (StarUML v5) e gli scheletri Java vengono generati mediante l'estensione **Rebel 2.4.1** prima del raffinamento manuale e del testing (es. `grid`, `billing`, `persistence`, `service`).

---

## Struttura del repository

La directory radice non contiene alcun file `.project` e separa nettamente documentazione e codice sorgente:

```text
VoltPark/
├── .gitignore                        # Esclude target/, logs/, *.mv.db, .settings/; preserva !.project e !.classpath
├── README.md                         # Questo file
├── documenti/
│   ├── specifiche/                   # Relazione finale in PDF (Doc 1..6)
│   │   ├── Project_Plan.pdf          # Documento 1 - Project Plan (v1.0.0)
│   │   ├── Gestione_Progetto.pdf     # Documento 2 - Gestione del progetto (v0.9.0)
│   │   ├── Requisiti.pdf             # Documento 3 - Requisiti IEEE 830 (v1.0.0)
│   │   └── Design.pdf                # Documento 4 - Design e Architettura (v0.9.0)
│   ├── latex/                        # Sorgenti LaTeX (.tex) della relazione
│   └── diagrammi/                    # Modello StarUML v5 (VoltPark_Model.mdj) ed export PNG
└── codice/
    ├── VP_core_db/                   # Progetto Eclipse Maven: logica core, Load Balancer, H2, Log4j2, JUnit 5
    │   ├── .project
    │   ├── .classpath
    │   ├── pom.xml
    │   └── src/
    │       ├── main/java/it/unibg/voltpark/{state,model,grid,...}
    │       ├── main/resources/log4j2.xml
    │       └── test/java/it/unibg/voltpark/{model,grid,...}
    └── VP_web/                       # [TB3] Progetto Eclipse Maven: dashboard Vaadin 24 + Spring Boot
```

---

## Stack tecnologico

| Componente | Tecnologia / Versione | Ruolo |
| :--- | :--- | :--- |
| Linguaggio | Java 21 | Costrutti moderni (`record`, `Optional`, Stream API, Lambda, `switch`) |
| IDE & Build | Eclipse IDE + Apache Maven (`pom.xml`) | Gestione progetti Eclipse e dipendenze |
| Logging | Apache Log4j2 `2.23.1` | Log su console e su file relativo `logs/voltpark.log` |
| Persistenza | H2 Database `2.2.224` (embedded) | Database relazionale locale senza installazioni esterne |
| Testing & Coverage | JUnit 5 `5.10.2` + JaCoCo `0.8.12` | Test unitari in `src/test/java` (target coverage ≥ 80% su `VP_core_db`) |
| Web UI *(TB3)* | Vaadin `24.3.10` + Spring Boot `3.2.5` | Dashboard operativa *VoltPark Control Room* (`VP_web`) |
| Modellazione UML | StarUML v5 + Rebel `2.4.1` | Diagrammi UML 2.x e generazione codice MDA |

---

## Come importare ed eseguire il progetto

Non sono richiesti database esterni né configurazioni dipendenti dal percorso locale.

### Prerequisiti
* **JDK 21** (o superiore configurato con target Java 21)
* **Eclipse IDE for Java Developers** (con supporto Maven `m2e`, già incluso nelle distribuzioni standard) oppure **Apache Maven 3.8+** da riga di comando.

### 1. Clonare il repository
```bash
git clone https://github.com/msala62/VoltPark.git
cd VoltPark
```

### 2. Importazione in Eclipse IDE
1. Aprire Eclipse -> **File -> Import... -> Maven -> Existing Maven Projects** *(oppure **General -> Existing Projects into Workspace**, poiché `.project` e `.classpath` sono tracciati)*.
2. Selezionare la cartella **`VoltPark/codice/VP_core_db`** e cliccare **Finish**.
3. Attendere il download automatico delle dipendenze Maven; in caso di necessità eseguire tasto destro su `VP_core_db` -> **Maven -> Update Project (`Alt+F5`)**.
4. Per eseguire la suite di test in Eclipse: tasto destro su `VP_core_db` -> **Run As -> Maven test** (oppure **Run As -> JUnit Test** / **Coverage As -> JUnit Test** con EclEmma).

### 3. Build, test e report JaCoCo da terminale
```bash
cd codice/VP_core_db
mvn test
```
* **Risultato atteso attuale:** `187/187` test JUnit 5 superati (`state`, `model`, `grid`, `billing`, `persistence`, `service`).
* **Report di copertura JaCoCo:** generato automaticamente in `codice/VP_core_db/target/site/jacoco/index.html`.
* **File di log:** generato in percorso relativo `codice/VP_core_db/logs/voltpark.log` (escluso da Git via `.gitignore`).

*(Al completamento del Timebox 3 verrà aggiunta in questa sezione anche la procedura di avvio di `codice/VP_web` con `mvn install` su `VP_core_db` e `mvn spring-boot:run` su `VP_web`.)*

---

## Documentazione e modelli UML

Tutti i documenti e il modello StarUML sono organizzati in [`documenti/`](documenti/) in tre sottocartelle: [`specifiche/`](documenti/specifiche/) (PDF), [`latex/`](documenti/latex/) (sorgenti `.tex`) e [`diagrammi/`](documenti/diagrammi/) (modello `.mdj` ed export PNG).

### Relazione finale (6 documenti)

| # | Documento | Contenuto (capitoli del corso) | File | Stato |
| :---: | :--- | :--- | :--- | :---: |
| 1 | **Project Plan** | Software Engineering Management | [`Project_Plan.pdf`](documenti/specifiche/Project_Plan.pdf) | Completato (`v1.0.0`) |
| 2 | **Gestione del progetto** | Software Life Cycle, Configuration Management, People Management | [`Gestione_Progetto.pdf`](documenti/specifiche/Gestione_Progetto.pdf) | `v0.9.0` *(consuntivi in TB4)* |
| 3 | **Requisiti** | Requirements Engineering (IEEE 830), Use Case, Software Quality | [`Requisiti.pdf`](documenti/specifiche/Requisiti.pdf) | Completato (`v1.0.0`) |
| 4 | **Design** | Modelling UML, Software Architecture, Design Pattern, MDA, Metriche | [`Design.pdf`](documenti/specifiche/Design.pdf) | `v0.9.0` *(aggiornamento finale in TB4)* |
| 5 | **Testing** | Piano di test, casi JUnit 5, coverage JaCoCo | [`Doc5_Testing.tex`](documenti/latex/Doc5_Testing.tex) | `v0.2.0` *(in corso)* |
| 6 | **Maintenance** | Attività di refactoring documentate | *Pianificato (TB4)* | Pianificato |

### Modello StarUML v5 ([`VoltPark_Model.mdj`](documenti/diagrammi/VoltPark_Model.mdj))

| Diagramma UML | Export PNG | Stato |
| :--- | :--- | :---: |
| **Class Diagram** | [`VoltPark_ClassDiagram.png`](documenti/diagrammi/VoltPark_ClassDiagram.png) | Completato |
| **Use Case Diagram** | [`VoltPark_UseCaseDiagram.png`](documenti/diagrammi/VoltPark_UseCaseDiagram.png) | Completato |
| **Sequence Diagram** | [`VoltPark_SequenceDiagram.png`](documenti/diagrammi/VoltPark_SequenceDiagram.png) | Completato |
| **Activity Diagram** | [`VoltPark_ActivityDiagram.png`](documenti/diagrammi/VoltPark_ActivityDiagram.png), [`VoltPark_ActivityDiagram_BilanciaCarico.png`](documenti/diagrammi/VoltPark_ActivityDiagram_BilanciaCarico.png) | Completato |
| **Package Diagram** | [`VoltPark Package Diagram.png`](documenti/diagrammi/VoltPark%20Package%20Diagram.png) | Completato |
| **Component Diagram** | [`VoltPark_ComponentDiagram.png`](documenti/diagrammi/VoltPark_ComponentDiagram.png) | Completato |
| **State Machine Diagram** | [`VoltPark_StateMachineDiagram.png`](documenti/diagrammi/VoltPark_StateMachineDiagram.png) | Completato |
| **Timing Diagram** | [`VoltPark_TimingDiagram.png`](documenti/diagrammi/VoltPark_TimingDiagram.png) | Completato |

---

## Workflow collaborativo GitHub

* **Nessun commit diretto su `master`** per modifiche sostanziali: ogni attività nasce da una **issue**, viene sviluppata su un branch dedicato (`feature/*`, `fix/*`, `test/*`, `uml/*`, `docs/*`, `chore/*`) e viene integrata tramite **pull request** con **code review** approvata da almeno un altro membro del team.
* **Serializzazione su `VoltPark_Model.mdj`:** essendo un unico file JSON condiviso, viene gestita una sola PR attiva alla volta sul modello StarUML per evitare conflitti di merge.
* **Qualità e portabilità:** 0 cicli tra package, nessun percorso assoluto nel codice/test e 100% dei test verdi prima di ogni merge su `master`.
