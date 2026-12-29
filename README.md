# DocLingo — Offline PDF & CBZ Translator for Android

**DocLingo** is a native Kotlin + Jetpack Compose Android application that translates **PDF** and **CBZ** (comic/manga archive) files **100% offline** strictly between **five languages**:

- **Arabic** (`ar` — العربية, full RTL support)
- **English** (`en`)
- **Spanish** (`es` — Español)
- **Korean** (`ko` — 한국어)
- **Japanese** (`ja` — 日本語)

## Key Features

- **100% Offline Translation**: Powered by Google ML Kit On-Device Translation (`com.google.mlkit:translate`). Includes an in-app **Offline Packs** manager to download or delete the 5 language packs (~30 MB each) once, then translate completely without internet.
- **Built-in Multi-Script Offline OCR**:
  - **English & Spanish**: Bundled ML Kit Latin OCR
  - **Japanese**: Bundled ML Kit Japanese OCR (handles horizontal and vertical manga text)
  - **Korean**: Bundled ML Kit Korean OCR
  - **Arabic**: Bundled Tesseract4Android (`ara.traineddata` pre-packaged in `assets/tessdata/`)
- **Hybrid PDF + CBZ Support**:
  - **PDF**: Extracts selectable text with coordinates via PDFBox-Android, renders crisp pages via `PdfRenderer`, and automatically falls back to offline OCR for scanned/image-only pages (with a manual *Use OCR on PDF* toggle).
  - **CBZ**: Random-access ZIP reading with natural page ordering (`page2.jpg` before `page10.jpg`) and memory-safe bitmap decoding.
- **Interactive Reader (3 Modes)**:
  - **Overlay Mode**: Pinch-to-zoom page viewer with translated text rendered directly over original speech bubbles/blocks, adjustable opacity, show/hide toggle, and tap-to-inspect original vs. translated text.
  - **Text Mode**: Clean bilingual reading view with proper RTL Arabic alignment and copy controls.
  - **Split Mode**: Synchronized page preview + translated text list.
- **Export Translated Files**:
  - **Visual Overlay PDF** (keeps original images/layout with translated overlays)
  - **Clean Text PDF** (Unicode/Arabic/CJK-safe paginated PDF)
  - **Translated CBZ Archive** (comic pages with translated overlays zipped into a standard `.cbz`)
- **Bilingual English & Arabic UI**: Supports automatic device locale or manual switching (`System / English / العربية`) with full RTL layout mirroring.

## Building & Testing

```bash
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is generated at:
`app/build/outputs/apk/debug/app-debug.apk`
