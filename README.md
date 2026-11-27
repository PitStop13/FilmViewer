<p align="center">
  <img src="docs/banner.png" alt="FilmViewer Banner" width="680"/>
</p>

<p align="center">
  <b>Un'interfaccia web moderna, veloce e intuitiva per esplorare, guardare e scaricare film e serie TV per uso personale.</b><br/>
  Watch Party JAM sincronizzato in tempo reale, streaming player HLS con modalità Riempi Schermo (rimozione barre nere per PC e mobile in stile Netflix), App Android dedicata a schermo intero (<code>SC-Panel.apk</code>), catalogo dinamico di Film e Serie TV, auto-recovery intelligente del dominio, motore di download persistente con pausa/ripresa/cancellazione pulita, I miei Preferiti (❤️), 9 temi personalizzati (incluso Nero OLED) e gestione multi-utenza con ruoli e richieste.
</p>

<p align="center">
  <a href="#-guida-allinstallazione"><img src="https://img.shields.io/badge/Installazione-CasaOS_%7C_Windows_%7C_macOS_%7C_Linux-brightgreen?style=flat-square" alt="Install"/></a>
  <a href="#-funzionalità-principali"><img src="https://img.shields.io/badge/Funzionalità-JAM_Watch_Party_%2B_Streaming_%2B_Download_%2B_AutoDomain_%2B_MultiUser-orange?style=flat-square" alt="Features"/></a>
  <a href="#-crediti-e-disclaimer"><img src="https://img.shields.io/badge/Licenza-MIT_%7C_Non--Commercial-blue?style=flat-square" alt="License"/></a>
</p>

---

## 📌 Panoramica

FilmViewer è un'applicazione web moderna concepita per la fruizione domestica e privata tra amici e familiari. Combina l'esperienza d'uso di un catalogo in stile Netflix con un player streaming HLS ad alta risoluzione (con modalità Riempi Schermo per eliminare le barre nere sia su computer sia tramite pinch-to-zoom su mobile), la sincronizzazione **JAM Watch Party** per guardare contenuti assieme a distanza, un avanzato motore di download parallelo e un sistema di auto-aggiornamento intelligente che previene qualsiasi interruzione dovuta ai cambi di dominio della sorgente.

<p align="center">
  <img src="docs/home.png" alt="Schermata Principale" width="88%"/>
</p>

---

## ✨ Funzionalità Principali

### 🍿 JAM (Watch Party Sincronizzata in Tempo Reale)
- **Accesso Diretto dalla Barra Laterale (`#/jam`):** Ora accessibile direttamente dalla navigazione laterale per tutti gli utenti (sia amministratori sia utenti base). Ogni utente può creare o gestire le proprie stanze in totale autonomia.
- **Guarda Insieme a Distanza:** Crea una stanza istantanea o unisciti a una sessione con codice a 6 caratteri o tramite link diretto di invito copiabile con un clic.
- **Sincronizzazione Totale di Play, Pausa e Salto Temporale:** Quando un partecipante mette in pausa, riprende o salta in un punto del film, tutti i dispositivi connessi si sincronizzano all'istante con compensazione automatica della latenza.
- **Proposta di Visione Condivisa (Watch Party):**
  - Quando sei all'interno di una JAM e avvii la riproduzione di un titolo, compare a tutti i partecipanti un pop-up con la proposta di visione (*"TIZIO ha avviato la riproduzione di... Unisciti / Rifiuta"*).
  - La riproduzione rimane in attesa finché gli altri rispondono o finché il conduttore non decide di avviare subito.
  - Overlay informativo sullo stato di preparazione dei partecipanti (*In attesa*, *Pronto*).
- **Conto alla Rovescia Sincronizzato (3... 2... 1... VIA!):** Non appena tutti i partecipanti hanno preparato il flusso, scatta un countdown animato a schermo intero sincronizzato al millisecondo, facendo partire la visione esattamente nello stesso istante per tutti.
- **Chat e Presenza Live:** Pannello laterale per chattare durante la visione, contatore partecipanti con avatar, indicatore di stato della connessione MQTT/WebSocket sicura e auto-riconnessione silenziosa.

---

