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
