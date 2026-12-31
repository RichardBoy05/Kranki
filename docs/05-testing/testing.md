<!-- AUTO-GENERATED FILE: DO NOT EDIT MANUALLY -->

# 5. Testing

**Storico delle versioni**

| Versione | Data | Autori | Descrizione delle modifiche |
| :--- | :--- | :--- | :--- |
| **1.0** | 31/12/2026 | Berardi Francesco | Stesura della strategia di testing, documentazione dei casi di test di unità JUnit 5, analisi della copertura JaCoCo/SonarCloud e riepilogo della validazione funzionale end-to-end. |

## 5.1 Piano e architettura di testing

### 5.1.1 Obiettivi e integrazione nel processo di qualità
In coerenza con quanto stabilito nel *Project Plan* e con il fattore di *testabilità* della Tassonomia di McCall, l'attività di testing ha l'obiettivo di verificare in modo sistematico e ripetibile la correttezza delle logiche applicative, la gestione dei casi limite e la resilienza della persistenza locale e remota.

La verifica è stata integrata direttamente nel ciclo di build **Maven** attraverso:
* **JUnit 5** (`junit-jupiter` 5.11.0) per la definizione ed esecuzione delle suite unitarie;
* **Maven Surefire Plugin** per l'esecuzione automatizzata in fase di build;
* **JaCoCo** (`jacoco-maven-plugin` 0.8.14) configurato nella fase `verify` per la misurazione oggettiva della copertura di istruzioni, rami decisionali, righe, metodi e classi;
* **SonarCloud** per l'integrazione continua della *Code Coverage* a supporto del controllo qualità.


### 5.1.2 Testabilità dell'architettura
La scelta di un'architettura a **3 strati rigida** si è rivelata determinante per la testabilità del sistema:
* **`kranki-core`** è completamente privo di dipendenze verso JavaFX, librerie di serializzazione JSON, HTTP o filesystem; tutta la logica di dominio, di schedulazione e di orchestrazione è sincrona e deterministica.
* **`kranki-db`** accede alle configurazioni tramite astrazioni di percorso che accettano directory temporanee o endpoint configurabili nei costruttori dedicati al testing.

Per tutelare il principio di **Information Hiding**, diversi elementi interni non esposti al di fuori del proprio package mantengono visibilità **`package-private`**. La gerarchia dei package sotto `src/test/java` rispecchia quindi **1:1** quella di `src/main/java` in ciascun modulo, consentendo ai test di collaudare direttamente tali comportamenti senza allargare impropriamente le interfacce pubbliche.

### 5.1.3 Perimetro di testing
Per evitare test ridondanti o privi di valore informativo e concentrare lo sforzo sulle componenti critiche, il perimetro dei test unitari JUnit è stato delimitato come segue:

1. **Esclusione di `kranki-ui` dai test unitari JUnit:**
   * I controller JavaFX sono moduli di pura presentazione e binding dichiarativo, privi di logica algoritmica o regole di business.
   * Componenti quali `WebView`, animazioni e finestre native del sistema operativo richiederebbero framework complessi. La correttezza dell'interfaccia grafica è stata quindi verificata tramite **test di sistema manuali end-to-end**.
2. **Esclusione di `kranki-app` dai test unitari JUnit:**
   * Il modulo funge esclusivamente da *Composition Root*, occupandosi del solo cablaggio iniziale tramite *Dependency Injection* e dell'avvio dello `Stage` JavaFX, senza contenere logica applicativa propria.
   * Coerentemente con queste due scelte, entrambi i moduli risultano privi di suite JUnit e nel `pom.xml` padre la proprietà `<sonar.coverage.exclusions>` esclude esplicitamente i package `**/it/unibg/kranki/ui/**` e `**/it/unibg/kranki/app/**` dal calcolo della copertura su SonarCloud.
3. **Esclusione di test triviali o ridondanti nei moduli testati:**
   * Non sono state scritte suite dedicate per enumerazioni, classi eccezione pure, interfacce pure prive di codice eseguibile né per singoli getter/setter banali.
   * In `core.service` i test si concentrano esclusivamente sulla **logica di orchestrazione**, evitando di duplicare le verifiche sugli algoritmi e sugli invarianti già coperte in `core.scheduling`, `core.model` e `core.study`.