### 🚀 Motore ad Alte Prestazioni & Zero Latenza (Ultra-Fast)
- **Image Proxy con Cache su Disco Locale:** Tutte le locandine e i poster scaricati vengono memorizzati in una cache locale su disco (`tmp/img_cache`). Le visite successive servono le immagini in **<1ms** a costo di rete zero.
- **Worker Pool Dedicato (Anti-Starvation):** Le richieste grafiche operano su un `ThreadPoolExecutor` isolato (`img-proxy`), impedendo alla coda delle immagini di saturare il thread pool di FastAPI: ricerche, avvio streaming e caricamento pagine rimangono sempre istantanei.
- **Avvio Streaming HLS Accelerato:** Risoluzione ultra-rapida dell'embed video (<1 secondo) e prefetch in background asincrono della chiave di decifrazione AES-128: la riproduzione inizia all'istante senza attese.
- **Home Shelves Ottimizzate:** Caricamento snello e fulmineo dei caroselli principali (Di tendenza, Nuove uscite, Top 10, Film e Serie popolari) con caching intelligente condiviso.
- **Connection Pooling Globale:** Connessioni HTTP riutilizzabili con keep-alive e fail-fast intelligente su timeout DNS/TLS.

---

### 🌐 Auto-Recovery e Rotazione Intelligente del Dominio
- **Monitoraggio e Ricerca Automatica:** Le piattaforme sorgente cambiano periodicamente dominio. FilmViewer interroga in background i canali ufficiali e rileva istantaneamente il nuovo indirizzo.
- **Auto-Recovery in Streaming:** Se durante la riproduzione o la preparazione dello streaming si verifica un errore di connessione (`Connection Refused`), FilmViewer attiva istantaneamente il controllo del dominio e tenta automaticamente il ripristino del flusso senza bloccare l'utente.
- **Triplo Filtro di Sicurezza:**
  1. *Filtro del Nome:* Accetta esclusivamente domini conformi alla struttura ufficiale (`streaming(community|unity)...`).
  2. *Anti-SSRF su IP Pubblici:* Risolve il DNS e rifiuta rigorosamente IP locali, loopback (localhost) o reti private.
  3. *Verifica Runtime della Firma:* Interroga il server e verifica che risponda con la versione e l'architettura autentica prima di prenderlo in considerazione.
- **Due Modalità di Applicazione:**
  - *Con Notifica e Banner (Default):* Propone il nuovo dominio con un banner in cima all'interfaccia; basta un clic su **"Applica"** per confermarlo e aggiornare all'istante l'intero catalogo, le ricerche e lo stato di connessione in tempo reale **senza bisogno di ricaricare la pagina (Zero F5)**.
  - *Zero-Click (`domain_auto_apply`):* Se abilitato nelle Impostazioni, FilmViewer aggiorna il dominio da solo non appena quello vecchio scade, svuotando all'istante le cache DNS, immagini e catalogo senza interruzioni.
- **Trigger Reattivo & Pulsante "Controlla ora":** Il controllo scatta automaticamente se una richiesta fallisce (con protezione anti-stampede di 10 minuti) oppure manualmente su richiesta dell'amministratore.

---

### ⚡ Engine di Download Ultra-Rapido & Gestione Coda
- **Download Multi-Thread con AdaptiveLimiter:** Algoritmo intelligente a scaricamento parallelo che massimizza la velocità di download e previene blocchi o ban temporanei da parte del CDN.
- **Pausa, Ripresa e Cancellazione Istantanea:**
  - **Pausa / Resume:** Metti in pausa qualsiasi download e riprendilo in un secondo momento riscaricando unicamente i segmenti mancanti.
  - **Cancellazione Pulita:** Cliccando sulla **X** durante il download o mentre è in pausa, il worker viene terminato all'istante, la memoria RAM viene disallocata, i file temporanei vengono cancellati dal disco e la lista si aggiorna immediatamente in tempo reale senza errori.
- **Coda Persistente su SQLite:** I download programmati, completati, falliti o interrotti da un riavvio vengono salvati nel database SQLite (`panel.db`) e ripristinati automaticamente all'avvio.
- **Multi-Traccia Audio & Sottotitoli:** Possibilità di selezionare la lingua audio desiderata e scaricare i sottotitoli incorporati nel contenitore video (.mkv/.mp4) o come file `.vtt` separati.
- **Muxing con FFmpeg & Naming Personalizzato:** Assemblaggio continuo con FFmpeg e template di rinomina dei file personalizzabili (compatibili al 100% con Plex, Jellyfin ed Emby).

