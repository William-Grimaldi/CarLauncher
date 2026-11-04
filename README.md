# CarLaucherThatSucks
A vibe-coded phone car laucher that as minimal feature because my car doesn't support anything ad i don't want to pay anything.

Launcher Android per l'auto, **solo verticale**, tema scuro e pulsanti grandi. Niente Google Play Services, niente account, niente chiavi API.

## Funzioni

| Sezione | Cosa fa |
|---|---|
| **Velocità** | km/h letti dal GPS del telefono (con stima da distanza/tempo se il chip non fornisce la velocità). Serve la **posizione esatta**: con quella approssimativa il GPS non parte. La spia in alto dice cosa manca — "GPS bloccato" (posizione esatta non concessa), "GPS spento", "Cerco GPS" (nessun segnale, es. al chiuso) — e toccandola porta all'impostazione giusta. |
| **Limite di velocità** | Cartello accanto al quadrante con il limite della strada percorsa, da [OpenStreetMap](https://www.openstreetmap.org) tramite l'API Overpass (gratuita, senza chiave): scarica le strade nel raggio di 500 m e sceglie quella più vicina e allineata con la direzione di marcia. Oltre il limite (+3 km/h) il numero diventa ambra. Serve la connessione; dove OSM non ha il dato il cartello non compare. |
| **Meteo** | Icona + temperatura da [Open-Meteo](https://open-meteo.com) (gratuito, senza chiave). Usa GPS, rete, "fused" e posizione passiva; se non c'è nessuna posizione usa la **città di riserva** impostata nelle impostazioni. Tocca per aggiornare. |
| **Navigazione (CoMaps)** | Pulsante nel footer: se CoMaps sta navigando apre la **modalità guida** — CoMaps a schermo intero (mappa, percorso, indicazioni) con sopra un pannello trascinabile con velocità e controlli musicali e un tasto per tornare alla home. Altrimenti apre la ricerca della destinazione (e poi la modalità guida). Richiede il permesso "mostra sopra altre app". |
| **Telefono** | Integrato nel launcher: griglia di contatti preferiti con foto (scelti dalla rubrica) e tastierino. Un tocco = chiamata. |
| **Assistente** | Pulsante nel footer. Se **Claude** è installato mostra la forma della sua icona (solo la sagoma, chiara su fondo scuro e scura su fondo chiaro) e apre l'assistente di Claude (overlay `AppOnlyAssistantOverlay`; in alternativa la scorciatoia "modalità vocale" o l'app). Altrimenti mostra il microfono 🎤 e apre l'assistente digitale del telefono, lo stesso del tasto di accensione tenuto premuto. |
| **Dashcam** | Pulsante 📹 nel footer: avvia subito la registrazione con la fotocamera posteriore, con l'audio se hai concesso il microfono (chiesto una volta sola, facoltativo), in un servizio in primo piano: continua anche con CoMaps aperto o lo schermo spento. Registrazione in loop: spezzoni da 3 minuti, tiene gli ultimi 30 minuti (Movies/CarLauncher Dashcam). In alto "● REC" con la durata: toccalo (o "Salva" nella notifica) per mettere al sicuro gli **ultimi 10 minuti** in Movies/CarLauncher Dashcam Salvati, che il loop non cancella. Un altro tocco su 📹 (o "Ferma") chiude lo spezzone e ferma. |
| **Sfondo** | Impostazioni → Sfondo: quello del tema, un colore (campioni o codice `#RRGGBB`; con un colore chiaro il launcher passa da solo al tema chiaro) oppure un'immagine dalla galleria, copiata nell'app e velata per tenere leggibili i numeri. |
| **Musica** | Copertina, titolo, artista, avanzamento e controlli ⏮ ⏯ ⏭ della sessione multimediale attiva (Spotify, VLC, YouTube Music, radio, …). |
| **Notifiche** | Ultime notifiche (escluse quelle silenziose) con app, ora, titolo e testo; tocca per aprirle, ✕ per eliminarle, “Cancella tutte”. Sotto i messaggi, le **risposte suggerite** dal telefono (risposte intelligenti di Android) o dall'app: un tocco e la risposta parte. |
| **Stile** | "Quadro strumenti di notte" su base Material You: la velocità domina in un quadrante ad arco, superfici grafite tonali, una sola retroilluminazione (il colore dinamico dello sfondo), spie ambra per gli avvisi, numeri in Barlow Semi Condensed (font ispirato alla segnaletica stradale, licenza OFL). Tema chiaro/scuro di sistema. |
| **Footer** | App · Navigazione · Telefono · fino a 3 app fissate (tieni premuta un'app nel drawer) · Dashcam · Assistente. Le impostazioni sono nel drawer delle app (⚙). |

L'orientamento è bloccato in verticale (`screenOrientation="portrait"` + richiesta a runtime).

## Primo avvio

1. Concedi il permesso **Posizione** (velocità e meteo).
2. Concedi l'**Accesso alle notifiche** (serve per notifiche, controlli musica e manovre di CoMaps).
   Su Android 13+ con APK installato a mano: *Impostazioni → App → Car Launcher → ⋮ → Consenti impostazioni con restrizioni*, poi riprova.
3. *Impostazioni → Imposta come launcher predefinito* e scegli **Car Launcher**.
4. Opzionale: in impostazioni (drawer app → ⚙) imposta la **città di riserva** per il meteo.

CoMaps va installato a parte (es. da [F-Droid](https://f-droid.org/packages/app.comaps.fdroid/)). Le destinazioni vengono passate a CoMaps tramite URI `geo:`.

## Scaricare l'APK

Ogni push viene compilato da GitHub Actions (*Actions → Build APK → Artifacts*).

## Compilare in locale (Arch Linux e derivate)

```bash
sudo pacman -S --needed jdk17-openjdk android-tools
# SDK Android dall'AUR (es. con yay)
yay -S android-sdk-cmdline-tools-latest android-sdk-platform-tools android-platform
export ANDROID_HOME=/opt/android-sdk
sdkmanager --licenses

./gradlew testDebugUnitTest lintDebug assembleDebug   # test, lint e APK
./gradlew recordPaparazziDebug                        # screenshot in app/src/test/snapshots/images
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Struttura

```
app/src/main/java/com/carlauncherthatsucks/
├── MainActivity.kt            # activity HOME, solo verticale
├── LauncherViewModel.kt       # avvia/ferma GPS, media, meteo
├── dashcam/                # registrazione video in loop (CameraX, servizio in primo piano)
├── data/
│   ├── CarNotificationListener.kt  # notifiche + manovre CoMaps
│   ├── NotificationStore.kt
│   ├── MediaRepository.kt     # MediaSessionManager
│   ├── LocationRepository.kt  # velocità GPS (LocationManager)
│   ├── WeatherRepository.kt   # Open-Meteo
│   ├── SpeedLimit.kt          # limite di velocità da OpenStreetMap (Overpass)
│   ├── QuickReplies.kt        # risposte suggerite alle notifiche
│   ├── DeviceAssistant.kt     # Claude / assistente del telefono
│   ├── BackgroundImage.kt     # immagine di sfondo
│   ├── CoMaps.kt              # intent verso CoMaps
│   ├── AppsRepository.kt
│   └── Prefs.kt
└── ui/                        # Jetpack Compose
```
