# NPC Scanner

**An offline Android document scanner built with classical computer vision.**
Point the camera at a page and get a clean, straight, shadow-free PDF in seconds, with optional English + Urdu OCR. No watermark, no account, no internet.

> Computer Vision semester project, PAF-IAST.

<p align="center">
  <img src="docs/screenshots/camera.jpeg" width="24%" alt="Live page detection"/>
  <img src="docs/screenshots/review.jpeg" width="24%" alt="Review and looks"/>
  <img src="docs/screenshots/crop.jpeg" width="24%" alt="Manual crop"/>
  <img src="docs/screenshots/before_after.jpeg" width="24%" alt="Before and after"/>
</p>

## The problem

Students and office workers constantly need to turn paper into clean PDFs. The most popular tool, CamScanner, did not work well for me: it is cluttered and hard to navigate, its useful features need a paid plan, the free version adds watermarks, sharing a PDF takes too many steps, and the scans often look dim, noisy, or unfocused.

I wanted something simple, free, and private: open the app, point at a page, get a clean PDF.

## Features

- **Live page detection** with a steady on-screen outline (box is smoothed across frames)
- **Book mode:** finds the fold of an open book and scans one page, or both
- **Auto crop + perspective fix**, with the edges snapped to the real paper edge
- **Auto straighten** (deskew) for tilted text
- **Clean-up:** shadow removal, salt-and-pepper noise removal, brightening, light sharpening
- **Three looks:** Magic (white paper, real ink colours), Gray, B&W
- **Multi-page scans**, swipe review, delete, add more pages
- **Manual crop** with 4 draggable corners, and rotate
- **Flash** toggle for dark rooms
- **Optional OCR** (English, Urdu, or both) that makes the PDF text searchable
- **Small PDFs:** every page is capped and sized to A4, saved as `NPC_Scan_<date>.pdf` in `Downloads/NPC Scanner`
- **One-tap share**
- Everything runs **on the phone, offline**

## How it works

```
camera frame
   |
   v
find page ──> several brightness/colour masks -> candidate quadrilaterals
              -> score each (area, angles, edge support, position) -> pick best
              -> snap each side to the real edge (robust line fit)
              -> smooth over frames (BoxTracker)
   |
   v
perspective warp (homography) ──> deskew ──> trim border
   |
   v
clean-up: divide by estimated paper colour (removes shadows)
          -> median filter (pepper noise) -> levels / gamma -> unsharp mask
   |
   v
OCR copy (hidden, gray, letters scaled to ~24 px) ──> Tesseract ──> words + boxes
   |
   v
PDF: page image + invisible text layer ──> Downloads/NPC Scanner ──> share
```

### Computer Vision concepts used

| Concept | Where |
|---|---|
| Colour spaces (RGB, HSV, gray) | page masks, magic look |
| Thresholding (Otsu, adaptive) | page detection, deskew |
| Edge detection (Canny) | page detection |
| Morphology (open, close, dilate) | clean masks, background estimate |
| Contours, convex hull, polygon approximation | quadrilateral candidates |
| Line fitting (Huber) | snapping box to edges |
| Homography / perspective warp | flatten the page |
| Projection profile | deskew, book-fold finder |
| Point operations: log, gamma (power-law), levels | brighten, contrast |
| Spatial filtering: median, Gaussian, sharpening kernel | noise, blur, unsharp |
| Connected components | letter size estimate for OCR |
| Histogram | contrast stretching |

## Results

A Python prototype of the same pipeline was tested on **24 synthetic phone photos** (fake printed Urdu pages with known text, tilted, shadowed, blurred, on different desks). Score = **character error rate (CER)**, lower is better. Baseline = the raw photo straight into Tesseract.

| Text style | Photos | Baseline | This pipeline |
|---|---|---|---|
| Naskh, easy | 6 | 8% | **0%** |
| Naskh, hard | 6 | 81% | **1%** |
| Nastaliq, easy | 6 | 41% | 52% |
| Nastaliq, hard | 6 | 62% | 61% |

Page detection found the page in 24 / 24 photos.

**Honest notes:**
- These are computer-made pages, cleaner than real paper. Real accuracy is lower.
- The numbers are from the Python prototype (`python-prototype/`). The Android app uses the same ideas, in Kotlin with OpenCV for Android.

## Known limits

- **Urdu OCR works best on printed Naskh text.** Nastaliq (the curvy book style) and handwriting are not supported well by Tesseract. This is a limit of free offline OCR, not of the scanner.
- Real-world Urdu pages are still messy; the small Urdu model is used in the app.
- PDF export needs Android 10 or newer.

## Tech stack

| Part | Tool |
|---|---|
| App | Kotlin, Jetpack Compose (Material 3), minSdk 24 |
| Camera | CameraX 1.4.1 |
| Vision | OpenCV for Android 4.9.0 |
| OCR | Tesseract (`tesseract4android` 4.9.0), `eng` + `urd` |
| PDF | Android `PdfDocument` with a hidden text layer |
| Prototype | Python 3.11, OpenCV, NumPy, pytesseract |

## Project structure

```
npc-scanner/
├─ app/                          Android app
│  └─ src/main/java/com/example/docscanner/
│     ├─ MainActivity.kt         camera, review, crop screens
│     ├─ CvScanner.kt            the whole OpenCV pipeline
│     ├─ Ocr.kt                  Tesseract wrapper
│     ├─ PdfMaker.kt             PDF with hidden text layer
│     └─ Splash.kt, ui/theme/    splash and dark + yellow theme
├─ python-prototype/             desktop version used to tune the pipeline
├─ benchmark/                    fake photos, true text, scorer
├─ docs/screenshots/
└─ README.md
```

## Build and run

**Android app**
1. Install Android Studio and open the project folder.
2. Put `eng.traineddata` and `urd.traineddata` (from [tessdata_fast](https://github.com/tesseract-ocr/tessdata_fast)) in `app/src/main/assets/tessdata/`.
3. Sync Gradle, plug in a phone with USB debugging on, and press **Run**.

**Python prototype**
```bash
cd python-prototype
pip install -r requirements.txt
python scanner.py photos --lang eng+urd --debug
```
You also need Tesseract installed with the language files.

**Benchmark**
```bash
python eval_benchmark.py benchmark
```

## Roadmap

- Better Urdu OCR (bigger model, or a different engine)
- Port the diagnostic view (Harris corners, Laplacian of Gaussian) into the app
- Auto capture when the page is steady

## Author

**Zain ul Abideen**, BS Artificial Intelligence, PAF-IAST.

## License

MIT