---

### ❤️ I miei Preferiti ("Mi piace")
- **Salva Film e Serie TV con un Clic:** Cliccando sul pulsante a forma di cuore ❤️ su qualsiasi film o serie TV, il titolo viene aggiunto all'istante alla tua lista personale dei preferiti per ricordarti di guardarlo.
- **Sezione Dedicata con Filtri:** Visualizza tutti i tuoi titoli salvati in una griglia elegante con filtri rapidi per categoria (*Tutti*, *Film*, *Serie TV*) e badge informativi.
- **Avvio Immediato & Gestione Rapida:** Avvia direttamente la riproduzione in streaming con il tasto rapido **"Guarda"**, apri la scheda di dettaglio o rimuovilo in qualunque momento con un altro clic sul cuore.
- **Supporto Multi-Profilo & Ospite:** Ogni utente ha la propria lista di preferiti, accessibile e sincronizzata sia per gli account registrati sia in modalità aperta.

---

### 🎬 Catalogo Dinamico & Raccomandazioni Intelligenti
- **Home Page Sempre Nuova:** Classifiche aggiornate (Top 10 di oggi, Di tendenza, Aggiunti di recente) e caroselli a rotazione divisi per Film e Serie TV per non mostrare mai una pagina statica.
- **Supporto Completo per Film e Serie TV:** Motore di ricerca universale con filtri rapidi e visualizzazione schede dettagliate con trame, generi, stagioni, episodi, trailer e stato in libreria.
- **"Perché hai guardato...":** Algoritmo di raccomandazione personalizzato basato sulla reale cronologia di visione dell'utente.
- **Navigazione a Zero Latenza (Stale-While-Revalidate):** I dati del catalogo e le locandine vengono pre-risolti e serviti con latenza percepita di 0 ms.

---

### ▶️ Web Player HLS Integrato & "Continua a Guardare"
- **Streaming Diretto nel Browser e in App:** Guarda film, serie TV e file locali con un click senza dover attendere il completamento del download (con remux automatico MKV → MP4 per piena compatibilità su iOS/Safari).
- **Pinch-to-Zoom & Modalità Riempi Schermo (Mobile & Desktop in Stile Netflix):**
  - **Su PC e Computer Desktop:** Clicca sul pulsante **"Riempi"** (icona aspect ratio) nella barra dei controlli o nell'intestazione a schermo intero, oppure premi il tasto rapido **`Z`** (o `C`) da tastiera: le barre nere (letterbox/pillarbox) scompaiono all'istante forzando il video a occupare l'intero schermo o finestra (`object-fit: cover`). Con un altro clic o premendo nuovamente `Z`, il video torna immediatamente alle proporzioni originali con le barre nere (`object-fit: contain`).
  - **Su Smartphone e Tablet (Mobile):** Trascina verso l'esterno con due dita (pinch-out) per riempire lo schermo ed eliminare le barre nere; rimpicciolisci verso l'interno con due dita (pinch-in) per tornare alla modalità originale con barre nere.
  - **Feedback Visivo e Tattile:** Badge pill a comparsa dinamica in stile Netflix (*"Riempi schermo"* / *"Originale"*), feedback aptico con micro-vibrazione su mobile e transizione CSS ultra-fluida.
  - **Zero conflitti:** Funziona perfettamente sia su PC che su dispositivi touch/mobile senza interferire con i controlli del player, la timeline o la barra dei comandi.
- **Schermo Intero Nativo sul Tag `<video>`:**
  - Espansione nativa a tutto schermo del tag video sia su desktop (PC) che su dispositivi mobili (smartphone e tablet).
  - Rotazione orizzontale (landscape) fluida sui telefoni senza ostacoli visivi.
  - Interfaccia libera da pulsanti flottanti o elementi sovrapposti invasivi: controlli nativi del browser sempre accessibili e auto-hide dopo l'inattività.
