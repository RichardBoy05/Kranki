## 1.4 Standard, linee guida, procedure

Per garantire uniformità e ordine durante l'intero ciclo di sviluppo, il team si impegna a rispettare un set definito di regole e procedure interne.

### 1.4.1 Standard linguistici
È adottata una rigorosa separazione linguistica per evitare ambiguità:
* **Inglese:** lingua esclusiva per la nomenclatura nel codice sorgente, per i commenti *in-line* e per la generazione della documentazione tecnica *JavaDoc*.
* **Italiano:** lingua designata per la documentazione formale di progetto, per le comunicazioni interne sulle piattaforme di gestione e per i messaggi di commit.

### 1.4.2 Standard di codifica e ambiente di sviluppo
Lo sviluppo del codice Java rispetterà le *Java Code Conventions* definite da Oracle, supportate operativamente dall'adozione di un profilo personalizzato del Formatter integrato di Eclipse (configurato con indentazione a 4 spazi e lunghezza massima di riga a 120 caratteri) per garantire uniformità stilistica tra tutti i membri del team. L'ambiente di sviluppo integrato (IDE) standardizzato per tutti i membri del team è Eclipse, integrato con Maven per la gestione strutturata e condivisa delle dipendenze esterne.

### 1.4.3 Procedure di versionamento e collaborazione
Per la gestione del repository GitHub il team adotta l'approccio *Feature Branch Workflow*. L'intero flusso collaborativo è regolamentato e documentato nel file interno [CONTRIBUTING.md](https://github.com/RichardBoy05/Kranki/blob/main/CONTRIBUTING.md), che funge da riferimento per gli sviluppatori.

### 1.4.4 Linee guida per i commit
Per garantire la leggibilità e l'ispezionabilità della cronologia del repository, i messaggi di commit devono essere mantenuti sintetici e strettamente descrittivi dell'azione svolta, fornendo un riepilogo immediato delle modifiche applicate.
