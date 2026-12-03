<p align="center">
  <img src="docs/leaf-icon.png" width="140" alt="Leaf logo">
</p>

# Leaf Comic Reader

Leaf is a free, open-source comic and manga reader for Android, iPhone, and iPad. Read your own files, pull comics from a network share, or browse your Jellyfin library. Once a comic is on your device, you can read it offline. Leaf doesn't require a Leaf account and has no ads or analytics.

## Get Leaf

- **iPhone and iPad (iOS/iPadOS 26 or later):** [Download on the App Store](https://apps.apple.com/app/leaf-comic-reader/id6830333334).
- **Android (Android 8 or later):** [Download an APK from GitHub Releases](https://github.com/bclark/leaf-reader/releases) or [request access to the closed Google Play test](https://digitalbc.net/leaf/signup/). GitHub labels test builds as pre-releases.

## What you can do

- **Bring your own comics.** Import CBZ and PDF from your device, or browse and download from an SMB share. The full Android build reads CBR directly; iPhone and iPad convert CBR to CBZ when you copy it into Leaf. The F-Droid build flavor does not support CBR. If you prefer linking a file in place on iOS, use CBZ or PDF.
- **Read from Jellyfin.** Browse your server's comic library, download issues for offline reading, and sync reading progress back to Jellyfin. Android reports progress for Jellyfin-linked comics; on iPhone and iPad, use **Sync reading position** on a downloaded comic.
- **Organize your library.** Search by title, group issues into series, and build reading lists. Export and restore library data such as progress, lists, and preferences. These exports aren't backups of your comic files or server credentials.
- **Read one page or a spread.** Zoom in on the art and switch between left-to-right and right-to-left reading for comics and manga.

Newer builds are testing a **curated Jellyfin shelf**: browse the server separately and save only the comics or series you want to see in Leaf. Check the release notes for availability in your build.

**Guided View (experimental):** Panel-by-panel reading is being developed and tested separately. The regular releases are whole-page readers and do not ship the legacy YOLO model.

## A look inside Leaf

<p align="center">
  <a href="docs/screens/readme/reader-spread.png"><img src="docs/screens/readme/reader-spread.png" width="850" alt="Leaf displaying two pages of Pepper&amp;Carrot side by side, with page navigation controls"></a>
</p>

<p align="center">
  <a href="docs/screens/readme/library.png"><img src="docs/screens/readme/library.png" width="30%" alt="Leaf library with a comic series, a reading list, and import controls"></a>
  &nbsp;
  <a href="docs/screens/readme/series.png"><img src="docs/screens/readme/series.png" width="30%" alt="Pepper&amp;Carrot series with three issues and reading progress"></a>
  &nbsp;
  <a href="docs/screens/readme/sources.png"><img src="docs/screens/readme/sources.png" width="30%" alt="Leaf's Add Comics menu offering Files, SMB Drive, and Jellyfin"></a>
</p>

App screenshots from November 2026; the interface varies by platform and version. Artwork: [Pepper&Carrot](https://www.peppercarrot.com) by David Revoy, [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Comics are not bundled with Leaf. [Screenshot credits](docs/screens/readme/README.md).

## Build from source

The Android app uses Jetpack Compose and Room (`app/`). The iPhone and iPad app uses SwiftUI (`iosApp/`). Both use the Kotlin Multiplatform core (`shared/`) for logic such as file-format detection, natural page ordering, and Jellyfin policies.

**Android:** Use a JDK 17 or newer with Android SDK 36 and Build Tools 36.1.0.

```sh
./gradlew :app:assembleFullDebug
./gradlew :shared:jvmTest
```

To install the debug build on an emulator, run `./gradlew :app:installFullDebug`. On Windows, use `gradlew.bat`.

**iPhone and iPad:** On an Apple Silicon Mac with Xcode (iOS 26 SDK), JDK 17, XcodeGen, and CocoaPods:

```sh
./gradlew :shared:linkReleaseFrameworkIosSimulatorArm64
xcodegen generate --spec iosApp/project.yml --project iosApp
(cd iosApp && pod install)
open iosApp/Leaf.xcworkspace
```

Select the **Leaf** scheme and an iOS simulator. For more details, see the [iOS simulator build workflow](.github/workflows/sim-check.yml) or the [Android release guide](docs/ANDROID_RELEASE.md).

## Help, credits, and license

- [Report a bug or suggest a feature](https://github.com/bclark/leaf-reader/issues). Include your version, device, and whether the comic is local, from SMB, or from Jellyfin. Don't include passwords or server tokens.
- [Privacy policies](PRIVACY.md)

<a href="https://ko-fi.com/R6R5DAM8Z"><img src="docs/badges/support-me-on-kofi.png" height="72" alt="Support Bryan Clark on Ko-fi (optional tip)"></a>

Leaf is maintained by [Bryan Clark](https://github.com/bclark) and is a fork of [Chika](https://github.com/batunii/chika) by Chakra, who created the original reader, shared architecture, and visual design.

Leaf is licensed under [MPL 2.0](LICENSE). Dependencies and assets retain their own licenses; see [Third-Party Notices](THIRD_PARTY_NOTICES.md).
