<p align="center">
  <img src="store/icono-512.png" width="112" alt="Leelo icon">
</p>

<h1 align="center">Leelo</h1>

<p align="center">
  A lightweight, offline document reader for Android.<br>
  PDF, Word, Excel, PowerPoint and plain text in one small app with no ads, no accounts and no tracking.
</p>

<p align="center">
  <a href="../../releases/latest"><b>⬇ Download the APK</b></a> ·
  <a href="#features">Features</a> ·
  <a href="#install">Install</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="#how-it-works">How it works</a>
</p>

<p align="center">
  <img src="docs/screenshots/library.png" width="23%" alt="Document library with type filters">
  <img src="docs/screenshots/reader.png" width="23%" alt="PDF reader">
  <img src="docs/screenshots/reader-options.png" width="23%" alt="Reading options sheet">
  <img src="docs/screenshots/excel.png" width="23%" alt="Excel spreadsheet viewer">
</p>

---

## Features

### Library
- **Finds your documents automatically**: PDF, Word (`.docx`), Excel (`.xlsx`), PowerPoint (`.pptx`) and text (`.txt`, `.md`, `.csv`) from Downloads, Telegram, WhatsApp and the rest of your storage.
- **Type filters**: All · PDF · Word · Excel · PPT · Text.
- **Search** by name, ignoring case and accents (`principe` finds `PRÍNCIPE`).
- **Sort** by date, name or size. Names use natural order, so `Vol 2` comes before `Vol 10`.
- **Recent** and **Favorites** tabs.
- **Thumbnails** of the first page of each PDF, plus colored type badges for other files.
- **File menu**: preview, share, rename, details and delete.
- **Folders only**: if you don't want to grant full storage access, you can pick specific folders instead.

### PDF reader
- **Smooth scrolling**: vertical scrolling or page-by-page swiping, with pinch zoom from 0.5× (several pages at a glance) up to 5×. Double-tap steps through 100% → 200% → 300% → 100%, and the zoom level is shown as a percentage.
- **Picks up where you left off**: the app remembers the last page of every document.
- **Immersive reading**: tap the page to show or hide the toolbars. Landscape mode goes full screen, with compact toolbars when shown.
- **Reading modes**: Normal, Dark (soft inverted) and Sepia.
- **Search inside the document** with exact on-page highlights.
- **Highlight text** by dragging your finger. Highlights are kept in the app and can be saved into the PDF itself.
- **Read aloud** with the system text-to-speech engine. It turns pages automatically.
- **Fast scroll and go to page**: drag the page tab on the right edge to fly through the document, or tap it to type a page number.
- **Lock with a password**: protect a PDF with AES-256 encryption, or remove its password. Leelo also opens password-protected PDFs.
- **Large page buttons** for one-handed reading or accessibility.

### Office and text documents
| Format | What you see |
|---|---|
| Word `.docx` | Paragraphs with headings and bold text |
| Excel `.xlsx` | Spreadsheet grid with column letters, row numbers and one tab per sheet |
| PowerPoint `.pptx` | One card per slide, in presentation order |
| Text `.txt` `.md` `.csv` | Plain text; CSV in a monospaced font |
| Legacy `.doc` `.xls` `.ppt` | Listed, and opened with another app |

Office files are shown as **content, not a pixel-perfect copy**: text, headings and tables are displayed, but images and the original layout are not.

### Everything else
- Light, dark or system theme. English and Spanish.
- TalkBack support: labeled controls, 48 dp touch targets and toolbars that stay visible for screen readers.
- Leelo shows up in Android's **Open with…** menu for PDF, Word, Excel, PowerPoint and text files.

<p align="center">
  <img src="docs/screenshots/reader-dark.png" width="23%" alt="Dark reading mode">
  <img src="docs/screenshots/reader-sepia.png" width="23%" alt="Sepia reading mode">
  <img src="docs/screenshots/word.png" width="23%" alt="Word document viewer">
  <img src="docs/screenshots/slides.png" width="23%" alt="PowerPoint viewer">
</p>
<p align="center">
  <img src="docs/screenshots/reader-landscape.png" width="60%" alt="Full-screen landscape reading">
</p>

---

## Install

1. Download **`Leelo-v1.2.apk`** from the [latest release](../../releases/latest) on your phone.
2. Open the file. If Android asks, allow your browser or file manager to **install unknown apps**.
3. Open Leelo and tap **Allow access** so it can find your documents. You can also choose specific folders in **Settings** instead.

