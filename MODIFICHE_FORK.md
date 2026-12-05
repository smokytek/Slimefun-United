# Modifiche della fork

Questo documento descrive le differenze funzionali della build `4.10-26.2-ITALIANO-1.1.29`
rispetto al branch `dev` di [Slimefun United](https://github.com/Slimefun-United/Slimefun-United).
La cronologia originale e i sei commit iniziali della traduzione sono conservati.
Le modifiche successive sono registrate nei commit di questo repository.

## Compatibilità e dipendenze

- Compilazione per Java 25 e API Paper 26.2. La build è destinata alle versioni
  Paper 26.2 e 26.3 usate nei test locali; l'intera matrice delle versioni
  precedenti supportate dal progetto originale non è stata verificata.
- `SottoSopraHolograms` è una dipendenza obbligatoria. Gli ologrammi delle
  macchine e dei proiettori usano la sua API.
- `ItemsAdder`, `PlaceholderAPI` e `OneBlockCore` sono integrazioni facoltative.
  Per il ripristino degli ologrammi del proiettore serve anche
  `SottoSopraHolograms`.

## Lingua e testi

- Italiano predefinito per messaggi, guida, categorie, nomi, descrizioni e
  lore degli oggetti Slimefun. La selezione della lingua nella guida è stata
  disattivata per questa installazione.
- File YAML modificabili sotto `plugins/Slimefun/translations/it/`; le traduzioni
  degli oggetti sono applicate ai template effettivamente registrati, evitando
  la mutazione degli `SlimefunItemStack` immutabili.
- Supporto MiniMessage e migrazione dei vecchi formati testuali, con
  espansione delle variabili interne. Sono stati corretti percorsi nei quali
  alcuni oggetti continuavano a usare descrizioni o lore inglesi.
- Cache locale delle skin per ridurre le richieste ripetute a Mojang.

## Guida, comandi e integrazioni

- `/wiki` apre la documentazione italiana con i dialog di Paper. La
  configurazione è in `wiki.yml`.
- `/sfc calc <item>` calcola ricorsivamente le materie prime delle ricette
  Slimefun e degli addon. Il risultato è ordinato per quantità decrescente;
  la configurazione è in `calculator.yml`.
- `/sf reload` ricarica le configurazioni supportate; un argomento permette
  di ricaricare un singolo file, inclusi wiki, calcolatore e modelli piazzati.
- In modalità creativa, Maiusc più clic sulla guida permette di ottenere
  l'oggetto selezionato, nel rispetto dei controlli previsti.
- PlaceholderAPI espone progresso, numero di ricerche sbloccate, percentuale,
  spesa in livelli e classifiche delle ricerche.
- Protezione OneBlockCore per l'interazione con blocchi e interfacce Slimefun,
  con un solo messaggio di accesso negato.
- Le casse di output sono state estese ai macchinari compatibili che producono
  oggetti.

## Modelli, macchine e ologrammi

- `config/placed-models.yml` associa ID Slimefun a modelli ItemsAdder.
  Sono supportati modelli blocco, furniture, overlay e orientamento dei
  modelli compatibili. Il modello dell'oggetto tenuto in mano può essere
  distinto da quello piazzato.
- La posa di furniture ItemsAdder viene confermata solo dopo la creazione
  valida delle entità richieste. Se ItemsAdder rifiuta il modello, la posa
  viene annullata e l'oggetto restituito in sopravvivenza, evitando la
  registrazione di un macchinario invisibile o vanilla.
- Gestione e pulizia degli ologrammi tramite SottoSopraHolograms per macchine,
  proiettori e integrazioni supportate. Sono incluse le visualizzazioni degli
  androidi configurate dalla fork.

## Backup e reset delle isole

- `IslandStorageBridge` offre snapshot, verifica preventiva, cancellazione e
  ripristino dei dati Slimefun per chunk e mondo, usati dalla build
  OneBlockCore 3.26.0.
- Il payload include dati dei blocchi, inventari, modelli piazzati, profili
  delle teste e ologrammi persistenti gestiti dalla fork. Il ripristino
  rigenera gli identificatori universali dei blocchi e verifica addon e
  dipendenze prima di alterare l'isola.
- Il reset e la cancellazione puliscono i record Slimefun e gli ologrammi
  gestiti nell'area interessata. I backup OneBlockCore precedenti al formato 2
  non contengono retroattivamente questi dati.
- Riferimenti a coordinate incorporati in dati opachi di addon e stati di
  lavorazione presenti soltanto in memoria non sono garantiti dal formato.

## Note di distribuzione

Gli ID degli oggetti Slimefun sono conservati. Installare una sola build di
Slimefun alla volta e creare un backup del server prima di sostituirla.
La compatibilità delle integrazioni dipende anche dalle versioni degli addon
installati sul server.
