<h1 align="center">NPC Scanner</h1>
<p align="center"><b>Point. Scan. Done.</b></p>
<p align="center">An offline, on-device document scanner for Android, built on classical computer vision.</p>

---

For my **Computer Vision semester project** I wanted to solve a problem I actually have. I scan notes and papers all the time, and CamScanner kept getting in my way: cluttered menus, paid features, watermarks, and slow sharing. So I built my own. **I use it every day now.**

**What it does:** segments the page in real time, rectifies it with a homography, corrects uneven illumination, removes salt-and-pepper noise, and exports a clean PDF. Optional on-device OCR makes the PDF searchable. **Free. No watermark. No cloud.**

<br>

<table align="center">
  <tr>
    <td align="center"><img src="docs/screenshots/camera.jpeg" width="190"><br><sub><b>Live detection</b></sub></td>
    <td align="center"><img src="docs/screenshots/review.jpeg" width="190"><br><sub><b>Review and looks</b></sub></td>
    <td align="center"><img src="docs/screenshots/crop.jpeg" width="190"><br><sub><b>Manual crop</b></sub></td>
    <td align="center"><img src="docs/screenshots/saved.jpeg" width="190"><br><sub><b>Saved</b></sub></td>
  </tr>
</table>

## Before and after

<table align="center">
  <tr>
    <td align="center"><img src="docs/screenshots/before.png" width="300"><br><sub><b>Photo: tilted, shadowed, cluttered desk</b></sub></td>
    <td align="center"><img src="docs/screenshots/after.png" width="300"><br><sub><b>NPC Scanner output</b></sub></td>
  </tr>
</table>

## NPC Scanner vs CamScanner

NPC Scanner does **one job**. That focus is the whole point.

| | **NPC Scanner** | CamScanner (free version, in my experience) |
|---|---|---|
| Price | Free, no tiers | Key features behind a paid plan |
| Watermark | Never | Added to free exports |
| Ads and upgrade prompts | None | Present |
| Steps to a PDF | Scan, Save. The share sheet opens by itself | More taps and menus |
| Focus | One job, done well | All-in-one suite with many tools |
| Page detection | Live outline, steady across frames, snapped to the real paper edge, book-fold mode | Auto crop |
| Shadows and noise | Illumination normalisation and median denoise tuned for text pages | Often dim or grey in my use |
| Output looks | Magic (colour), Gray, B&W | Several filters |
| OCR | Optional, **on-device**, English + Urdu | Many languages |
| Privacy | Nothing leaves the phone, no network permission requested | Cloud-based features |
| Source code | Open | Closed |
| Editing, e-signature, cloud sync | No | Yes |
| Platforms | Android | Android, iOS, web |

*Based on my own use of the free version. CamScanner's plans change, so check them yourself.*

**Where CamScanner is better:** a bigger toolbox (editing, signing, sync), more OCR languages, and iOS. NPC Scanner gives those up for speed, simplicity, and clean results.

## Features

- **Live page detection** with a steady outline (temporal smoothing across frames)
- **Book mode:** finds the fold of an open book, scans one page or both
- **Auto crop and perspective correction**, edges snapped to the paper edge
- **Auto deskew** of tilted text
- **Clean-up:** shadow removal, salt-and-pepper denoising, brightening, light sharpening
- **Three looks:** Magic (white paper, real ink colours), Gray, B&W
- **Multi-page scans:** swipe review, add, delete, rotate
- **Manual crop** with 4 draggable corners
- **Flash** toggle
- **Optional OCR** (English, Urdu, or both) for searchable PDFs, or **Extract text** after saving
- **Small PDFs:** pages capped and sized to A4, saved to `Downloads/NPC Scanner`, one-tap share

## How it works

```
camera frame
   |
   v
page segmentation: HSV + Otsu masks -> candidate quadrilaterals
                   -> score (area, angles, edge support, position)
                   -> snap each side to the paper edge (robust Huber line fit)
                   -> temporal smoothing across frames
   |
   v
homography rectification -> projection-profile deskew -> border trim
   |
   v
illumination normalisation (divide by estimated paper colour)
   -> median denoise -> levels / gamma -> unsharp mask
   |
   v
OCR copy (gray, glyph height scaled to ~24 px) -> Tesseract LSTM -> words + boxes
   |
   v
PDF: page image + invisible text layer -> Downloads/NPC Scanner -> share sheet
```

## Known limits

- **Urdu OCR is best on printed Naskh.** Nastaliq and handwriting are weak, which is a known limit of free offline OCR.
- PDF export needs **Android 10+**.
- Tested on a Pixel 7 so far.
- A desktop prototype of the pipeline, tested on 24 synthetic Urdu photos, gave **1% character error on hard Naskh pages, against 81% for raw OCR** (synthetic pages are cleaner than real paper).

## Tech stack

| Part | Tool |
|---|---|
| App | Kotlin, Jetpack Compose (Material 3), minSdk 24 |
| Camera | CameraX 1.4.1 |
| Vision | OpenCV for Android 4.9.0 |
| OCR | Tesseract via `tesseract4android` 4.9.0 (`eng` + `urd`) |
| PDF | Android `PdfDocument` with an invisible text layer |

## Build

1. Open the project in Android Studio.
2. Put `eng.traineddata` and `urd.traineddata` ([tessdata_fast](https://github.com/tesseract-ocr/tessdata_fast)) in `app/src/main/assets/tessdata/`.
3. Sync Gradle, connect a phone with USB debugging, press **Run**.

## Credits

[OpenCV](https://opencv.org), [Tesseract OCR](https://github.com/tesseract-ocr/tesseract), [tesseract4android](https://github.com/adaptech-cz/Tesseract4Android).

## Author

**Zain ul Abideen**, BS Artificial Intelligence, PAF-IAST

## License

MIT
