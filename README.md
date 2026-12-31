<p align="center">
  <img src="code/kranki-ui/src/main/resources/icons/kranki-icon-512.png" alt="Kranki Logo" width="124" />
</p>

<h1 align="center">Kranki</h1>

<p align="center">
  <strong>Flashcard e <em>spaced repetition</em> progettate per gli esami universitari.</strong>
</p>

<p align="center">
  <strong>Italiano</strong> · <a href="README.en.md">English</a>
</p>

<p align="center">
  <a href="https://github.com/RichardBoy05/Kranki/actions/workflows/build.yml"><img src="https://github.com/RichardBoy05/Kranki/actions/workflows/build.yml/badge.svg" alt="Build" /></a>
  <a href="https://sonarcloud.io/project/overview?id=RichardBoy05_Kranki"><img src="https://sonarcloud.io/api/project_badges/measure?project=RichardBoy05_Kranki&metric=alert_status" alt="Quality Gate Status" /></a>
  <a href="https://sonarcloud.io/project/overview?id=RichardBoy05_Kranki"><img src="https://sonarcloud.io/api/project_badges/measure?project=RichardBoy05_Kranki&metric=coverage" alt="Coverage" /></a>
  <img src="https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white" alt="Java 25" />
  <!-- Decommenta dopo la pubblicazione della prima release:
  <a href="https://github.com/RichardBoy05/Kranki/releases/latest"><img src="https://img.shields.io/github/v/release/RichardBoy05/Kranki?label=Release" alt="Release" /></a>
  -->
</p>

<p align="center">
  <sub>
    <a href="#funzionalità-principali">Funzionalità</a> ·
    <a href="#anteprima">Anteprima</a> ·
    <a href="#download-e-avvio">Download</a> ·
    <a href="#documentazione">Documentazione</a> ·
    <a href="#autori">Autori</a>
  </sub>
</p>

---

## Cos'è Kranki

**Kranki** è un'applicazione desktop Java per lo studio basata su *Active Recall* e *Spaced Repetition*, ispirata a strumenti consolidati come Anki ma ripensata attorno ai ritmi dell'università.

Le app tradizionali di flashcard lavorano su un orizzonte temporale indefinito: ottime nel lungo periodo, ma scomode quando si avvicina un appello con data fissa. Per colmare questo divario, Kranki introduce l'**Exam Mode**, una modalità di scheduling adattiva che ricalibra e comprime i ripassi per coprire il mazzo entro la vigilia dell'esame — affiancata da **streak giornaliere e traguardi** per sostenere la costanza e la motivazione nello studio quotidiano.

---

## Funzionalità principali

