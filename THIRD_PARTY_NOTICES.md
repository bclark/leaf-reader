# Third-Party Notices

Leaf (the application source) is a fork of **Chika** (by Chakra / batunii) and is licensed under the **Mozilla Public License 2.0 (MPL-2.0)** — see [`LICENSE`](LICENSE).

This document details all third-party software libraries, native binaries, fonts, machine learning models, and datasets used by or bundled with Leaf across Android and iOS platforms. Full license texts are provided in [`THIRD_PARTY_LICENSES/`](THIRD_PARTY_LICENSES/).

---

## Summary of Direct Dependencies & Assets

| Component / Dependency | License | Platforms | Bundled? | Key Obligations & Source |
|---|---|---|---|---|
| **AndroidX / Jetpack Compose / Room / Core / Activity / Lifecycle / Navigation / DocumentFile** | Apache-2.0 | Android | Yes (bytecode) | Retain license & NOTICE attribution. © The Android Open Source Project |
| **Kotlin Standard Library & Coroutines** | Apache-2.0 | Android / iOS / Shared | Yes | Retain license notice. © JetBrains / Kotlin Foundation |
| **Apache Commons Compress** (`org.apache.commons:commons-compress:1.27.1`) | Apache-2.0 | Android | Yes (bytecode) | Retain Apache 2.0 license & NOTICE. © The Apache Software Foundation |
| **SMBJ** (`com.hierynomus:smbj:0.13.0`) | Apache-2.0 | Android | Yes (bytecode) | Retain Apache 2.0 license. © Jeroen van Erp (Hierynomus) |
| **OkHttp** (`com.squareup.okhttp3:okhttp:4.12.0`) | Apache-2.0 | Android | Yes (bytecode) | Retain Apache 2.0 license & NOTICE. © Square, Inc. |
| **Pepper&Carrot artwork** (`onboarding_cover_left`, `onboarding_cover_center`, `onboarding_cover_right`) | CC BY 4.0 | Android | Yes (asset) | Credit David Revoy, link the license, note changes. Also credited in the app under About. |
| **LiteRT / TensorFlow Lite** (`litert:1.4.2` / `TensorFlowLiteSwift:2.17.0`) | Apache-2.0 | Android / iOS (optional) | Excluded in whole-page release builds | Retain Apache 2.0 license when bundled. © The TensorFlow / LiteRT Authors |
| **7-Zip-JBinding-4Android** (`Release-16.02-2.03`) | **GNU LGPL-2.1** (+ unRAR restriction, BSD) | Android ONLY | Yes (native `.so`) | Retain LGPL-2.1 notice & unRAR restriction; allow library replacement (§6). See LGPL section below. |
| **ZIPFoundation** (`0.9.19`) | MIT | iOS ONLY | Yes (compiled) | Retain MIT copyright notice. © Thomas Weichselbaumer |
| **libarchive** (`libarchive-for-swift:1.0.0`) | BSD 2-Clause / 3-Clause / Public Domain | iOS ONLY | Yes (compiled) | Retain BSD license notice. © Tim Kientzle et al. |
| **Schibsted Grotesk Font** (`SchibstedGrotesk-Variable.ttf`, `SchibstedGrotesk-ExtraBold.ttf` / `schibsted_grotesk_variable.ttf`) | OFL-1.1 | Android / iOS | Yes (asset) | Retain SIL OFL text; do not sell font standalone. © The Schibsted-Grotesk Project Authors |
| **Pepper&Carrot artwork** (`OnboardingCoverLeft`, `OnboardingCoverCenter`, `OnboardingCoverRight`) | CC BY 4.0 | iOS | Yes (asset) | Credit David Revoy, link the license, note changes. Credited in the app under Settings and more. |
| **Panel Detection Model** (`manga_panel_detector_int8.tflite`) | **AGPL-3.0** (Derived from Ultralytics YOLO) | Repository / training only | No (excluded from Android & iOS release builds) | Trained on Manga109-s + COMICS. Excluded from packaged app binaries. See Model section below. |

MPL-2.0 (Leaf) is compatible with combining larger works governed by the above licenses (MPL-2.0 §3.3).

---

## Detailed License Notices

### Apache License 2.0
Full text: [`THIRD_PARTY_LICENSES/Apache-2.0.txt`](THIRD_PARTY_LICENSES/Apache-2.0.txt)