### 5.1.4 Tecniche adottate
L'intera suite è stata realizzata appoggiandosi alle sole API standard del JDK e di JUnit 5, senza introdurre librerie esterne di mocking:

* **Controllo deterministico del tempo:** l'iniezione di `java.time.Clock` in `StudyTimer`, `StudySession` e nei service consente di utilizzare nei test un `Clock` controllabile, verificando con precisione pause, capping temporali e salti di giorno attorno all'orario di *Rollover*.
* **Fake in-memory per le porte:** implementazioni leggere in memoria delle quattro interfacce di `core.port`. I fake conservano copie difensive dei mazzi tramite `Deck.copySnapshot()`, supportano l'iniezione controllata di eccezioni e consentono, tramite callback su `fetchRemoteIndex()`, di simulare in modo deterministico chiusure concorrenti di sessione durante la sincronizzazione.
* **Isolamento su filesystem:** nei test di `LocalConfig`, `JsonLocalRepository` e `JsonDeckExchange`, l'annotazione `@TempDir` di JUnit 5 crea directory temporanee isolate per singolo test, garantendo l'esecuzione su disco reale senza interferire con i dati dell'utente e ripulendo automaticamente l'ambiente al termine.
* **Server HTTP loopback integrato:** per verificare `FirebaseRestClient`, `FirebaseAuthGateway` e `FirebaseRemoteSyncGateway` senza dipendere dalla rete né alterare il database Firebase di progetto, i test avviano un server HTTP locale su porta effimera, simulando risposte valide, rotazione token, errori REST tipizzati, ritentativi su `HTTP 401` e indisponibilità di rete.

## 5.2 Casi di test unitari implementati

### 5.2.1 Quadro sintetico delle suite di test
La tabella seguente riepiloga la distribuzione delle suite unitarie implementate nei due moduli sotto test e la ripartizione delle attività all'interno del team.

| Modulo | Package | Classi di test | Metodi `@Test` | Responsabile | Focus di verifica |
| :--- | :--- | :---: | :---: | :--- | :--- |
| **`kranki-core`** | `core.scheduling` | 2 | 15 | Francesco Berardi | Algoritmi SM-2 ed *Exam Mode*, casi limite scadenze |
| **`kranki-core`** | `core.model` | 8 | 57 | Giorgio Rapetti | Entità di dominio, invarianti, `REVERSED`, filtri Browser, `StudyStats`, `Milestone` |
| **`kranki-core`** | `core.study` | 2 | 14 | Giorgio Rapetti | `StudySession`, coda ripassi, anteprime intervalli e `StudyTimer` |
| **`kranki-core`** | `core.observer` | 2 | 10 | Giorgio Rapetti | Pattern *Observer*, filtro eventi e isolamento guasti |
| **`kranki-core`** | `core.service` | 6 | 48 | Richard Meoli | `AppSession`, orchestrazione dei 5 `Service`, persistenza preventiva, *rollback*, sync LWW/stats e notifiche *Pull* |
| **`kranki-db`** | `db.config` | 2 | 11 | Gabriele Pullano | Risoluzione path locali/URI Firebase, blocco *path traversal* |
| **`kranki-db`** | `db.serialization` | 1 | 8 | Gabriele Pullano | Serializzazione JSON di mazzi, preferenze, indici e statistiche mensili |
| **`kranki-db`** | `db.local` | 2 | 14 | Gabriele Pullano | Repository atomico locale, *tombstones*, export/import `.json`/`.kranki` |
| **`kranki-db`** | `db.firebase` | 3 | 17 | Gabriele Pullano | Client REST Firebase, refresh su `401`, fallback offline e sync RTDB |
| **Totale** | **9 package** | **28** | **194** | **Team completo** | **0 errori, 0 fallimenti** |

### 5.2.2 Selezione dei casi di test di unità significativi
Di seguito vengono documentati i casi di test più rappresentativi selezionati tra le suite implementate, privilegiando logiche algoritmiche critiche, condizioni al contorno, sicurezza, orchestrazione e gestione dei guasti.