- **SM-2 ed Exam Mode** — Ripassi programmati in base alle autovalutazioni (con anteprima dell'intervallo successivo) e compressione automatica delle scadenze in vista di una data d'esame.
- **Editor Markdown e LaTeX** — Flashcard standard o *Carta Invertita*, formattazione *Markdown*, formule matematiche *LaTeX* (rendering offline via KaTeX) e anteprima integrata.
- **Sessione di studio e controlli rapidi** — Azioni su singole carte (*sospensione*, *seppellimento*, *skip*, *flag*, *tag*, modifica scadenza e *reset*), limite giornaliero di nuove carte e scorciatoie da tastiera.
- **Browser delle carte** — Ricerca, ordinamento e filtraggio trasversale per mazzo, stato, flag e tag, con pannello di anteprima immediata dei contenuti.
- **Statistiche e gamification** — Calendario delle attività, andamento giornaliero, distribuzione delle valutazioni, stato della collezione, *streak* giornaliera e traguardi sbloccabili.
- **Sync cloud e uso offline** — Account personale con salvataggio locale immediato, sincronizzazione manuale via Firebase, import/export dei mazzi, archiviazione e interfaccia in **Italiano e Inglese**.

---

## Anteprima

<p align="center">
  <img src="media/main_it.png" alt="Dashboard dei mazzi" width="100%" />
  <br />
  <sub><strong>Dashboard — I tuoi mazzi</strong> · Panoramica dei mazzi, scadenze d'esame, streak e traguardi</sub>
</p>

<br />

<p align="center">
  <img src="media/card_editor_it.png" alt="Editor della carta con Markdown e LaTeX" width="640" />
  <br />
  <sub><strong>Editor della carta</strong> · Creazione e modifica con Markdown, LaTeX, tag e anteprima</sub>
</p>

<br />

<p align="center">
  <img src="media/study_session_it.png" alt="Sessione di studio" width="100%" />
  <br />
  <sub><strong>Sessione di studio</strong> · Ripasso attivo con anteprima degli intervalli e controlli rapidi</sub>
</p>

<br />

<p align="center">
  <img src="media/browser_it.png" alt="Browser delle carte con anteprima LaTeX" width="100%" />
  <br />
  <sub><strong>Browser delle carte</strong> · Ricerca, filtri avanzati e anteprima formattata</sub>
</p>

<br />

<p align="center">
  <img src="media/stats_it.png" alt="Dashboard delle statistiche e traguardi" width="100%" />
  <br />
  <sub><strong>Statistiche e traguardi</strong> · Heatmap, andamento giornaliero, distribuzioni e bacheca milestone</sub>
</p>

<br />

<details>
<summary><strong>Altre schermate</strong> (Login, Impostazioni del mazzo, Preferenze)</summary>
<br />
<table>
<tr>
<td align="center" width="33%"><img src="media/login_it.png" alt="Login e registrazione" width="100%" /><br /><sub><strong>Login e registrazione</strong></sub></td>
<td align="center" width="33%"><img src="media/deck_settings_it.png" alt="Impostazioni del mazzo" width="100%" /><br /><sub><strong>Impostazioni del mazzo</strong></sub></td>
<td align="center" width="33%"><img src="media/settings_it.png" alt="Preferenze globali" width="100%" /><br /><sub><strong>Preferenze globali</strong></sub></td>
</tr>
</table>
</details>

---

## Download e avvio

<p align="left">
  <a href="https://github.com/RichardBoy05/Kranki/releases">
    <img src="https://img.shields.io/badge/Download-GitHub_Releases-0284c7?style=for-the-badge&logo=github&logoColor=white" alt="Scarica da GitHub Releases" />
  </a>
</p>

<!-- Aggiorna i dettagli dei file allegati (es. versione esatta o nomi file) dopo la pubblicazione della prima release -->
1. Apri la pagina [**Releases**](https://github.com/RichardBoy05/Kranki/releases) e scarica l'ultima versione disponibile (**installer Windows `.exe`** oppure **`.jar` eseguibile**).
2. Segui la procedura guidata dell'installer *(oppure avvia il file `.jar`)* per aprire Kranki.

> **Primo accesso e uso offline** — Chiunque può registrarsi con un indirizzo e-mail e una password. La connessione Internet è richiesta solo per la registrazione, il primo login e la sincronizzazione manuale; una volta autenticato, l'accesso resta salvato in locale e puoi studiare anche offline.

<sub><em>Per eseguire dal codice sorgente su Eclipse (richiede <strong>JDK 25</strong>): importa la cartella <code>code/</code> come progetto Maven esistente e avvia <code>it.unibg.kranki.app.Launcher</code> nel modulo <code>kranki-app</code>.</em></sub>

---

## Tecnologie principali

| Ambito | Tecnologie |
| :--- | :--- |
| **Linguaggio e build** | Java 25, Maven |
| **Interfaccia grafica** | JavaFX 25, AtlantaFX |
| **Contenuti e rendering** | CommonMark (Markdown), KaTeX (LaTeX offline) |
| **Persistenza e cloud** | JSON locale (Gson), Firebase Authentication & Realtime Database |

---

## Documentazione

- **[Documentazione completa](docs/project-documentation.md)** — *Project Plan*, gestione del progetto, specifica dei requisiti, architettura, diagrammi UML, design pattern, testing e manutenzione.
- **[CONTRIBUTING.md](CONTRIBUTING.md)** — Linee guida di collaborazione, flusso Git e convenzioni del team.

---

## Autori

Progetto sviluppato per il corso di **Ingegneria del Software** (A.A. 2026/2027) presso l'Università degli Studi di Bergamo.

- [Francesco Berardi](https://github.com/francescoberardi861-svg)
- [Richard Meoli](https://github.com/RichardBoy05)
- [Gabriele Pullano](https://github.com/gpullano)
- [Giorgio Rapetti](https://github.com/g-rapetti)
