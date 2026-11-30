# Third-party components

This source package uses third-party tools and libraries through Gradle. Their licenses are separate from the application code's licensing status in `LICENSING.md`.

| Component | Upstream licensing information |
| --- | --- |
| Gradle wrapper | Apache-2.0; bundled license extracted from the included wrapper JAR in `third-party/gradle-wrapper-LICENSE.txt` |
| AndroidX / CameraX | [Android Open Source Project licensing](https://source.android.com/docs/setup/about/licenses) |
| Material Components for Android | [Upstream license](https://github.com/material-components/material-components-android/blob/master/LICENSE) |
| MediaPipe Tasks Vision | [Upstream license](https://github.com/google-ai-edge/mediapipe/blob/master/LICENSE) |
| ONNX Runtime | [Upstream license](https://github.com/microsoft/onnxruntime/blob/main/LICENSE) |
| OkHttp | [Upstream license](https://github.com/square/okhttp/blob/master/LICENSE.txt) |
| Kotlin / Kotlin coroutines | [Kotlin license](https://github.com/JetBrains/kotlin/blob/master/license/LICENSE.txt), [coroutines license](https://github.com/Kotlin/kotlinx.coroutines/blob/master/LICENSE.txt) |
| JUnit 4 / Robolectric | [JUnit license](https://github.com/junit-team/junit4/blob/main/LICENSE-junit.txt), [Robolectric license](https://github.com/robolectric/robolectric/blob/master/LICENSE) |

Versions are recorded in `gradle/libs.versions.toml` and `app/build.gradle.kts`. This is an inventory of the main direct dependencies, not a complete notice bundle for every transitive dependency or native library in a future APK. Review the resolved dependency graph and preserve all applicable notices before distributing binaries.

No license for the omitted MediaPipe model bundle or application-trained posture weights is granted by this inventory. Obtain those assets from their authorized source and review their terms independently.