#### A. Scheduling e algoritmi di ripasso

| ID | Classe e metodo di test | Scenario e condizioni verificate | Risultato atteso | Requisiti |
| :--- | :--- | :--- | :--- | :--- |
| **UT-01** | `Sm2SchedulerTest`<br>`scheduleInitialNewCardAssignsFixedIntervals` | Valutazione di una *Nuova Flashcard* con tutti e quattro i `ReviewRating`. | Assegna intervalli fissi `0`, `1`, `2`, `4` giorni; imposta `repetitions = 0` su `AGAIN` e `1` sugli altri; lascia invariati `easeFactor` e `lapses`. | `REQ-13` |
| **UT-02** | `Sm2SchedulerTest`<br>`scheduleReviewPhaseAppliesStandardMultipliersAndEaseDeltas` + `...FloorsAndRoundsEaseFactor` | Valutazione in fase *Review*, con valori vicini al limite inferiore di `easeFactor` e frazionari. | Su `AGAIN` azzera `repetitions`, incrementa `lapses` e riduce `easeFactor` di `0.20`; applica i moltiplicatori positivi garantendo `HARD < GOOD < EASY`, arrotonda alla 4ª cifra decimale, impone il floor a `1.3` e il clamp a `36.500` giorni. | `REQ-13` |
| **UT-03** | `ExamModeSchedulerTest`<br>`scheduleCompressesPositiveIntervalsAndPreservesAgain` | Valutazione in *Exam Mode* con scadenza a `+11` giorni su carta in fase *Review*. | `AGAIN` resta a `0` giorni; gli intervalli positivi vengono compressi tramite formula armonica mantenendo ogni scadenza `<= examDeadline - 1`. | `REQ-14` |
| **UT-04** | `ExamModeSchedulerTest`<br>`scheduleWithSinglePreparationDayClampsPositiveIntervalsToOneDay` + `...FromExamEveOnwardDelegatesWithoutCompression` | Condizioni al contorno pre-esame: `-2` giorni dall'esame, vigilia, giorno d'esame e scadenza passata. | A `-2` giorni comprime i rating positivi ad almeno `1` giorno; dalla vigilia in poi delega trasparentemente a `Sm2Scheduler` evitando loop infiniti. | `REQ-14` |

#### B. Modello di dominio, sessione di studio e observer

