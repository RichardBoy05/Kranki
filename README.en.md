<p align="center">
  <img src="code/kranki-ui/src/main/resources/icons/kranki-icon-512.png" alt="Kranki Logo" width="124" />
</p>

<h1 align="center">Kranki</h1>

<p align="center">
  <strong>The flashcard and spaced repetition study app built for university students.</strong>
</p>

<p align="center">
  <a href="README.md">Italiano</a> · <strong>English</strong>
</p>

<p align="center">
  <a href="https://github.com/RichardBoy05/Kranki/actions/workflows/build.yml"><img src="https://github.com/RichardBoy05/Kranki/actions/workflows/build.yml/badge.svg" alt="Build" /></a>
  <a href="https://sonarcloud.io/project/overview?id=RichardBoy05_Kranki"><img src="https://sonarcloud.io/api/project_badges/measure?project=RichardBoy05_Kranki&metric=alert_status" alt="Quality Gate Status" /></a>
  <a href="https://sonarcloud.io/project/overview?id=RichardBoy05_Kranki"><img src="https://sonarcloud.io/api/project_badges/measure?project=RichardBoy05_Kranki&metric=coverage" alt="Coverage" /></a>
  <img src="https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white" alt="Java 25" />
  <!-- Uncomment after publishing the first release:
  <a href="https://github.com/RichardBoy05/Kranki/releases/latest"><img src="https://img.shields.io/github/v/release/RichardBoy05/Kranki?label=Release" alt="Release" /></a>
  -->
</p>

<p align="center">
  <sub>
    <a href="#key-features">Features</a> ·
    <a href="#preview">Preview</a> ·
    <a href="#download-and-launch">Download</a> ·
    <a href="#documentation">Documentation</a> ·
    <a href="#authors">Authors</a>
  </sub>
</p>

---

## What is Kranki?

**Kranki** is a Java desktop study application based on *Active Recall* and *Spaced Repetition*, inspired by established tools like Anki and redesigned around the pace of university life.

Traditional flashcard apps operate on an indefinite time horizon: great for long-term retention, but awkward when a fixed exam date is approaching. To bridge this gap, Kranki introduces **Exam Mode** - an adaptive scheduling mode that recalibrates and compresses reviews to cover your deck by the day before the exam - paired with **daily streaks and milestones** to support consistency and motivation in everyday studying.

---

## Key Features

- **SM-2 and Exam Mode** - Reviews scheduled according to your self-ratings (with next-interval previews) and automatic deadline compression ahead of an exam date.
- **Markdown and LaTeX Editor** - Standard or *Reversed Card* flashcards, *Markdown* formatting, *LaTeX* math formulas (offline rendering via KaTeX), and built-in preview.
- **Study Session and Quick Controls** - Per-card actions (*suspend*, *bury*, *skip*, *flag*, *tag*, *set due date*, and *reset*), daily new-card limits, and keyboard shortcuts.
- **Card Browser** - Cross-deck search, sorting, and filtering by deck, status, flag, and tag, with an instant content preview pane.
- **Statistics and Gamification** - Activity heatmap, daily trends, rating distribution, collection status, daily *streaks*, and unlockable milestones.
- **Cloud Sync and Offline Use** - Personal account with immediate local persistence, manual sync via Firebase, local deck import/export, archiving, and UI in **Italian and English**.

---

## Preview

<p align="center">
  <img src="media/main_en.png" alt="Decks Dashboard" width="100%" />
  <br />
  <sub><strong>Dashboard - Your Decks</strong> · Overview of decks, exam countdowns, streaks, and milestones</sub>
</p>

<br />

<p align="center">
  <img src="media/card_editor_en.png" alt="Card editor with Markdown and LaTeX" width="640" />
  <br />
  <sub><strong>Card Editor</strong> · Create and edit cards with Markdown, LaTeX, tags, and preview</sub>
</p>

<br />

<p align="center">
  <img src="media/study_session_en.png" alt="Study session" width="100%" />
  <br />
  <sub><strong>Study Session</strong> · Active review with next-interval previews and quick controls</sub>
</p>

<br />

<p align="center">
  <img src="media/browser_en.png" alt="Card browser with LaTeX preview" width="100%" />
  <br />
  <sub><strong>Card Browser</strong> · Search, advanced filters, and formatted preview</sub>
</p>

<br />

<p align="center">
  <img src="media/stats_en.png" alt="Statistics and milestones dashboard" width="100%" />
  <br />
  <sub><strong>Statistics and Milestones</strong> · Heatmap, daily trends, distributions, and milestone board</sub>
</p>

<br />

<details>
<summary><strong>More screenshots</strong> (Login, Deck Settings, Preferences)</summary>
<br />
<p align="center">
  <img src="media/login_en.png" alt="Login and sign up" width="31%" />
  &nbsp;
  <img src="media/deck_settings_en.png" alt="Deck settings" width="31%" />
  &nbsp;
  <img src="media/settings_en.png" alt="Global preferences" width="31%" />
  <br />
  <sub>
    &emsp;&emsp;&ensp;<strong>Login &amp; Sign Up</strong>
    &emsp;&emsp;&emsp;&emsp;&emsp;&emsp;&emsp;&ensp;<strong>Deck Settings</strong>
    &emsp;&emsp;&emsp;&emsp;&emsp;&emsp;&emsp;&ensp;<strong>Global Preferences</strong>
  </sub>
</p>
</details>

---

## Download and Launch

<p align="left">
  <a href="https://github.com/RichardBoy05/Kranki/releases">
    <img src="https://img.shields.io/badge/Download-0284c7?style=for-the-badge&logo=github&logoColor=white" alt="Download from GitHub Releases" />
  </a>
</p>

<!-- Update the attached file details (e.g., exact version or file names) after publishing the first release -->
1. Open the [**Releases**](https://github.com/RichardBoy05/Kranki/releases) page and download the latest version (**Windows `.exe` installer** or **runnable `.jar`**).
2. Follow the installer wizard *(or launch the `.jar` file)* to open Kranki.

> **First Login and Offline Use** - Anyone can sign up with an e-mail address and password. An Internet connection is required only for registration, initial login, and manual sync; once signed in, your session is stored locally and you can keep studying offline.

<sub><em>To run from source in Eclipse (requires <strong>JDK 25</strong>): import the <code>code/</code> folder as existing Maven projects and run <code>it.unibg.kranki.app.Launcher</code> in the <code>kranki-app</code> module.</em></sub>

---

## Tech Stack

| Category | Technologies |
| :--- | :--- |
| **Language & build** | Java 25, Maven |
| **User interface** | JavaFX 25, AtlantaFX |
| **Content & rendering** | CommonMark (Markdown), KaTeX (offline LaTeX) |
| **Persistence & cloud** | Local JSON (Gson), Firebase Authentication & Realtime Database |

---

## Documentation

- **[Full documentation](docs/project-documentation.md)** *(in Italian)* - *Project Plan*, project management, requirements specification, architecture, UML diagrams, design patterns, testing, and maintenance.
- **[CONTRIBUTING.md](CONTRIBUTING.md)** - Collaboration guidelines, Git workflow, and team conventions.

---

## Authors

Project developed for the **Software Engineering** course (A.Y. 2026/2027) at the University of Bergamo.

- [Francesco Berardi](https://github.com/francescoberardi861-svg)
- [Richard Meoli](https://github.com/RichardBoy05)
- [Gabriele Pullano](https://github.com/gpullano)
- [Giorgio Rapetti](https://github.com/g-rapetti)
