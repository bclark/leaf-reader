# Distributing Leaf (free / FOSS channels)

Leaf is built to be distributable through FOSS app repositories without a paid developer account.
It already meets the core requirements:

- **License:** Mozilla Public License 2.0 (FOSS) — see [`LICENSE`](LICENSE).
- **All dependencies are free-licensed and from trusted Maven repos** (Maven Central, Google Maven,
  JitPack) — OpenCV, TensorFlow Lite, 7-Zip-JBinding, Commons Compress, AndroidX. F-Droid permits
  free binaries from these repos.
- **No trackers, no ads, no Google Play Services, no network access** — no anti-features.
- Store listing metadata lives in `fastlane/metadata/android/en-US/` (title, descriptions,
  changelog, icon, screenshots) and is read by both F-Droid and IzzyOnDroid.

The 16 KB-page-size requirement is a **Google Play** rule and does **not** apply to these channels.

## Route A — IzzyOnDroid (recommended first; easiest)

IzzyOnDroid is the largest third-party F-Droid repo. It does **not** build from source — it ingests
the **APK from your GitHub Releases** — so it's the fastest path and accepts apps that are FOSS with
at most minor non-free components (flagged). Steps:

1. Cut a release so an APK is attached to a GitHub Release (the `release` workflow does this on a
   `v*` tag — see [`RELEASING.md`](RELEASING.md)).
2. Open an inclusion request issue at **https://codeberg.org/IzzyOnDroid/repodata/issues** (use the
   inclusion template). They check the license, scan for anti-features, and pull the APK + the
   fastlane metadata.
3. Users add the IzzyOnDroid repo to the F-Droid client and install Leaf.

## Route B — F-Droid main repo (more rigorous)

F-Droid builds the app **from source** on their servers and publishes the result. Everything lives
on **GitLab** (the `github.com/f-droid/fdroiddata` repo is an **archived read-only mirror — don't
use it**). Two ways in:

- **Merge request (preferred):** fork **https://gitlab.com/fdroid/fdroiddata/-/merge_requests** and
  add the metadata recipe.
- **Request for Packaging (RFP):** if you'd rather the F-Droid team package it, open an issue at
  **https://gitlab.com/fdroid/rfp/issues**.

Things to handle for the main repo:

- **Versioning:** ✅ handled — `versionCode` is now derived deterministically from `versionName`
  (`MAJOR*10000 + MINOR*100 + PATCH`, e.g. `0.1.1` → `101`) in `app/build.gradle.kts`, so it's stable
  and increasing whether built by CI or by F-Droid from source. Just bump `versionName` per release.
- **Unsigned release build:** ✅ handled — release signing only activates when keystore env vars
  are present (CI), so F-Droid's build (`assembleFdroidRelease`) produces an unsigned APK that F-Droid then signs
  with its own key.
- **Bundled model blob:** `app/src/main/assets/manga_panel_detector_int8.tflite` is a prebuilt
  neural model (~2.8 MB) licensed under GNU AGPL-3.0 (derived from Ultralytics YOLO; trained on Manga109-s + COMICS).
  Its Ultralytics-based export and training scripts are preserved in git history under `training/scripts/` at commit
  `a7762fe`; the current `training/` folder is the Apache-2.0 replacement pipeline. Complete AGPL-3.0 and Manga109-s
  attribution notices are provided in `THIRD_PARTY_NOTICES.md`.
- **Flavor Scope:** The F-Droid build targets the `fdroid` product flavor which completely excludes 7-Zip-JBinding
  and non-free unRAR code from dependencies and native binaries. In the `fdroid` build, CBR archives are rejected
  with a clear message directing users to CBZ or full releases.

A ready-to-submit recipe is in [`fdroid/net.digitalbc.leafreader.yml`](fdroid/net.digitalbc.leafreader.yml)
— copy it to `metadata/net.digitalbc.leafreader.yml` in your `fdroiddata` fork and open the MR.

## Submission materials

**IzzyOnDroid request** — open an issue at https://codeberg.org/IzzyOnDroid/repodata/issues with:

> **App:** Leaf (forked from Chika)
> **Package:** `net.digitalbc.leafreader`
> **Source:** https://github.com/bclark/leaf-reader
> **Upstream:** https://github.com/batunii/chika
> **License:** MPL-2.0 (FOSS)
> **Releases:** signed APKs attached to GitHub Releases (`v*` tags); fastlane metadata in
> `fastlane/metadata/android/en-US`.
> **Anti-features:** none — no trackers, no ads, no Google Play Services, no network access.
> All dependencies are free-licensed (Apache-2.0 / LGPL-2.1 / OFL-1.1) from Maven Central, Google
> Maven, and JitPack. Please track GitHub releases for updates.

## Also free: direct distribution

The `release` workflow already publishes a signed APK on every `v*` tag's GitHub Release, so users
can sideload directly, and tools like **Obtainium** can auto-update from the GitHub Releases page —
no repo submission needed.

## Donations

All of the above are compatible with seeking donations via an **external link** (e.g. Ko-fi, GitHub
Sponsors, Liberapay) from the listing/README. (In-app donations on Google Play are restricted to
registered nonprofits; external links avoid that entirely.)