| ID | Classe e metodo di test | Scenario e condizioni verificate | Risultato atteso | Requisiti |
| :--- | :--- | :--- | :--- | :--- |
| **UT-05** | `UserPreferencesTest`<br>`computeLogicalDateHandlesBeforeAtAndAfterRollover` | Calcolo della data logica attorno all'orario di *Rollover*: `03:59:59`, `04:00:00` e `23:30:00` in zona `Europe/Rome`. | Alle `03:59:59` restituisce il giorno solare precedente; esattamente alle `04:00:00` e oltre restituisce il giorno corrente. | `REQ-20` |
| **UT-06** | `FlashcardTest`<br>`getEffectiveStatusUnburiesOnNextLogicalDay` | Carta posta in *Seppellimento* il giorno `T` vs carta posta in *Sospensione*. | Nel giorno `T` la carta sepolta non è studiabile; a `T + 1` torna effettivamente `ACTIVE` senza mutare lo stato persistito, mentre la carta `SUSPENDED` resta esclusa. | `REQ-17` |
| **UT-07** | `DeckTest`<br>`addUpdateAndRemoveCardsMaintainReversedTwinSymmetry` | Creazione, modifica contenuti/tag e rimozione di una *Carta Invertita*. | La creazione genera 2 carte collegate simmetricamente tramite `linkedCardId`; la modifica aggiorna i testi invertiti e i tag su entrambe; la rimozione di una scollega la gemella superstite. | `REQ-07`, `REQ-11` |
| **UT-08** | `DeckTest`<br>`selectCardsForStudyOrdersDueBeforeNewAndRespectsLimitsAndArchive` + `recordCardReviewUpdatesDailyCounter...` | Selezione coda studio con carte dovute, nuove oltre il limite giornaliero, sospese, sepolte e mazzo archiviato; registrazione ripasso a cavallo di due giorni. | Restituisce prima le dovute poi le nuove fino al limite `dailyNewCardsLimit`; azzera il contatore giornaliero al cambio data; restituisce coda vuota e blocca i ripassi se il mazzo è archiviato. | `REQ-13`, `REQ-19` |
| **UT-09** | `DeckTest`<br>`setExamDeadlineRealignsCardsAndValidatesDate` | Impostazione `examDeadline` valida e invalida su mazzo con carte nuove, vicine e lontane. | Rifiuta date `<= oggi`; lascia intatte le nuove e le vicine, comprime le lontane entro la vigilia e le riporta tutte a oggi alla vigilia. | `REQ-14`, `REQ-19` |
| **UT-10** | `DeckTest`<br>`filterCardsCombinesCriteriaAndExposesAvailableTags` | Ricerca combinata nel *Browser* con query testuale, stato effettivo, `CardScheduleState`, flag, tag e inclusione carte senza tag. | Restituisce esattamente il sottoinsieme conforme a tutti i filtri congiunti e raccoglie l'insieme distinto dei tag disponibili nel mazzo. | `REQ-08`, `REQ-17` |
| **UT-11** | `WorkspaceTest`<br>`createRenameAndDeleteDecksEnforceUniquenessAndTombstones` + `applySyncedDeckReconciles...` | Operazioni CRUD mazzi con collisioni di nome *case-insensitive*, eliminazione locale/remota e riconciliazione sync. | Blocca nomi duplicati; `deleteDeck` registra una *tombstone* pulibile via `acknowledgeDeletedDecks`; `applySyncedDeck` sostituisce/riattiva il mazzo rimuovendo la *tombstone*; `applyRemoteDeletion` rimuove senza creare nuove *tombstone*. | `REQ-02`, `REQ-06` |
| **UT-12** | `StudyStatsTest`<br>`mergePartitionMergesIdempotentlyAndIsAtomicOnInvalidMonth` + `computeCurrentStreak...` | Merge di partizioni mensili con dati parziali locali/remoti e con una data di mese errato; calcolo streak in 3 stati. | Esegue merge idempotente ed effettua rollback atomico su mese incoerente; mantiene la streak di ieri attiva fino al termine del giorno corrente e la azzera se saltato. | `REQ-02`, `REQ-21`, `REQ-22` |
| **UT-13** | `MilestoneTest`<br>`volumeTrackComputesTiersAndTargetsAcrossBoundaries` + `streakTrack...` | Valutazione progressione delle due famiglie di *Milestone* ai confini esatti di ciascun livello. | Calcola correttamente tier `0..5`, soglia sbloccata e prossimo obiettivo sulle soglie Volume e Costanza, saturando al livello massimo. | `REQ-22` |
| **UT-14** | `StudyTimerTest`<br>`tracksActiveTimeAndExcludesPausedIntervalsIdempotently` + `capsElapsedTimeAtMaxCardMillis` | Tracciamento cronometro tramite `MutableClock` con pause/riprese ripetute, salti temporali negativi e attesa oltre 1 ora. | Esclude i periodi in pausa, rende idempotenti `pause`/`resume`, gestisce salti negativi a `0` e applica il tetto difensivo di `1 ora`. | `REQ-21` |
| **UT-15** | `StudySessionTest`<br>`rateEnforcesRevealRequeuesAgainAndTracksTiming` | Tentativo di valutazione prima di `revealBack()`, seguito da `AGAIN` e valutazioni positive fino a completamento sessione. | Lancia `IllegalStateException` se il retro è nascosto; `AGAIN` riaccoda senza incrementare `reviewedCount`; le valutazioni positive completano le carte registrando i millisecondi attivi in `ReviewOutcome`. | `REQ-16`, `REQ-21` |
| **UT-16** | `StudySessionTest`<br>`skipCurrentCardRotatesQueueAndResetsTimer` + `removeCardFromQueueHandlesHeadTail...` | Azioni *Skip* e rimozione dalla coda attiva con verifica di stato visivo e cronometro. | *Skip* sposta la carta in fondo senza alterare il `Deck` e azzera timer/retro; la rimozione selettiva aggiorna il timer solo se viene rimossa la carta attualmente esposta. | `REQ-17` |
| **UT-17** | `WorkspaceNotifierTest`<br>`isolatesRuntimeExceptionFromFailingObserver` | Invio evento `WorkspaceEvent` con un observer che solleva `IllegalStateException` seguito da un observer sano. | Il notifier cattura l'eccezione, non interrompe il flusso del chiamante e consegna regolarmente l'evento agli observer successivi. | *Architetturale* |