- **Kotlin Standard Library & KotlinX Coroutines** (`1.9.0` / `2.2.10`) — © JetBrains s.r.o. and Kotlin Foundation contributors.
- **AndroidX & Jetpack Libraries**: `core-ktx:1.15.0`, `lifecycle-*:2.8.7`, `activity-compose:1.9.3`, `compose-bom:2024.12.01`, `navigation-compose:2.8.5`, `documentfile:1.0.1`, `room-*:2.7.0-alpha13` — © The Android Open Source Project.
- **Apache Commons Compress** (`1.27.1`) — © The Apache Software Foundation. Used for CBZ/ZIP archive reading on Android.
- **SMBJ** (`0.13.0`) — © Jeroen van Erp (Hierynomus). Used for SMB network drive connectivity on Android.
- **OkHttp** (`4.12.0`) — © Square, Inc. Used for Jellyfin client network connectivity and authenticated downloads on Android.
- **Google LiteRT / TensorFlow Lite**:
  - Android: `com.google.ai.edge.litert:litert:1.4.2` — © Google LLC / The TensorFlow Authors.
  - iOS: `TensorFlowLiteSwift` / `TensorFlowLiteC` (`2.17.0`) via CocoaPods — © Google LLC / The TensorFlow Authors.

### MIT License
Full text: [`THIRD_PARTY_LICENSES/MIT-ZIPFoundation.txt`](THIRD_PARTY_LICENSES/MIT-ZIPFoundation.txt)

- **ZIPFoundation** (`0.9.19`) — © 2017-2024 Thomas Weichselbaumer. Used for CBZ/ZIP archive handling on iOS.

### BSD Licenses
Full text: [`THIRD_PARTY_LICENSES/BSD-libarchive.txt`](THIRD_PARTY_LICENSES/BSD-libarchive.txt)

- **libarchive** via `libarchive-for-swift` (`1.0.0`) — © 2003-2024 Tim Kientzle et al. Used for CBR/RAR archive decompression on iOS.

### SIL Open Font License 1.1 (OFL-1.1)
Full text: [`THIRD_PARTY_LICENSES/OFL-1.1-SchibstedGrotesk.txt`](THIRD_PARTY_LICENSES/OFL-1.1-SchibstedGrotesk.txt)

