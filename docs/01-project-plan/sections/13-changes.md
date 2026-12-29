## 1.13 Cambiamenti

Rispetto alla versione `1.0` approvata del *Project Plan*, nella revisione `1.1` sono state introdotte le seguenti modifiche:

* **Introduzione del modulo `kranki-app` e stratificazione rigida (Sez. 1.10):** per mantenere il pieno disaccoppiamento tra UI e persistenza anche con salvataggi locali frequenti, `kranki-ui` dipende ora esclusivamente da `kranki-core`, mentre il collegamento iniziale tra i moduli del sistema è demandato al modulo di avvio `kranki-app`.
* **Aggiornamento della strategia di fallback sui conflitti (Sez. 1.6.2):** adeguata la mitigazione all'integrazione di Firebase su Java Desktop, sostituendo il riferimento al comportamento predefinito di Firebase con una politica di sovrascrittura esplicita (es. *Last-Write-Wins*).
* **Integrazione delle risorse software (Sez. 1.11.2):** esplicitata l'adozione di JavaFX e SceneBuilder per la realizzazione dell'interfaccia grafica.

Nella successiva revisione `1.2` sono state inoltre apportate le seguenti integrazioni:

* **Standard di codifica e formattazione condivisa (Sez. 1.4.2):** introdotto un profilo personalizzato del *Formatter* integrato di Eclipse (indentazione a 4 spazi, lunghezza massima di riga a 120 caratteri) per garantire uniformità stilistica in tutto il team.
* **Integrazione di JDepend per le metriche strutturali (Sez. 1.9.1):** affiancato **JDepend** (`jdepend-maven-plugin`) a *SonarCloud*/*SonarLint* per il calcolo delle metriche architetturali di package (*Robert C. Martin*) e la verifica dell'assenza di dipendenze cicliche, superando le incompatibilità riscontrate con *Stan4J* sui JDK recenti.

Nella revisione `1.3` è stato ridefinito il perimetro dei requisiti opzionali effettivamente implementati.

* **Requisiti esclusi dall'implementazione:** oltre ai requisiti già classificati come *WON'T* (`REQ-12`, `REQ-15`, `REQ-18`, `REQ-25`), non verranno implementati:
  * **`REQ-03`** (*Risoluzione dei conflitti di sincronizzazione*);
  * **`REQ-05`** (*Condivisione pubblica dei mazzi*);
  * **`REQ-10`** (*Supporto multimediale nelle Flashcard*);
  * **`REQ-24`** (*Sistema globale di Undo/Redo*).
* **Implementazione parziale di `REQ-11` (*Tipologie di Flashcard speciali*):** rispetto alle varianti originariamente previste, l'opzione *Type in the Answer* non viene implementata, mantenendo esclusivamente il supporto al modello *Carta Invertita*.
* **Implementazione parziale di `REQ-20` (*Preferenze globali e automatismi*):** rispetto alle funzionalità originariamente previste, non viene implementato nelle preferenze globali il comando manuale per seppellire in blocco tutte le nuove *Flashcard*, in quanto l'operazione di seppellimento risulta già gestibile direttamente tramite il *Browser*, mantenendo le restanti impostazioni di sistema.