#### C. Orchestrazione e servizi applicativi

| ID | Classe e metodo di test | Scenario e condizioni verificate | Risultato atteso | Requisiti |
| :--- | :--- | :--- | :--- | :--- |
| **UT-18** | `AppSessionTest`<br>`openInitializesStateNormalizesEmailAndResetsDirtyFlag` + `isActiveChecksReferenceIdentity` | Apertura/riapertura della sessione condivisa tra utenti distinti e verifica di `isActiveWorkspace` / `isActiveSession` rispetto a istanze separate ma vuote. | Normalizza l'email e isola i flag *dirty* e le statistiche al cambio utente; riconosce chiusura o sostituzione di sessione per identità di riferimento. | *Architetturale* |
| **UT-19** | `AuthServiceTest`<br>`loginRollsBackAuthAndWrapsStorageFailure` + `restoreSessionDoesNotBlockAndClearsSessionOnStorageFailure` | Iniezione di `StorageException` durante il caricamento locale di mazzi o statistiche sia in fase di `login` esplicito sia in `restoreSession` all'avvio. | Nel `login` annulla lo stato sul gateway e converte l'errore in `AuthException`; in `restoreSession` ripulisce la sessione senza bloccare l'accesso all'avvio. | `REQ-01`, `REQ-02` |
| **UT-20** | `WorkspaceServiceTest`<br>`updatePreferencesPersistsMarksDirtyAndNotifiesAfterSave` + `updatePreferencesPreservesPreviousStateWhenStorageFails` | Aggiornamento preferenze con verifica dello stato persistito dall'interno dell'observer, soppressione di modifiche *no-op* e fallimento in scrittura. | Persiste su `FakeLocalRepository` e marca le preferenze come *dirty* prima di emettere `PREFERENCES_CHANGED`; in caso di errore conserva intatte le preferenze precedenti senza notificare. | `REQ-02`, `REQ-20` |
| **UT-21** | `DeckServiceTest`<br>`createDeckPersistsBeforeNotifyingAndValidatesExamDeadline` + `createDeckRollsBackInMemoryWhenSaveFails` + `updateDeckSettings...` | Creazione e aggiornamento impostazioni del mazzo con validazione preventiva di `examDeadline`, ordine salvataggio-notifica e errore storage al salvataggio. | Blocca scadenze non future prima di alterare il `Workspace`; in caso di `StorageException` annulla la mutazione in RAM senza lasciare *tombstones* né emettere notifiche. | `REQ-06`, `REQ-14`, `REQ-19` |
| **UT-22** | `DeckServiceTest`<br>`exportDeckWritesCleanShareableCopyWithoutMutatingSource` + `importDeckRegeneratesIdsRejectsDuplicatesAndRollsBackOnSaveFailure` | Esportazione di un mazzo con carte `BASIC`/`REVERSED`, progressi, flag ed `examDeadline`, seguita da importazione e test di collisione nome/fallimento disco. | `exportDeck` genera una copia pulita lasciando inalterato l'originale; `importDeck` rigenera nuovi UUID preservando i legami, rifiuta nomi duplicati e fa *rollback* su errore disco. | `REQ-04`, `REQ-06` |
| **UT-23** | `DeckServiceTest`<br>`batchMutationValidatesUpfrontSavesOnceAndReconcilesStreak` | Sospensione massiva prima con un riferimento invalido e poi con riferimenti duplicati su carte dovute nello stesso giorno già studiato. | Fallisce a monte senza mutare alcuna carta se un ID manca; deduplica i riferimenti salvando il mazzo una sola volta, notifica `CARDS_CHANGED` e qualifica automaticamente la *Streak* odierna. | `REQ-08`, `REQ-17`, `REQ-22` |
| **UT-24** | `StudyServiceTest`<br>`rateCurrentCardRequiresRevealPersistsDeckStatsStreakAndExcludesPausedTime` + `sessionDetectsClosedOrReplacedWorkspace` | Flusso di studio con `MutableClock` e pausa manuale, verifica persistenza congiunta di mazzo e `StudyStats`, calcolo *Streak* e sostituzione di `AppSession` a sessione aperta. | Esige `revealAnswer()`, esclude il tempo in pausa salvando mazzo e partizione `YearMonth`, aggiorna `DailyStudySummary` e *Streak*, e invalida automaticamente la sessione al cambio di `Workspace`. | `REQ-13`, `REQ-16`, `REQ-21`, `REQ-22` |
| **UT-25** | `SyncServiceTest`<br>`synchronizeResolvesActiveDivergenceWithLastWriteWins` + `synchronizeMergesStatsPartitions...` + `synchronizeAbortsSafelyWhenSessionCloses...` | Sync bidirezionale con divergenze temporali, *tombstones*, collisione di nomi tra UUID diversi, merge partizioni statistiche e chiusura sessione durante la chiamata remota. | Risolve per timestamp con *LWW*, esegue merge idempotente delle statistiche senza *push* ridondanti, blocca collisioni di nomi senza corrompere il locale e interrompe con `AUTH_SESSION_EXPIRED` in caso di logout concorrente. | `REQ-02`, `REQ-21`, `REQ-22` |

