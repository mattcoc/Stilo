# Stilo

![Stilo, appunti a mano per tablet Android](docs/screenshots/banner.webp)

**Appunti a mano per tablet Android, pensati per la penna.**

Stilo è un'app per scrivere, disegnare e annotare PDF con la penna, organizzando i quaderni in cartelle. È nata per studiare su un tablet Xiaomi con la sua penna, ma funziona su qualsiasi tablet Android 10 o successivo. È open source, non ha pubblicità, non raccoglie dati e funziona senza account.

[![Build](https://github.com/mattcoc/Stilo/actions/workflows/build.yml/badge.svg)](https://github.com/mattcoc/Stilo/actions/workflows/build.yml)
[![Licenza: GPL v3](https://img.shields.io/badge/licenza-GPLv3-blue.svg)](LICENSE)
![Android 10+](https://img.shields.io/badge/Android-10%2B-3DDC84.svg)

L'interfaccia è in italiano, inglese e russo: segue la lingua del tablet, oppure la scegli nelle impostazioni (Android 13 e successivi).

<p align="center">
  <img src="docs/screenshots/1-libreria.webp" width="24%" alt="La libreria con i quaderni e le cartelle">
  <img src="docs/screenshots/2-scrittura.webp" width="24%" alt="Una pagina di appunti scritti a mano">
  <img src="docs/screenshots/3-incolla.webp" width="24%" alt="Un testo incollato e riscritto con la propria scrittura">
  <img src="docs/screenshots/4-pdf.webp" width="24%" alt="Un PDF evidenziato e annotato">
</p>
<p align="center">
  <img src="docs/screenshots/5-lente.webp" width="24%" alt="La lente per scrivere in grande">
  <img src="docs/screenshots/6-quaderno.webp" width="24%" alt="La scelta di copertina e carta per un nuovo quaderno">
  <img src="docs/screenshots/7-tema.webp" width="24%" alt="La libreria con il tema chiaro e scuro">
  <img src="docs/screenshots/8-gratis.webp" width="24%" alt="Stilo è gratis e open source">
</p>

## Cosa sa fare

### Scrittura
- Cinque strumenti: stilografica, penna a sfera, pennello, matita ed evidenziatore, con colori e spessori propri e sensibilità alla pressione regolabile.
- **L'evidenziatore si aggancia alle righe di testo dei PDF**, per sottolineare in modo pulito.
- Riconoscimento delle forme: fermati a fine tratto e linee, triangoli, quadrilateri ed ellissi diventano perfetti. Le figure possono essere tratteggiate, punteggiate e colorate all'interno.
- **Righello con goniometro**: disegni lungo il bordo e leggi la lunghezza in centimetri; ruotandolo con due dita misuri gli angoli.
- Gomma a tratto intero o precisa. **Premi forte per cancellare**: mentre scrivi, schiaccia la punta e la penna diventa gomma finché non la alzi (la forza necessaria si regola). **Scarabocchia sopra una parola per cancellarla**. Lazo per selezionare, spostare, copiare e duplicare, annulla e ripeti.
- **Nastro**: copre le risposte per ripassare; un tocco le scopre, un altro le ricopre.
- Caselle di testo, immagini e puntatore laser.
- **La tua scrittura**: se vuoi, Stilo impara come scrivi leggendo le note che hai già, senza fogli da compilare. Quando incolli un testo copiato altrove lo può riscrivere con la tua calligrafia, sulle righe del foglio. Più scrivi, più ti somiglia. Si accende nelle impostazioni.
- **Da scrittura a testo**: selezioni con il lazo ciò che hai scritto e diventa una casella di testo, che puoi correggere prima di confermare.
- **Lente**: una finestra ingrandita in basso per scrivere in piccolo con calligrafia grande.
- Pulsanti della penna configurabili (gomma o lazo finché premuto, alterna penna e gomma, annulla), blocco del palmo e scrittura anche con il dito.

### Quaderni e PDF
- Carta bianca, a righe, a quadretti da 5 o 4 mm, puntinata, Cornell, pentagramma e settimanale, in bianco, avorio o notte.
- Formato A4 verticale, A4 orizzontale, 16:10 o **foglio infinito**, che si allarga da ogni lato mentre scrivi.
- Importazione di PDF da annotare, anche tanti insieme, con **i link del PDF funzionanti** e **ricerca nel testo** del PDF, delle caselle di testo e, se vuoi, **della scrittura a mano**.
- **Scansione con la fotocamera**: fotografi un foglio, Stilo ne trova i bordi, lo raddrizza e ne sbianca la carta. Diventa una pagina su cui scrivere o un'immagine.
- **Sommario** del quaderno, con voci su tre livelli.
- Pannello delle pagine con miniature, segnalibri, riordino, duplicazione e cambio della carta.
- Più quaderni aperti insieme, in schede.
- Doppio tocco per adattare la pagina allo schermo.
- **Schermo intero**: spariscono le barre e accanto al foglio restano penna, evidenziatore, gomma, lazo e colori.
- Esportazione e condivisione come PDF o della singola pagina.

### Libreria
- Cartelle e sottocartelle colorate, preferiti, recenti e cestino (30 giorni).
- **Ricerca in tutte le note**: titoli, testo digitato, PDF e, se vuoi, scrittura a mano. Un tocco apre la pagina con la parola evidenziata.
- Copertine con anteprima della prima pagina, ordinamento per data di creazione, ultima modifica o titolo.
- Selezione di più quaderni, per spostarli o buttarli insieme.
- **Nota rapida** anche dalla schermata Home, tenendo premuta l'icona di Stilo.
- Interfaccia Material 3 con i colori presi dallo sfondo del dispositivo (Material You, da Android 12), in chiaro o in scuro.
- Lingua: italiano, English, русский.

### Backup
- Backup completo in un file `.zip`, da salvare dove vuoi (Drive, chiavetta, computer) e da ripristinare in qualsiasi momento.
- **Backup automatico sul tuo server Nextcloud**: ti colleghi dal browser con il login di Nextcloud (oppure con una password per app), e Stilo salva un backup al giorno, solo in Wi-Fi, tenendo gli ultimi 10. Ognuno usa il proprio server: nell'app non c'è nessun server preimpostato.

### Importazione da Notein
Stilo legge i backup di Notein e li trasforma in quaderni **con la scrittura ancora modificabile**:
- tratti con la pressione della penna, evidenziatore, forme, caselle di testo e immagini;
- PDF con le annotazioni;
- carta, colori, preferiti e cestino;
- l'albero delle cartelle, riusando le cartelle con lo stesso nome già presenti in Stilo.

Tabelle, audio e citazioni non vengono importati: alla fine Stilo dice in quali note c'erano. Reimportare lo stesso backup non crea doppioni.

**Come si fa:** in Notein fai un backup su Google Drive. Poi in Stilo tocca **Nuovo → Importa da Notein** e scegli tutti i file della cartella `Notein/backup_id_…` su Drive, compreso `folder.tree`. In alternativa scarica la cartella come zip e scegli quello.

## Installazione

1. Scarica l'APK dall'ultima [release](https://github.com/mattcoc/Stilo/releases/latest).
2. Aprilo sul tablet e consenti l'installazione da questa fonte quando Android lo chiede.

Serve Android 10 o successivo.

**Aggiornamenti:** dalla versione 1.1 Stilo controlla da sola, una volta al giorno, se qui c'è una release nuova. Quando la trova compare un avviso in libreria: tocchi **Aggiorna** e Stilo scarica l'APK, verifica che sia firmato come quello installato e lo installa, senza toccare le note. Puoi anche cercare a mano, o spegnere il controllo, in **Impostazioni → Aggiornamenti**.

## Compilare dal codice

Servono il JDK 21 e l'Android SDK con la piattaforma 37 (il modo più semplice è Android Studio).

```bash
git clone https://github.com/mattcoc/Stilo.git
cd Stilo
./gradlew :app:assembleDebug          # APK in app/build/outputs/apk/debug/
./gradlew :app:testDebugUnitTest      # test
```

Se pubblichi un fork, fai puntare gli aggiornamenti alle tue release con `-Pstilo.updateRepo=utente/repo` (oppure `-Pstilo.updateRepo=` per spegnerli).

Ogni push su `main` viene compilato e testato da GitHub Actions; l'APK di debug si scarica dalla pagina della build.

## Com'è fatto

Kotlin e Jetpack Compose con Material 3 per l'interfaccia, [AndroidX Ink](https://developer.android.com/jetpack/androidx/releases/ink) per il disegno dei tratti a bassa latenza, `PdfRenderer` per i PDF, [ML Kit](https://developers.google.com/ml-kit/vision/digital-ink-recognition) per leggere la scrittura, OkHttp e WorkManager per Nextcloud.

```
app/src/main/java/com/matteo/stilo/
├── data/     modello dei quaderni, salvataggio, backup, Nextcloud, importazione da Notein
├── ink/      motore dell'inchiostro, disegno delle pagine, riconoscimento delle forme, scrittura imparata e letta
├── editor/   superficie di scrittura, documento, lente, righello, ricerca, testo dei PDF
├── scan/     dalla foto di un foglio a una pagina dritta
└── ui/       schermate in Compose: libreria, editor, strumenti, finestre
```

I quaderni stanno nella memoria privata dell'app, uno per cartella, con un file per pagina; i PDF e le immagini sono salvati accanto, come allegati.

I testi dell'interfaccia sono in `app/src/main/res/values/strings.xml` (inglese, la lingua di base), `values-it` e `values-ru`. Per aggiungere una lingua basta una nuova cartella `values-xx` con la traduzione: Android la mostra da solo tra le lingue dell'app.

## Privacy

Stilo usa internet solo per il backup su Nextcloud, verso il server che inserisci tu, per il controllo degli aggiornamenti, che legge le release di questo repository su GitHub e si può spegnere, e per il riconoscimento della scrittura, se lo accendi. Stilo non raccoglie statistiche e non ha pubblicità o tracciamenti. La password di Nextcloud è cifrata con una chiave del sistema Android e non finisce nei backup di Google.

La scrittura si impara sul dispositivo: le note e la calligrafia non vengono inviate a nessuno e finiscono solo nei tuoi backup. Anche la ricerca nella scrittura e la conversione in testo lavorano sul dispositivo; il testo letto resta lì e non entra nei backup. Per leggere le parole Stilo usa ML Kit di Google, un componente non libero, che si avvia solo se accendi una di queste funzioni: la prima volta scarica il modello della lingua (circa 20 MB) e può inviare a Google dati tecnici sul suo funzionamento. "Dimentica la mia scrittura" cancella tutto ciò che è stato imparato.

Per la scansione Stilo apre l'app fotocamera del tablet e non chiede il permesso di usare la fotocamera; la foto si elabora sul dispositivo.

## Contribuire

Segnalazioni, proposte e nuove traduzioni sono benvenute nelle [issue](https://github.com/mattcoc/Stilo/issues). Per una modifica al codice apri una pull request: la build automatica controlla che compili e che i test passino.

## Licenza

Stilo è software libero, distribuito con licenza [GNU GPL v3](LICENSE): puoi usarlo, studiarlo, modificarlo e ridistribuirlo, a patto che anche le versioni modificate restino libere con la stessa licenza.

Notein è un marchio dei rispettivi proprietari. Stilo non è affiliato a Notein: l'importazione legge il formato dei backup senza usare codice o servizi di Notein.

---

### In English

Stilo is a free, open-source handwriting and PDF annotation app for Android tablets (Android 10+), built around the stylus: pressure-sensitive pens, a highlighter that snaps to PDF text, shape recognition, a ruler with a protractor, study tape, scribble to erase, handwriting search and conversion to text, sheet scanning, endless sheets, a magnifier writing window, nested folders, tabs, zip backups, automatic backups to your own Nextcloud server, in-app updates from GitHub releases, and an importer that turns Notein backups into editable notebooks. The interface is available in English, Italian and Russian, and new translations are welcome (`app/src/main/res/values-xx/strings.xml`). Licensed under GPL-3.0.
