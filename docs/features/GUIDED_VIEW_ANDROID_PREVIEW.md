# Android Guided View opt-in preview

The Android preview is enabled only for Full Debug with `-PleafGuidedPreview=true`. Build it with `./gradlew -PleafGuidedPreview=true :app:assembleFullDebug`. The preview has its own application ID, debug signature, and library. Standard builds omit the preview UI and ONNX runtime and retain ordinary whole-page reading.

On a test device, provision the locally verified 576 px RF-DETR ONNX model into the preview application's `no_backup/guided-model.onnx`. The detector verifies SHA-256 `38d42cd9717359914aa40376ec554c7741e4abf37c989ce8a16e6c7c9bc37a29`. Model weights are separate from the source and APK. There is no downloader. The application scans only after the reader explicitly opens Guided View.

Tap the forward edge to glide through candidate panels. After the last stop, the camera pulls back to the current whole page. A separate tap turns the page. The menu includes whole page, inspection, report and exit. Guidance remains experimental and may miss dialogue. The preview threshold is 0.90.

Run the shared JVM and Android preview tests before review. Verify an ordinary build omits the runtime, and use native tests for shared ordering on iOS and motion on Fold and tablet. Store distribution and a consumer model setup are separate decisions.

The opt-in APK includes the [ONNX Runtime v1.28.0 license](https://github.com/microsoft/onnxruntime/blob/v1.28.0/LICENSE) and [third-party notices](https://github.com/microsoft/onnxruntime/blob/v1.28.0/ThirdPartyNotices.txt) under `assets/onnxruntime/`.