#### D. Persistenza locale, serializzazione e integrazione Firebase

| ID | Classe e metodo di test | Scenario e condizioni verificate | Risultato atteso | Requisiti |
| :--- | :--- | :--- | :--- | :--- |
| **UT-26** | `LocalConfigTest`<br>`rejectsBlankOrPathTraversalIdentifiers` | Passaggio di `uid` o `deckId` nulli, vuoti o contenenti sequenze di attraversamento verso la `@TempDir`. | Blocca ogni tentativo sollevando `IllegalArgumentException` prima di comporre i percorsi su filesystem. | `REQ-01`, `REQ-02`, `REQ-21` |
| **UT-27** | `JsonCodecTest`<br>`roundTripsFullDeckAndFlashcards` + `deserializesAllRemoteStatsAndRejectsInvalidMonths` | Round-trip completo di un mazzo con `REVERSED`, metadati `REQ-19`, chiavi vuote omesse da RTDB e albero completo delle partizioni mensili `StudyStats`. | Ricostruisce fedelmente ogni campo e rifiuta JSON corrotti o date appartenenti a mesi errati. | `REQ-02`, `REQ-04`, `REQ-11`, `REQ-14`, `REQ-17`, `REQ-19`, `REQ-21`, `REQ-22` |
| **UT-28** | `JsonDeckExchangeTest`<br>`roundTripsDeckInKrankiArchiveFormat` + `rejectsInvalidAndZipSlipKrankiArchives` | Export/import in archivio compresso `.kranki` e test con archivi corrotti, privi di `deck.json` o contenenti entry *Zip Slip*. | Preserva mazzo, carte e legami `REVERSED` nel formato `.kranki`; respinge ogni archivio anomalo o malevolo con `ImportExportException`. | `REQ-04`, `REQ-11` |
| **UT-29** | `JsonLocalRepositoryTest`<br>`deletesDeckRecordsTombstoneAndRemovesSynchronizedTombstones` + `throwsStorageExceptionOnInconsistentDuplicateDecks` | Salvataggio atomico, cancellazione con creazione *tombstone* nell'indice, pulizia selettiva delle sole *tombstone* sincronizzate e rilettura di JSON corrotti/duplicati. | Rimuove il file del mazzo mantenendo la *tombstone* fino a conferma sync; solleva `StorageException` su file corrotti o nomi duplicati. | `REQ-02`, `REQ-06` |
| **UT-30** | `FirebaseRestClientTest`<br>`handlesRtdbUnauthorizedWithSilentRefreshAndDoubleFailure` | Richiesta RTDB verso server HTTP loopback che restituisce `HTTP 401` al primo tentativo e `200` dopo il refresh, poi doppio `401`. | Esegue silenziosamente il refresh del token e ripete la richiesta con successo; al doppio `401` invalida la sessione e solleva `AuthException`. | `REQ-01`, `REQ-02` |
| **UT-31** | `FirebaseAuthGatewayTest`<br>`fallsBackToOfflineSessionWhenNetworkUnavailable` | Ripristino sessione con `session.json` valido in presenza di errore `HTTP 503` sul server token. | Conserva `session.json`, attiva l'`uid` locale e consente l'avvio dell'applicazione in modalità offline. | `REQ-01` |
| **UT-32** | `FirebaseRemoteSyncGatewayTest`<br>`pushesAndPullsDeckAndUpdatesRemoteIndex` + `pushesPullsAndDeletesMonthlyStatsPartitions` | Push/pull di mazzi, aggiornamento di `decksIndex`, invio *tombstones* di cancellazione e sincronizzazione partizioni mensili `StudyStats` verso RTDB stub. | Aggiorna coerentemente nodi `decks`, `decksIndex` e `stats/YYYY-MM` su RTDB, rimuovendo i nodi remoti delle partizioni vuote o dei mazzi eliminati. | `REQ-02`, `REQ-21`, `REQ-22` |

