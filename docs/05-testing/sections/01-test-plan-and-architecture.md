## 5.1 Piano e architettura di testing

### 5.1.1 Obiettivi e integrazione nel processo di qualità
In coerenza con quanto stabilito nel *Project Plan* e con il fattore di *Testabilità* della Tassonomia di McCall, l'attività di testing ha l'obiettivo di verificare in modo sistematico e ripetibile la correttezza delle logiche applicative, il rispetto degli invarianti di dominio, la gestione dei casi limite e la resilienza della persistenza locale e remota.

La verifica è stata integrata direttamente nel ciclo di build **Maven** attraverso:
* **JUnit 5** (`junit-jupiter` 5.11.0) per la definizione ed esecuzione delle suite unitarie;
* **Maven Surefire Plugin** per l'esecuzione automatizzata in fase di build;
* **JaCoCo** (`jacoco-maven-plugin` 0.8.14) configurato nella fase `verify` per la misurazione oggettiva della copertura di istruzioni, rami decisionali, righe, metodi e classi;
* **SonarCloud** per l'integrazione continua della *Code Coverage* a supporto del controllo qualità.

Lo sviluppo dei test ha seguito una strategia **incrementale per stabilità**: i moduli algoritmici e di dominio sono stati collaudati progressivamente a valle dell'implementazione di ciascuna funzionalità, mentre la verifica finale complessiva è stata consolidata al termine dello sviluppo applicativo.

### 5.1.2 Testabilità dell'architettura e rispetto dell'*Information Hiding*
La scelta di un'architettura a **3 strati rigida** si è rivelata determinante per la testabilità del sistema:
* **`kranki-core`** è completamente privo di dipendenze verso JavaFX, librerie di serializzazione JSON, HTTP o filesystem; tutta la logica di dominio, di schedulazione e di orchestrazione è sincrona e deterministica, consentendo l'esecuzione dell'intera suite in pochi decimi di secondo senza interfacce grafiche né rete.
* **`kranki-db`** accede alle configurazioni tramite astrazioni di percorso che accettano directory temporanee o endpoint configurabili nei costruttori dedicati al testing.

Per tutelare il principio di **Information Hiding**, diversi elementi interni non esposti al di fuori del proprio package mantengono visibilità **`package-private`**. La gerarchia dei package sotto `src/test/java` rispecchia quindi **1:1** quella di `src/main/java` in ciascun modulo, consentendo ai test di collaudare direttamente tali comportamenti senza allargare impropriamente le interfacce pubbliche.

### 5.1.3 Perimetro di testing
Per evitare test ridondanti o privi di valore informativo e concentrare lo sforzo sulle componenti critiche, il perimetro dei test unitari JUnit è stato delimitato come segue:

1. **Esclusione di `kranki-ui` dai test unitari JUnit:**
   * I controller JavaFX sono stati progettati come *thin controllers* di pura presentazione e binding dichiarativo, privi di logica algoritmica o regole di business.
   * Componenti quali `WebView`, animazioni, focus di finestra e finestre native del sistema operativo richiederebbero framework E2E complessi e fragili in ambienti CI *headless*. La correttezza dell'interfaccia grafica è stata quindi verificata tramite **test di sistema manuali end-to-end**.
2. **Esclusione di `kranki-app` dai test unitari JUnit:**
   * Il modulo funge esclusivamente da *Composition Root*, occupandosi del solo cablaggio iniziale tramite *Dependency Injection* e dell'avvio dello `Stage` JavaFX, senza contenere logica applicativa propria.
   * Coerentemente con queste due scelte, entrambi i moduli risultano privi di suite JUnit e nel `pom.xml` padre la proprietà `<sonar.coverage.exclusions>` esclude esplicitamente i package `**/it/unibg/kranki/ui/**` e `**/it/unibg/kranki/app/**` dal calcolo della copertura su SonarCloud.
3. **Esclusione di test triviali o ridondanti nei moduli testati:**
   * Non sono state scritte suite dedicate per enumerazioni, classi eccezione pure, interfacce pure prive di codice eseguibile né per singoli getter/setter banali.
   * In `core.service` i test si concentrano esclusivamente sulla **logica di orchestrazione**, evitando di duplicare le verifiche sugli algoritmi e sugli invarianti già coperte in `core.scheduling`, `core.model` e `core.study`.

### 5.1.4 Tecniche e *Test Doubles* adottati
L'intera suite è stata realizzata in **puro Java** appoggiandosi alle sole API standard del JDK e di JUnit 5, senza introdurre librerie esterne di mocking:

* **Controllo deterministico del tempo:** l'iniezione di `java.time.Clock` in `StudyTimer`, `StudySession` e nei service consente di utilizzare nei test un `Clock` controllabile, verificando con precisione pause, capping temporali e salti di giorno attorno all'orario di *Rollover*.
* **Fake in-memory per le porte:** implementazioni leggere in memoria delle quattro interfacce di `core.port`. I fake conservano copie difensive dei mazzi tramite `Deck.copySnapshot()`, supportano l'iniezione controllata di eccezioni e consentono, tramite callback su `fetchRemoteIndex()`, di simulare in modo deterministico chiusure concorrenti di sessione durante la sincronizzazione.
* **Isolamento su filesystem:** nei test di `LocalConfig`, `JsonLocalRepository` e `JsonDeckExchange`, l'annotazione `@TempDir` di JUnit 5 crea directory temporanee isolate per singolo test, garantendo l'esecuzione su disco reale senza interferire con i dati dell'utente e ripulendo automaticamente l'ambiente al termine.
* **Server HTTP loopback integrato:** per verificare `FirebaseRestClient`, `FirebaseAuthGateway` e `FirebaseRemoteSyncGateway` senza dipendere dalla rete né alterare il database Firebase di progetto, i test avviano un server HTTP locale su porta effimera, simulando risposte valide, rotazione token, errori REST tipizzati, ritentativi su `HTTP 401` e indisponibilità di rete.
