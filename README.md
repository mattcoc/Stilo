# Stilo

![Stilo, handwriting app for Android tablets](docs/screenshots/banner.webp)

**Handwriting for Android tablets, designed for the stylus.**

Stilo is an app for writing, drawing, and annotating PDFs with a stylus. It lets you organize notebooks into folders. It was created for studying on a Xiaomi tablet with its stylus, but it works with any Android 10 or newer tablet. It is open source, ad-free, privacy-friendly, and works without an account.

[![Build](https://github.com/mattcoc/Stilo/actions/workflows/build.yml/badge.svg)](https://github.com/mattcoc/Stilo/actions/workflows/build.yml)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-blue.svg)](LICENSE)
![Android 10+](https://img.shields.io/badge/Android-10%2B-3DDC84.svg)

The interface is available in Italian, English, and Russian. It follows the tablet language by default, or you can select it in Settings (Android 13 and later).

<p align="center">
  <img src="docs/screenshots/1-libreria.webp" width="24%" alt="Library with notebooks and folders">
  <img src="docs/screenshots/2-scrittura.webp" width="24%" alt="A page of handwritten notes">
  <img src="docs/screenshots/3-incolla.webp" width="24%" alt="Pasted text rewritten in the user's handwriting">
  <img src="docs/screenshots/4-pdf.webp" width="24%" alt="A PDF highlighted and annotated">
</p>
<p align="center">
  <img src="docs/screenshots/5-lente.webp" width="24%" alt="Magnifier for writing larger text">
  <img src="docs/screenshots/6-quaderno.webp" width="24%" alt="Cover and paper selection for a new notebook">
  <img src="docs/screenshots/7-tema.webp" width="24%" alt="Library in light and dark themes">
  <img src="docs/screenshots/8-gratis.webp" width="24%" alt="Stilo is free and open source">
</p>

## Features

### Writing
- Five tools: fountain pen, ballpoint pen, brush, pencil, and highlighter, each with its own colors and widths and adjustable pressure sensitivity.
- **The highlighter snaps to PDF text lines**, allowing clean underlining.
- Shape recognition: pause at the end of a stroke and lines, triangles, quadrilaterals, and ellipses become perfect shapes. Shapes can use dashed or dotted outlines and have a colored fill.
- **Ruler with a protractor**: draw along the edge and read the length in centimeters; rotate it with two fingers to measure angles.
- Erase entire strokes or precisely remove small areas. **Press firmly to erase**: while writing, press the stylus tip harder and it becomes an eraser until you lift it (the required force is adjustable). **Scribble over a word to erase it**. The lasso selects, moves, copies, and duplicates strokes; undo and redo are available.
- **Cover tape**: conceal answers for review; tap once to reveal them and tap again to cover them.
- Text boxes, images, and a laser pointer.
- **Your handwriting**: optionally, Stilo learns your handwriting by reading existing notes, without requiring any training sheets. When you paste text copied elsewhere, it can rewrite it in your handwriting on the notebook lines. It becomes more similar as you write more. Enable it in Settings.
- **Handwriting to text**: select a handwritten area with the lasso and convert it into an editable text box, which you can correct before confirming.
- **Magnifier**: an enlarged window at the bottom of the screen for writing small text with large handwriting.
- Configurable stylus buttons (hold eraser or lasso, switch pen and eraser, or undo), palm rejection, and finger writing.

### Notebooks and PDFs
- White, lined, 5 mm or 4 mm grid, dotted, Cornell, music, and weekly paper, in white, ivory, or night variants.
- Vertical A4, horizontal A4, 16:10, and **infinite sheets** that expand on every side as you write.
- Import PDFs for annotation, including multiple PDFs at once. **PDF links work**, and **text search** is available in PDFs and text boxes, with optional search in handwriting.
- **Camera scanning**: photograph a sheet, then Stilo finds its borders, straightens it, and removes the paper background. It becomes a writable page or an image.
- Notebook **table of contents** with entries on three levels.
- Page panel with thumbnails, bookmarks, reordering, duplication, and paper changes.
- Multiple notebooks open at once in tabs.
- Double-tap to fit the page to the screen.
- **Full screen**: hides the bars and leaves only the pen, highlighter, eraser, lasso, and colors beside the page.
- Export or share the whole notebook as a PDF or share a single page.

### Library
- Colored folders and subfolders, favorites, recent items, and a trash that retains deleted items for 30 days.
- **Search across all notes**: titles, typed text, PDFs, and optionally handwriting. Tap a result to open the page with the matched word highlighted.
- Cover previews based on the first page, with sorting by creation date, modification date, or title.
- Select multiple notebooks to move or delete them together.
- **Quick note** from the Home screen by long-pressing the Stilo app icon.
- Material 3 interface with colors derived from the device wallpaper (Material You, Android 12+), in light or dark mode.
- Languages: Italian, English, Russian.

### Backup
- Full backups in a `.zip` file, saved wherever you choose (Drive, USB drive, computer) and restored at any time.
- **Automatic backup to your own Nextcloud server**: sign in through the browser using your Nextcloud login or an app password. Stilo creates one backup per day only over Wi-Fi and keeps the latest 10. Each user chooses a server; the app contains no preset server.

### Import from Notein
Stilo reads Notein backups and converts them into notebooks **with editable handwriting**:
- Stylus-pressure strokes, highlighter strokes, shapes, text boxes, and images;
- PDFs with annotations;
- Paper styles, colors, favorites, and trash items;
- Folder hierarchy, reusing folders with names that already exist in Stilo.

Tables, audio, and citations are not imported; at the end, Stilo reports which notes contained unsupported content. Reimporting the same backup does not create duplicates.

**How to import:** In Notein, create a backup on Google Drive. Then, in Stilo, tap **New → Import from Notein** and select every file in the `Notein/backup_id_…` folder on Drive, including `folder.tree`. Alternatively, download the folder as a ZIP file and select it.

## Installation

1. Download the APK from the latest [release](https://github.com/mattcoc/Stilo/releases/latest).
2. Open it on the tablet and allow installation from this source when Android asks.

Android 10 or later is required.

**Updates:** Starting with version 1.1, Stilo checks once per day for a newer release in this repository. When it finds one, a notice appears in the library. Tap **Update** and Stilo downloads the APK, verifies that it is signed with the same key as the installed app, and installs it without affecting your notes. You can also check manually or disable update checks in **Settings → Updates**.

## Building from Source

JDK 21 and the Android SDK with platform 37 are required. Android Studio is the easiest way to install and configure them.

```bash
git clone https://github.com/mattcoc/Stilo.git
cd Stilo
./gradlew :app:assembleDebug          # APK: app/build/outputs/apk/debug/
./gradlew :app:testDebugUnitTest      # tests
```

If you publish a fork, point updates to your releases with `-Pstilo.updateRepo=user/repo`, or disable updates with `-Pstilo.updateRepo=`.

Every push to `main` is built and tested by GitHub Actions. Debug APKs are available on the build page.

## Architecture

Stilo uses Kotlin and Jetpack Compose with Material 3 for the interface, [AndroidX Ink](https://developer.android.com/jetpack/androidx/releases/ink) for low-latency stroke rendering, `PdfRenderer` for PDFs, [ML Kit](https://developers.google.com/ml-kit/vision/digital-ink-recognition) for handwriting recognition, and OkHttp and WorkManager for Nextcloud.

```
app/src/main/java/com/matteo/stilo/
├── data/     Notebook models, storage, backup, Nextcloud, and Notein import
├── ink/      Ink engine, page rendering, shape recognition, and learned handwriting
├── editor/   Writing surface, document, magnifier, ruler, search, and PDF text
├── scan/     Conversion from photographed paper to aligned pages
└── ui/       Compose screens: library, editor, tools, and dialogs
```

Notebooks are stored in the app's private storage, with one folder per notebook and one file per page. PDFs and images are stored alongside them as attachments.

Interface text is stored in `app/src/main/res/values/strings.xml` (English, the base language), `values-it`, and `values-ru`. To add a language, create a `values-xx` folder and provide the translations; Android handles the app-language selection automatically.

## Privacy

Stilo uses internet access only for backups to the Nextcloud server you configure, update checks against the GitHub releases in this repository (which can be disabled), and handwriting recognition (if enabled). Stilo collects no analytics and contains no advertising or tracking. The Nextcloud password is encrypted with an Android system key and is not included in Google backups.

Handwriting learning happens on the device: notes and handwriting data are never sent elsewhere and appear only in your backups. Handwriting search and conversion to text also run locally; extracted text stays on the device and is not included in backups. To recognize words, Stilo uses Google's proprietary ML Kit component, which starts only when you enable one of these features. The first time, it downloads the language model (about 20 MB) and may send Google technical usage data. **Forget my handwriting** deletes everything that has been learned.

For scanning, Stilo opens the tablet camera app and does not request camera permission. Photos are processed locally on the device.

## Contributing

Bug reports, feature proposals, and translations are welcome in [issues](https://github.com/mattcoc/Stilo/issues). To contribute code, open a pull request. The automated build checks compilation and test success.

## License

Stilo is free software distributed under the [GNU GPL v3](LICENSE). You may use, study, modify, and redistribute it, provided that modified versions remain free under the same license.

Notein is a trademark of its respective owners. Stilo is not affiliated with Notein; importing reads the format of Notein backups without using any of its code or services.