## 5.3 Misure di copertura e analisi critica

### 5.3.1 Risultati quantitativi
Al termine dell'esecuzione completa della suite tramite `mvn clean verify`, i report generati da **JaCoCo** per i due moduli sotto test hanno prodotto le seguenti misure di copertura.

#### Modulo `kranki-core`

| Package | Copertura Istruzioni | Copertura Branch | Complessità mancante / totale | Metodi coperti | Classi coperte |
| :--- | :---: | :---: | :---: | :---: | :---: |
| `it.unibg.kranki.core.scheduling` | **100%** | **100%** | 0 / 26 | 11 / 11 | 2 / 2 |
| `it.unibg.kranki.core.observer` | **100%** | **100%** | 0 / 21 | 10 / 10 | 3 / 3 |
| `it.unibg.kranki.core.types` | **100%** | *n/a* | 0 / 7 | 7 / 7 | 7 / 7 |
| `it.unibg.kranki.core.study` | **100%** | **98%** | 1 / 66 | 41 / 41 | 4 / 4 |
| `it.unibg.kranki.core.model` | **98%** | **89%** | 53 / 463 | 202 / 203 | 9 / 9 |
| `it.unibg.kranki.core.service` | **90%** | **75%** | 122 / 411 | 157 / 174 | 14 / 14 |
| `it.unibg.kranki.core.exception` | **87%** | *n/a* | 5 / 14 | 9 / 14 | 6 / 7 |
| `it.unibg.kranki.core.dto` | **69%** | **48%** | 69 / 97 | 24 / 30 | 14 / 14 |
| **Totale `kranki-core`** | **92%** | **80%** | **250 / 1.105** | **461 / 490** | **59 / 60** |

#### Modulo `kranki-db`

| Package | Copertura Istruzioni | Copertura Branch | Complessità mancante / totale | Metodi coperti | Classi coperte |
| :--- | :---: | :---: | :---: | :---: | :---: |
| `it.unibg.kranki.db.serialization` | **99%** | **85%** | 13 / 80 | 34 / 34 | 11 / 11 |
| `it.unibg.kranki.db.config` | **96%** | **92%** | 2 / 39 | 25 / 25 | 2 / 2 |
| `it.unibg.kranki.db.firebase` | **92%** | **73%** | 26 / 112 | 61 / 61 | 9 / 9 |
| `it.unibg.kranki.db.local` | **85%** | **80%** | 14 / 69 | 34 / 34 | 2 / 2 |
| **Totale `kranki-db`** | **92%** | **80%** | **55 / 300** | **154 / 154** | **24 / 24** |