- **Schibsted Grotesk** (Display and UI Font) — © 2023 The Schibsted-Grotesk Project Authors (https://github.com/schibsted/schibsted-grotesk). Bundled as instances of the upstream variable font (variable with a SemiBold default, plus a static ExtraBold for iOS display text); no Reserved Font Name is declared.
- *Obligation:* Fonts are bundled as application assets. Copyright and OFL license texts are retained. Fonts are not sold on a standalone basis.

### Creative Commons Attribution 4.0 (CC BY 4.0)
License: https://creativecommons.org/licenses/by/4.0/

- **Pepper&Carrot** — © David Revoy (https://www.peppercarrot.com/). The three covers on the Android and iOS welcome screens are cropped and resized from Pepper&Carrot comic pages.

---

## GNU LGPL 2.1 — 7-Zip-JBinding-4Android (Android Only)

Full text: [`THIRD_PARTY_LICENSES/LGPL-2.1.txt`](THIRD_PARTY_LICENSES/LGPL-2.1.txt)  
Upstream Source: https://github.com/omicronapps/7-Zip-JBinding-4Android (wraps 7-Zip JBinding / 7-Zip, https://7-zip.org)

`com.github.omicronapps:7-Zip-JBinding-4Android:Release-16.02-2.03` is bundled as a dynamically loaded native library (`lib7-Zip-JBinding.so`) on Android to decode **CBR (RAR/RAR5)** archives.

- **unRAR License Restriction:** Portions derived from unRAR carry the restriction that unRAR source code may not be used to re-create the RAR compression algorithm. Leaf uses the library strictly for decompression/reading, which is permitted.
- **LGPL §6 Relinking / Replacement Compliance:**
  1. **Source Code Availability:** Leaf is an open-source project. Complete source code and build scripts are publicly accessible at https://github.com/bclark/leaf-reader. Any user may modify or update the 7-Zip-JBinding dependency or build scripts and recompile the application.
  2. **APK Binary Replacement:** Users receiving prebuilt APK binaries may replace `lib7-Zip-JBinding.so` directly:
     - Unzip the APK archive (`unzip Leaf.apk -d /tmp/apk`).
     - Replace `lib/<abi>/lib7-Zip-JBinding.so` with a custom-compiled version of the library.
     - Re-align and re-sign the APK using `zipalign` and `apksigner`.
- **Platform Scope:** iOS does **not** bundle 7-Zip-JBinding; it uses `libarchive` (BSD-licensed) for RAR decompression. The iOS SMB transport spike separately embeds LGPL-covered AMSMB2/libsmb2 as described below.

---

## Bundled Panel-Detection Model & Training Data

Full text: [`THIRD_PARTY_LICENSES/AGPL-3.0.txt`](THIRD_PARTY_LICENSES/AGPL-3.0.txt)

- **Model Asset:** `manga_panel_detector_int8.tflite` (bundled in `app/src/main/assets/` on Android and `iosApp/Sources/` on iOS).
- **Provenance & Model License (AGPL-3.0):**
  - Originates from [`leoxs22/manga-panel-detector-yolo26n`](https://huggingface.co/leoxs22/manga-panel-detector-yolo26n).
  - The model was trained and exported using **Ultralytics YOLO** (`yolov8n` / `yolo11n`) software and pretrained weights.
  - While originally labelled Apache-2.0 on HuggingFace, the upstream author explicitly corrected the license label to **GNU AGPL-3.0** because it derives from Ultralytics AGPL-3.0 pretrained weights.
  - The Ultralytics-based Python training, dataset conversion, and export scripts for this model (`train.py`, `export_tflite.py`, `manga109_to_yolo.py`, `comics_to_yolo.py`) are preserved in this repository's git history under `training/scripts/` at commit `a7762fe`. They were removed from the working tree when `training/` moved to an Apache-2.0 pipeline (D-FINE) that does not use Ultralytics.
  - *Evaluation Note:* Retaining an AGPL-3.0 model asset in an open-source App Store or Google Play release is under review. An alternative model trained from a permissively licensed base (e.g., RT-DETR or YOLOX) on public domain datasets is recommended for future releases.

- **Training Data Disclosures (Manga109-s & COMICS):**
  - **Manga109-s Dataset:** The model was trained in part on annotations from the **Manga109-s dataset** (developed by the University of Tokyo / Manga109 Consortium).
  - *Clarification on Manga109-s Availability:* Manga109-s is a research dataset available to researchers upon approved application directly from the provider at http://www.manga109.org/en/download_s.html. **Manga109-s is NOT a freely redistributable dataset**; dataset images and annotations are not included in this repository.
  - *Disclosure Requirement:* Per Manga109 terms, use of Manga109-s in model training requires explicit citation/disclosure — **this notice constitutes that disclosure**. Dataset usage permissions do not override underlying model software/weights licenses (such as AGPL-3.0).
  - **COMICS / UMIACS Dataset:** Additional training data includes public domain panel annotations from the COMICS dataset.

---

## Brand Assets & Upstream Attribution

- Leaf is a fork of **Chika** (created by Chakra / Chalchitra Krida). Upstream source is maintained at https://github.com/batunii/chika.
- The **Leaf** name, logo, and wordmarks are brand assets of this project. Trademark and brand rights for Chika / Chitra Katha remain reserved by their respective owners and are not governed by the code license.

## iOS SMB transport spike — AMSMB2 / libsmb2

- **AMSMB2 4.0.3**, revision `1726aaaf7adf63d7d1d2a0c5d1b0e635028215c0`: [source](https://github.com/amosavian/AMSMB2/tree/1726aaaf7adf63d7d1d2a0c5d1b0e635028215c0). Swift source headers identify MIT licensing, but the upstream repository and combined framework are **LGPL-2.1**.
- Bundled **libsmb2**, revision `aff9fa6ba9f41cfd3c15d184554601ec3f6d8d03`: [source](https://github.com/sahlberg/libsmb2/tree/aff9fa6ba9f41cfd3c15d184554601ec3f6d8d03), **LGPL-2.1-or-later** for library/include code. Its examples are not compiled into Leaf.
- `project.yml` pins the exact AMSMB2 release and explicitly embeds/signs its dynamic framework. libsmb2 is compiled into that framework, not directly into the Leaf executable. No upstream sources are modified.
- License, upstream source links, copyrights and rebuild/replacement instructions ship in `iosApp/Sources/ThirdPartyNotices/`. The complete corresponding sources and build instructions must accompany any distribution under the applicable LGPL terms; archive the pinned source and submodule with release materials. App Store distribution review remains a release gate, not an assertion that dynamic linking alone resolves every obligation.
- The selected release declares swift-atomics only for its own test target. It is not linked into the Leaf app.

See [iOS SMB spike evidence](docs/SMB_IOS_SPIKE_RESULTS.md) for verification and pending acceptance checks.

## Jellyfin onboarding artwork

Copyright the Jellyfin contributors. Official icon-transparent.svg, licensed under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/), reused from the verified iOS artwork packet. Android VectorDrawable adaptation retains its paths and gradient; adaptation under the same license. Original SVG, attribution, provenance and full license are bundled in THIRD_PARTY_LICENSES/Jellyfin-Artwork-* and Jellyfin-icon-transparent.svg. No endorsement is implied.