**Requirements:** Android 8.0 (API 26) or newer, and about 20 MB of free space.

> The release APK is signed with a development key. If you build and install your own copy, uninstall the downloaded one first, because Android only updates apps signed with the same key.

---

## Build from source

You need **Android Studio** (Ladybug or newer) or **JDK 17** plus the Android SDK.

```bash
git clone https://github.com/JoseEnriqueMendo/leelo.git
cd leelo

./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug         # install on a connected phone or emulator
./gradlew testDebugUnitTest    # unit tests
```

On Windows use `gradlew.bat`. To open the project in Android Studio, choose **File → Open** and select the project folder.

### Release build

`./gradlew assembleRelease` builds a shrunk APK of about 7 MB, using R8 and resource shrinking. To sign it, create a `keystore.properties` file in the project root. It is ignored by git.

```properties
storeFile=/path/to/your-key.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Without that file the release APK is left unsigned. See [`store/PUBLICAR.md`](store/PUBLICAR.md) (Spanish) for the full Google Play checklist.

---

## How it works

Leelo is a single-module Android app written in **Kotlin** with **Jetpack Compose** and **Material 3**. It deliberately has very few dependencies:

| Need | Solution |
|---|---|
| UI | Jetpack Compose + Material 3 (Compose BOM 2024.12) |
| Rendering PDF pages | Android's built-in [`PdfRenderer`](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer) |
| PDF text (search, highlights, read aloud) | [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) |
| Word, Excel and PowerPoint | Parsed directly: they are ZIP files of XML, read with `java.util.zip` + SAX. No Apache POI |
| Finding documents | `MediaStore` (whole device) and the Storage Access Framework (chosen folders) |
| Settings, recents, favorites and last page | `SharedPreferences` |
| Read aloud | Android `TextToSpeech` |

### Project layout

```
app/src/main/java/com/lectorpdf/app/
├── MainActivity.kt   App theme, navigation between the library and the readers, screen transitions
├── HomeScreen.kt     Library: tabs, type filters, search, sort, file rows, preview sheet
├── Library.kt        Recents, favorites, last page, file menu (share / rename / delete)
├── Pdf.kt            Document scanning (MediaStore + SAF), thumbnails, PdfRenderer wrapper
├── PdfText.kt        PdfBox text extraction, search hits and highlight annotations
├── ViewerScreen.kt   PDF reader: zoom, toolbars, reading modes, search, highlights, read aloud
├── Docs.kt           Document types + DOCX / XLSX / PPTX / text parsers (pure JVM, unit-tested)
├── DocScreen.kt      Viewer for Word, Excel, PowerPoint and text
├── Settings.kt       Settings screen: theme, language, voice, document sources
├── Access.kt         "All files access" permission flow
└── Icons.kt          The few custom vector icons
```

### Design choices
- **Small and fast**: no image-loading library, no database and no navigation library. Two screens fit in an `if`, and thumbnails use an `LruCache` plus a disk cache.
- **Zoom by re-layout**: the reader zooms by re-laying out the pages instead of scaling a bitmap, so scrolling stays 1:1 with your finger, and pages re-render sharply when you lift it.
- **Office parsing on plain JVM**: the parsers in `Docs.kt` use only the Java standard library, so they run in regular unit tests without a device.
- **Privacy**: the app does not request the internet permission at all, so your documents never leave the phone. There are no analytics. See the [privacy policy](store/privacidad.md).

### Tests

```bash
./gradlew testDebugUnitTest
```

The unit tests cover natural sort order, accent-insensitive search, text selection, search ranges, text chunking for read-aloud, and the DOCX / XLSX / PPTX / text parsers.

---

## Roadmap ideas
- Number and date formatting for Excel cells
- Images inside Word and PowerPoint documents
- Reading legacy `.doc` / `.xls` / `.ppt` files in the app
- Google Play release

Issues and pull requests are welcome.

## Contact

Questions, bugs or ideas? [Open an issue](https://github.com/JoseEnriqueMendo/leelo/issues) or reach the author on GitHub: [@JoseEnriqueMendo](https://github.com/JoseEnriqueMendo).

## License

[MIT](LICENSE). Free to use, modify and share.

The sample book shown in the screenshots is *Alice's Adventures in Wonderland* by Lewis Carroll (1865), which is in the public domain.