### 5.3.2 Interpretazione critica delle metriche
In linea con i principi di progettazione e misurazione studiati nel corso, il team ha adottato la *Code Coverage* come strumento di analisi critica e non come obiettivo fine a sé stesso volto a forzare artificiosamente il 100%:
* **Massima copertura sui nuclei critici:** le componenti algoritmiche, il motore di studio, il dominio e la gestione eventi raggiungono il **98–100%** di istruzioni, mentre lo strato di orchestrazione `core.service` raggiunge il **90%** portando il totale di `kranki-core` al **92%**; analogamente, in `kranki-db` tutti i **154 metodi** e tutte le **24 classi** sono stati eseguiti.
* **Porzione residuale non coperta:** la percentuale non coperta corrisponde principalmente a:
  1. Rami `catch` o fallback di sistema operativo a basso livello;
  2. Controlli difensivi interni ai *compact constructor* dei `record` DTO che risultano ridondanti rispetto alle validazioni già garantite a monte nel modello di dominio;
  3. Overloads o costruttori secondari delle eccezioni non esercitati in condizioni normali.

## 5.4 Validazione di sistema end-to-end

A compensazione ragionata dell'esclusione di `kranki-ui` e `kranki-app` dai test unitari automatici, l'intero sistema integrato è stato sottoposto a **test funzionali manuali end-to-end** al termine dello sviluppo. La tabella seguente sintetizza i principali scenari verificati con esito positivo.

| Area funzionale | Scenari end-to-end verificati | Esito | Requisiti |
| :--- | :--- | :---: | :--- |
| **Autenticazione e sessione offline** | Registrazione nuovo utente, validazione errori inline, login, isolamento multi-utente su disco, riavvio con ripristino sessione online e offline senza connettività, logout con avviso modifiche pendenti. | Superato | `REQ-01`, `REQ-02` |
| **Gestione Mazzi e Impostazioni** | Creazione, rinomina, archiviazione/ripristino e visibilità tramite filtro in `Main`, eliminazione definitiva con propagazione *tombstone*, impostazione limite giornaliero nuove carte e scadenza *Exam Mode*. | Superato | `REQ-06`, `REQ-19` |
| **Editor Flashcard e anteprima** | Creazione e modifica di carte `BASIC` e `REVERSED`, gestione chip tag, toolbar formattazione e rendering offline di Markdown e formule LaTeX in `WebView`. | Superato | `REQ-07`, `REQ-09`, `REQ-11` |
| **Import / Export locale** | Esportazione di copia pulita in formato `.kranki` e `.json`, importazione in workspace vuoto o con gestione errori su file corrotti o nomi mazzo duplicati. | Superato | `REQ-04` |
| **Sessione di studio, SM-2, Exam Mode e azioni avanzate** | Sequenza coda, rispetto quota giornaliera, anteprime e ricalcolo intervalli SM-2 / *Exam Mode*, pausa manuale/per perdita focus del timer, esecuzione di *Skip*, *Bury*, *Suspend*, *Flag*, *Set Due Date*, *Reset* e scorciatoie da tastiera. | Superato | `REQ-13`, `REQ-14`, `REQ-16`, `REQ-17`, `REQ-21`, `REQ-23` |
| **Browser delle Flashcard** | Consultazione su singolo mazzo o intero workspace, ricerca testuale libera, combinazione filtri, ordinamento colonne in `TableView`, apertura modifica ed esecuzione azioni `REQ-17`. | Superato | `REQ-08`, `REQ-17` |
| **Preferenze globali e Rollover** | Cambio dinamico lingua `IT`/`EN`, personalizzazione orario di *Rollover* e verifica scatto giorno logico, attivazione *auto-bury* su nuove carte e comando globale di *bulk bury*. | Superato | `REQ-20` |
| **Statistiche e Gamification** | Aggiornamento immediato di `DailyStudySummary`, grafici/riepiloghi storici nella dashboard `Stats`, qualificazione *Streak* giornaliera al raggiungimento di `reviewsToday >= 1 && totalActiveDue == 0` e sblocco progressivo *Milestone* Volume e Costanza. | Superato | `REQ-21`, `REQ-22` |
| **Sincronizzazione cloud multi-dispositivo** | Push completo di mazzi, *tombstones*, preferenze e partizioni `StudyStats`; pull e allineamento coerente su seconda istanza/dispositivo; gestione visiva errori di rete. | Superato | `REQ-02` |
