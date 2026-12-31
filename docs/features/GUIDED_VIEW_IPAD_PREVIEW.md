# iPad Guided View development preview

The ordinary `iosApp/project.yml` builds the regular app without the Guided View controls or ONNX Runtime. The separate `project-guided-preview.yml` opts in on iPad and uses `net.digitalbc.leafreader.guidedipad`. Enter Guided View from the single-page reader. The camera moves only on input, holds at the same full page after the last panel, and respects Reduce Motion. The inspection menu can show detector proposals when needed. The shared decoder fixes preview confidence at **0.90**.

## Local build inputs

Place the iOS `onnxruntime.xcframework`, its license and third-party notices, and the approved model and its notices in the Git-ignored `iosApp/PreviewRuntime/`. The official [Microsoft.ML.OnnxRuntime 1.28.0 package](https://www.nuget.org/packages/Microsoft.ML.OnnxRuntime/1.28.0) contains `runtimes/ios/native/onnxruntime.xcframework.zip`. Verify the NuGet catalog package digest before extracting. The SHA-256 of the nested framework archive used for the private candidate is `0299c13fb655fe8a23ad752fa049f78d6b983d905b101ba125fd2ccd4b69304d`. Use the package's `LICENSE` and `ThirdPartyNotices.txt` as `ONNX-Runtime-LICENSE.txt` and `ONNX-Runtime-Notices.txt`.

Use the existing privately provisioned `guided-model.onnx` and copy its matching `RF-DETR-LICENSE.txt` and `RF-DETR-NOTICE.txt` into the same folder. The scanner checks the model's SHA-256 `38d42cd9717359914aa40376ec554c7741e4abf37c989ce8a16e6c7c9bc37a29` before inference. There is no downloader or server inference path.

Generate the opt-in project with `xcodegen generate --spec iosApp/project-guided-preview.yml --project iosApp`, then run `pod install` in `iosApp` and build the generated workspace with the usual shared-framework toolchain. Use a disposable checkout and isolated DerivedData. The preview sets the app identity on the app target only, so embedded libraries and resources retain their own identifiers. The preview disables Xcode's Debug dylib split. Use development signing for device installs. The preview and its bundled model are for private device QA.

## Review checks

Build the ordinary target without any preview runtime inputs and verify the missing opt-in entry. Build the preview and check signature, distinct bundle ID, bundled model hash, and framework identities. On iPad, check a guided page in portrait and landscape, the inspection menu, Reduce Motion, forward and reverse taps, the whole-page pullback and continued page turning. Device installation and store publication are separate.