- **Passaggio Automatico al Prossimo Episodio ("Zero Interruzioni"):**
  - Durante la visione di serie TV e file locali (`#/files`), non appena l'episodio giunge al termine naturale o si scorre la barra di riproduzione fino al fondo della puntata (`remaining <= 1s`), il player avvia direttamente e in automatico il prossimo episodio.
  - Nessun popup o conto alla rovescia che copre la scena finale: transizione fluida e continua anche rimanendo in modalità a schermo intero.
  - Risoluzione intelligente della puntata successiva (incluso il cambio automatico alla stagione seguente al termine dell'ultima puntata).
- **Intestazione a Schermo Intero (Fullscreen Header) ad Alta Leggibilità:**
  - Intestazione superiore moderna in stile streaming con titolo dell'opera in 22px ultra-bold, badge pill ad alto contrasto per la serie (`S1 : E2`) o per il film (`Film`), titolo della puntata e pulsante rapido **"Esci (F)"** affiancato dal tasto freccia.
  - Sfumatura superiore cinematografica con `backdrop-filter: blur(8px)` che garantisce contrasto e leggibilità assoluta su qualsiasi scena.
  - Comportamento mouse intelligente: l'intestazione si mostra all'avvio a schermo intero e sui movimenti del mouse, rimanendo permanentemente visibile finché il cursore staziona sopra di essa.
- **Risoluzione Automatica per Serie TV:** Seleziona in automatico l'ultimo episodio guardato o avvia il primo episodio di default, con passaggio fluido all'episodio successivo.
- **Selettore Risoluzione & Audio:** Scelta rapida della qualità video (Auto, 1080p, 720p, 480p) e selezione delle tracce audio disponibili.
- **Set Completo di Scorciatoie da Tastiera:**
  - `Spazio` o `K`: Play / Pausa.
  - `Freccia Destra` / `Freccia Sinistra` o `L` / `J`: Salto rapido di ±10 secondi avanti/indietro.
  - `Shift + Frecce`: Salto rapido di ±30 secondi avanti/indietro.
  - `0` - `9`: Salto rapido a percentuale del film (`0` = inizio/riavvia, `1` = 10%, `5` = 50%, `8` = 80%, ecc.).
  - `Home` / `End`: Salto immediato all'inizio o alla fine del film.
  - `Freccia Su` / `Freccia Giù`: Regolazione volume a passi di ±10%.
  - `M`: Disattiva o riattiva l'audio (Muto / Unmute).
  - `Z` o `C`: Riempi schermo / Rimuovi barre nere (Crop to Fill).
  - `F`: Attiva/disattiva la modalità a schermo intero (HTML5 Fullscreen reale).
  - `Doppio Clic` sul video: Entra o esce rapidamente dallo schermo intero.
- **Continua a Guardare Persistente:** Progresso salvato automaticamente alla pausa e alla chiusura (senza spam di polling di rete durante la riproduzione), con visualizzazione immediata in Home Page e pulsanti per riprendere con precisione o ricominciare dall'inizio. Rimozione automatica a visione ultimata (≥95%). Transizione hover stabilizzata senza sfarfallii o linee mancanti.

---

### 👥 Multi-Utenza, Ruoli & Sistema di Richieste
- **Profili Protetti:** Autenticazione locale sempre attiva all'avvio con hash bcrypt per le password, cookie di sessione sicuri e blocco temporaneo anti brute-force dopo 10 tentativi errati.
- **Ruoli & Permessi Granulari:**
  - **Amministratore:** Controllo completo delle impostazioni di rete, gestione sorgente, librerie disco, approvazione richieste e gestione utenti.
  - **Utente Base:** Accesso indipendente allo streaming, cronologia personale e invio di richieste.
- **Flusso Richieste con Notifiche SSE:** Gli utenti possono richiedere titoli non ancora presenti sul server; gli amministratori possono approvare, rifiutare o avviare il download con aggiornamento in tempo reale (badge campanella e notifiche push interne).
- **File Manager Multi-Root (`#/files`) & Pulizia Automatica:** Sezione dedicata per consultare e spostare i file tra tutte le librerie configurate (`videos`, `film`, `tv`) con selettore visuale delle cartelle; l'eliminazione di un elemento ripulisce fisicamente i file e le cartelle vuote.

---

### 📱 App Android Fullscreen (`SC-Panel.apk`), PWA & Ottimizzazione Mobile
- **App Android Nativa Scaricabile (`SC-Panel.apk`):**
  - Scaricabile direttamente dal menu laterale o dalla schermata di login del pannello (**Scarica App Android**).
  - Si apre **a schermo intero** senza barra degli indirizzi o schede di Chrome, collegandosi direttamente all'IP locale del tuo server (`http://<IP-SERVER>:9876`, modificabile in qualsiasi momento dal menu *Cambia server* o dalla schermata di errore).
  - Mantiene la sessione salvata tramite cookie persistenti, supporta la riproduzione video fullscreen con rotazione automatica in orizzontale e il download diretto dei file.
- **PWA & Icone Dedicate:** Supporto completo a `manifest.webmanifest` (icone PNG 192px/512px/maskable) e Service Worker per installazione su HTTPS o aggiunta alla schermata Home su iOS/Safari.
- **UX Mobile Fluida a 60 FPS:** Barra di navigazione inferiore dedicata (*Home, Preferiti, Richieste, Download, File*), scroll touch nativo accelerato su GPU (senza listener globali bloccanti né `backdrop-filter` pesanti sulle card), pillole filtro scorrevoli su riga singola e header compatto.

---

### 🎨 Design Moderno & Reattivo (Smart TV, PC & Mobile)
- **Estetica Premium:** Interfaccia raffinata con palette armoniose, badge di stato chiari e micro-animazioni fluide.
- **Selettore Temi Personalizzati (9 Stili, Incluso Nero OLED):** Personalizza l'aspetto dell'applicazione con un clic dall'icona nella barra superiore o dalle Impostazioni. Temi disponibili: *Blu Notte* (Default), *Rosa Neon*, *Verde Smeraldo*, *Arancione Fuoco*, *Bianco Perla* (Luminoso), *Viola Galassia*, *Ciano Abissale*, *Nero OLED* (100% nero assoluto perfetto per TV e display OLED/AMOLED) e *Rosso Rubino*.
- **Indicatore di Stato della Connessione in Tempo Reale:** Badge dinamico nella barra superiore che mostra costantemente lo stato operativo della connessione: *Live* (verde), *Connessione in corso* (arancione/pulsante) o *Mancante/Disconnesso* (rosso) con riconnessione automatica in background.
- **Card e Locandine Perfettamente Proporzionate & Uniformi:** Dimensioni rigorosamente uniformi e bilanciate in stile cinema/Netflix su tutte le sezioni (Home, Ricerca, Preferiti), eliminando qualsiasi disparità di altezza o larghezza tra i titoli.
- **Completamente Responsive:** Layout ottimizzato per l'uso da smartphone, tablet, computer e browser per Smart TV. Sui display mobili le card non vengono tagliate sui bordi e garantiscono uno scroll orizzontale tattile fluido.
- **DNS Cache In-Memory:** Cache interna ad alta velocità che elimina i ritardi di risoluzione DNS tipici dei container Docker su Windows e Linux.

---

## 🚀 Guida all'Installazione

### 🏠 CasaOS (Home Server / NAS)

#### Metodo 1: Dall'interfaccia web di CasaOS (Consigliato)

1. Nella dashboard di CasaOS, clicca sul pulsante **"+"** (in alto a destra nella sezione App) e seleziona **"Installa un'applicazione personalizzata"** (*Install a customized app*).
2. In alto a destra della finestra, clicca sull'icona **"Importa"** (`</>` o icona file).
3. Incolla il seguente codice Docker Compose completo:

```yaml
name: filmviewer
services:
  filmviewer:
    image: ghcr.io/pitstop13/filmviewer:latest
    container_name: filmviewer-panel
    ports:
      - "9876:9876"
    volumes:
      # Cartella sul tuo NAS/Server dove memorizzare i download video
      - /DATA/Storage/nas/Download-Film:/app/videos
      # Cartella per configurazione, database utenti e stato persistente
      - /DATA/AppData/FilmViewer/config:/app/config
    environment:
      - HOST=0.0.0.0
      - PORT=9876
      - VIDEOS_DIR=/app/videos
      - DB_FILE=/app/config/panel.db
      - DATA_FILE=/app/config/data.json
      - SCHEDULE_FILE=/app/config/schedule.json
      - COOKIE_SECURE=0
      - COOKIE_SAMESITE=lax
      - TRUST_PROXY_HEADERS=0
    restart: unless-stopped
    x-casaos:
      ports:
        - container: "9876"
          description:
            en_us: Porta interfaccia Web FilmViewer
      volumes:
        - container: /app/videos
          description:
            en_us: Cartella video e download
        - container: /app/config
          description:
            en_us: Configurazione e database
x-casaos:
  architectures:
    - amd64
    - arm64
    - arm
  main: filmviewer
  description:
    en_us: Modern web interface to stream and download movies and TV series for personal use.
    it_it: Interfaccia web per guardare e scaricare film e serie TV con player HLS integrato, auto-domain e download rapido.
  tagline:
    en_us: Streaming & Downloader
    it_it: Streaming & Downloader
  developer: FilmViewer
  author: PitStop13
  icon: https://raw.githubusercontent.com/PitStop13/FilmViewer/main/docs/logo.png
  thumbnail: https://raw.githubusercontent.com/PitStop13/FilmViewer/main/docs/logo.png
  title:
    en_us: FilmViewer
  index: /
  port_map: "9876"
```

4. Clicca su **"Invia"** (*Submit*). I parametri principali risulteranno già precompilati.
5. Clicca su **"Installa"** e attendi il completamento.
6. Apri FilmViewer cliccando sulla sua icona o collegandoti a: 👉 **`http://<IP-DEL-TUO-SERVER>:9876`**

#### Metodo 2: Da Terminale (o SSH)
```bash
cd /DATA/AppData
git clone https://github.com/PitStop13/FilmViewer.git
cd FilmViewer
docker compose up -d --build
```

---

### 🪟 Windows (10 / 11)

#### 🌟 Opzione 1: Con Docker Desktop e Script Automatico (Consigliato per Tutti)

Grazie allo script **`avvia_filmviewer.bat`**, non serve alcuna conoscenza tecnica o uso del terminale: una volta posizionato il progetto, basta un semplice doppio clic per avviare l'intera applicazione e premere INVIO per spegnere tutto liberando la memoria del computer.

##### 1. Prerequisiti
- **Docker Desktop per Windows**: scaricalo e installalo dal sito ufficiale [docker.com](https://www.docker.com/products/docker-desktop/) (durante l'installazione mantieni abilitato l'uso del motore WSL 2).
- **Git per Windows** (consigliato per aggiornamenti automatici del codice): scaricalo da [git-scm.com](https://git-scm.com/download/win).

---

##### 2. Posizionamento del Progetto nella cartella `C:\Film`
Per consentire allo script di funzionare ovunque tu decida di collocarlo (es. sul Desktop), il progetto deve risiedere nella cartella principale **`C:\Film`**.

Apri **PowerShell** o il **Prompt dei comandi** (CMD) ed esegui:
```powershell
git clone https://github.com/PitStop13/FilmViewer.git C:\Film
```
*(In alternativa: se scarichi il pacchetto ZIP da GitHub, estrailo in modo che i file del progetto si trovino direttamente all'interno della cartella `C:\Film`).*

---

##### 3. Copia lo Script `avvia_filmviewer.bat` dove preferisci (es. Desktop)
- Entra nella cartella `C:\Film`.
- Individua il file **`avvia_filmviewer.bat`**.
- **Copia o crea un collegamento** di `avvia_filmviewer.bat` sul tuo **Desktop** (o in qualsiasi altra cartella ti sia comoda, o aggiungilo alla barra delle applicazioni).
- In questo modo potrai avviare FilmViewer comodamente con un doppio clic dalla scrivania senza mai dover navigare dentro `C:\Film`.

---

##### 4. Avvio con Doppio Clic (Cosa fa in automatico lo script)
Fai semplicemente **doppio clic su `avvia_filmviewer.bat`**:
1. 📂 **Punta automaticamente alla directory**: lo script si sposta in automatico su `C:\Film` anche se è stato avviato dal Desktop o da un'altra cartella.
2. 🐳 **Avvia Docker Desktop**: se Docker Desktop non è ancora in esecuzione, lo avvia in automatico e attende che il motore di virtualizzazione sia pronto.
3. 🔄 **Verifica gli aggiornamenti**: esegue in background `git pull` per scaricare automaticamente eventuali correzioni o nuove funzionalità rilasciate.
4. ⚙️ **Avvia il container**: compila e attiva il container FilmViewer tramite `docker compose up -d --build`.
5. 🌐 **Apre il browser**: apre in automatico Google Chrome (o il tuo browser predefinito) all'indirizzo 👉 **`http://localhost:9876`**.
6. ⏳ **Rimane aperto e pronto**: la finestra nera del terminale rimane aperta durante la visione indicando che FilmViewer è attivo.

---

##### 5. Spegnimento Corretto e Rilascio Completo della RAM
> 💡 **PERCHÉ QUESTA FINESTRA DEL TERMINALE RESTA APERTA?**  
> Docker Desktop e i container (processo `vmmem` di Windows) possono occupare diversi gigabyte di memoria RAM se lasciati attivi in background quando non servono.

Quando hai finito di guardare il tuo film o la serie TV:
1. Torna sulla finestra del terminale di **FilmViewer**.
2. **Premi INVIO sulla tastiera**.
3. Lo script provvederà in automatico a:
   - Spegnere e rimuovere il container (`docker compose down`).
   - Chiudere completamente Docker Desktop.
   - Spegnere il sottosistema WSL (`wsl --shutdown`), **liberando istantaneamente il 100% della memoria RAM** utilizzata.

---

#### 💻 Opzione 2: Avvio Manuale da Terminale (Docker Compose)
Se preferisci gestire manualmente Docker da riga di comando senza lo script automatico:
```powershell
cd C:\Film
docker compose up -d --build
```
Apri il browser su: 👉 **`http://localhost:9876`**  
Per spegnere quando hai terminato:
```powershell
docker compose down
```

---

#### 🐍 Opzione 3: Senza Docker (Python Locale)
1. Installa **Python 3.11+** e **FFmpeg** (assicurandoti che `ffmpeg` sia aggiunto al PATH di sistema).
2. Nel terminale posizionati nella cartella ed esegui:
   ```powershell
   cd C:\Film
   pip install -r requirements.txt
   python main.py
   ```
3. Apri il browser su: 👉 **`http://localhost:9876`**


---

### 🍏 macOS (Apple Silicon & Intel)

#### Con Docker Desktop
```bash
git clone https://github.com/PitStop13/FilmViewer.git
cd FilmViewer
docker compose up -d --build
```
Apri il browser su: 👉 **`http://localhost:9876`**

#### Senza Docker (Homebrew)
```bash
brew install python ffmpeg git
git clone https://github.com/PitStop13/FilmViewer.git
cd FilmViewer
pip3 install -r requirements.txt
python3 main.py
```
Apri il browser su: 👉 **`http://localhost:9876`**

---

## 🎯 Configurazione e Primo Accesso

1. **Creazione Account Amministratore:**
   - Alla prima apertura dell'indirizzo `http://localhost:9876` o `http://<IP-SERVER>:9876`, comparirà la procedura guidata per impostare username e password dell'account **Admin**.
2. **Creazione Profili Aggiuntivi:**
   - Dall'account admin, accedi alla sezione **Impostazioni → Utenti** per aggiungere nuovi account con ruolo Amministratore o Utente Base.
3. **Cartella di Download:**
   > ⚠️ **NOTA SUI VOLUMI DOCKER / CASAOS:**  
   > Nel campo del percorso video dell'interfaccia web lascia o inserisci **`/app/videos`** (valore predefinito).  
   > **Non inserire percorsi fisici dell'host come `C:\...` o `/DATA/...`**: il container Docker utilizza `/app/videos` come mount point interno collegato alla tua cartella reale.

---

## 📜 Crediti e Disclaimer

### Crediti
Questo progetto è basato ed estende il codice di **Edoardo Fiore**, autore del repository open source [StreamingCommunity-downloader](https://github.com/EdoardoFiore/StreamingCommunity-downloader), concesso sotto licenza [MIT](https://github.com/EdoardoFiore/StreamingCommunity-downloader/blob/main/LICENSE).

### Progetto Personale & Senza Fini di Lucro
- Questo software è sviluppato e mantenuto **esclusivamente per uso personale, privato e senza fini di lucro**.
- Non contiene annunci pubblicitari, non offre servizi a pagamento, non vende nulla e non richiede donazioni.

### Disclaimer Legale
Questo programma è un client software concepito a scopo didattico, di studio e di ricerca sui protocolli di streaming multimediale HLS.  
L'applicazione **non memorizza, non ospita, non ritrasmette e non distribuisce alcun file multimediale o materiale protetto da copyright**. Tutte le informazioni e i flussi vengono richiesti direttamente dai server pubblicamente accessibili sul web.  
L'utente finale è l'unico responsabile dell'utilizzo dello strumento e del rispetto delle normative sul diritto d'autore vigenti nel proprio paese.
