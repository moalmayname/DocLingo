# DocLingo — Offline PDF & CBZ Translator for Android

**DocLingo** is an open-source (MIT) native Kotlin + Jetpack Compose Android application that translates **PDF** and **CBZ** (comic/manga archive) files **100% offline** strictly between **five languages**:

- **Arabic** (`ar` — العربية, full RTL support)
- **English** (`en`)
- **Spanish** (`es` — Español)
- **Korean** (`ko` — 한국어)
- **Japanese** (`ja` — 日本語)

## Two Offline Translation & OCR Engines

1. **Fast Lite Mode (Default — Instant on any phone)**:
   - **Translation**: Google ML Kit On-Device Translation (~30 MB one-time download per language).
   - **OCR**: Bundled ML Kit Latin / Japanese / Korean OCR + bundled Tesseract4Android (`ara.traineddata`) for Arabic.
2. **AI Pro Mode — On-Device Gemma 4 E2B (Apache 2.0 via Google LiteRT-LM)**:
   - Optional one-time resumable download (~2.31 GB from Hugging Face `litert-community/gemma-4-E2B-it-litert-lm`, no account required) or offline `.litertlm` file import from device storage.
   - GPU-accelerated (with automatic CPU fallback) multimodal **Vision OCR + Translation** in one pass for comics/manga and scanned PDFs, plus **full-page context-aware LLM translation** for digital PDFs.

## Key Features

- **Hybrid PDF & CBZ Support**: PDFBox embedded text + `PdfRenderer` + automatic OCR fallback; random-access natural-sorted CBZ reader (`page2.jpg` before `page10.jpg`).
- **Interactive Reader (3 Modes)**: Pinch-to-zoom **Overlay Mode** with tap-to-inspect blocks and opacity control, **Text Mode** with RTL Arabic formatting & copy controls, and **Split Mode**.
- **Export Translated Files**: **Visual Overlay PDF**, **Clean Text PDF** (Unicode/Arabic/CJK-safe via native Android `PdfDocument`), and **Translated CBZ Archive**.
- **Bilingual English & Arabic (RTL) UI**: Auto-follows device locale or toggles seamlessly in Settings.

## Building & Testing

```bash
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
