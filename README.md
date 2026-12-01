# Documentation Report PDF
# [documentation report.pdf](https://github.com/user-attachments/files/35656507/documentation.report.pdf)


# P.O.S.E. — Public Android Source

**Posture Optimizer & Support Engine** is an Android sitting-posture coach. A phone watches the user from the side, estimates body landmarks, classifies posture over time, and can request short spoken guidance from Gemini. A session ends with a readable report and an optional Gemini recap with advice.

> **This is a sanitized source package, not a ready-to-use download of the private demo.** It builds without model files or cloud credentials. Posture tracking requires two omitted model binaries. Gemini requires your own authenticated HTTPS service and a sign-in/token integration. The original project's live service is not connected.

## What the app includes

- Live CameraX preview with front/rear switching and a skeleton overlay.
- Portrait and landscape layouts with large, plain-language posture indicators.
- On-device MediaPipe Pose integration and a 42-feature extraction pipeline.
- ONNX Runtime integration for a temporal posture classifier.
- Independent `forward_head`, `slouched`, and `transient` scores; steady posture is derived when no fault/movement output is active.
- Sustained-fault detection, movement/no-pose pauses, and cooldowns.
- Gemini client code for live guidance and end-of-session recaps, disabled until configured.
- Android text-to-speech, an audio test, and optional recap read-aloud.
- High-contrast session reports with elapsed time, posture percentages, coach-message counts, and tracked/untracked time.
- Synthetic test fixtures and automated tests for features, alert timing, image lifetime, session measurements, layouts, and reports.

### Pipeline

```text
Side-view camera
  → MediaPipe Pose Landmarker (Model C, on device)
  → 42 posture features per frame
  → temporal ONNX classifier (Model A, on device)
  → persistence / movement gate / cooldown
  → your authenticated coaching service
  → Gemini (Model B, on your server/cloud account)
  → on-screen guidance + Android speech
```

Gemini is called at coaching events, not continuously for every video frame. Session recaps send a graphic made from session totals rather than an additional camera photo.

## Included and intentionally omitted

| Item | Public package status | What is needed before use |
| --- | --- | --- |
| Android app source, resources, Gradle wrapper | Included | Install a compatible Android toolchain. |
| `model_spec.json` | Included | Keep consistent with the classifier you supply. |
| `pose_landmarker_lite.task` | **Omitted** | Obtain the authorized Google model and review its terms. |
| `posture_tcn.onnx` and training checkpoints | **Omitted** | Supply an approved, compatible classifier you have permission to use. |
| Model training/export project | **Omitted** | Maintain your own training/export workflow; this repository does not reproduce model training. |
| Participant photos, videos, landmarks, labels, tuning examples and archives | **Omitted** | Not required to build this app. Obtain explicit release consent before publishing any participant material elsewhere. |
| Gemini model, fine-tuning job, cloud project and deployed service | **Omitted** | Provision and pay for your own service/model. |
| Backend implementation, sign-in UI, token refresh, server token verification and usage limits | **Omitted** | Implement and test these before enabling a service for other users. A token callback is provided in the client. |
| API keys, service-account credentials, SDK paths, signing keys, local logs and IDE state | **Omitted** | Configure local/deployment secrets privately. Never commit them. |
| Haptic hardware integration | Not implemented | Feedback is text and speech. |
| Project-wide open-source license | Not selected | Copyright holders should choose one if granting reuse rights; see `LICENSING.md`. |

The app shows **Model files needed** when its required model binaries are missing. Restoring models enables local tracking and numeric session reports even if cloud coaching remains disabled. Local tracking alone does not generate Gemini tips or recaps.

## 1. Build the source

Use Android Studio compatible with the versions recorded in this project:

- Android Gradle Plugin 9.4.1 and Gradle 9.6.0.
- Android SDK Platform 37.
- The Gradle daemon toolchain requests JDK 25; Java source/bytecode compatibility is 11.
- Minimum supported Android version: Android 7.0 / API 24.

Open **this folder** in Android Studio. Let it create the ignored `local.properties` containing your SDK location. For command-line setup, copy `local.properties.example` to `local.properties` and replace its SDK placeholder with your own path.

From this directory:

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
```

On Windows, use `gradlew.bat`. If your shell cannot find Java, set `JAVA_HOME` to a suitable JDK installed on your machine. Dependency/toolchain downloads require internet access on the first build.

The debug APK is generated under `app/build/outputs/apk/debug/`. It is not included in this public folder. A successful source build does **not** mean omitted models, cloud services or authentication are configured.

The public sample uses application ID `com.pose.optimizer.publicsample` and app label **P.O.S.E. Public Sample**, so it can be installed alongside the original demo without replacing it.

## 2. Restore approved model assets

Place these files in `app/src/main/assets/`:

```text
model_spec.json                included
pose_landmarker_lite.task       obtain separately
posture_tcn.onnx                obtain/export separately
```

For MediaPipe, start with the [official Pose Landmarker documentation and model downloads](https://ai.google.dev/edge/mediapipe/solutions/vision/pose_landmarker). This package does not grant rights to redistribute that model bundle.

The ONNX classifier must match the included implementation:

| Contract | Expected value |
| --- | --- |
| Input name | `features` |
| Input type and shape | float32 `[1, 60, 42]` |
| Output | float32 logits `[1, 3]` |
| Class order | `forward_head`, `slouched`, `transient` |
| Feature history | 60 frames at a target 15 samples/second, about 4 seconds |
| Feature definitions | The 42 fields and order in `model_spec.json`, implemented by `FeatureExtractor.kt` |
| Normalization | Built into the classifier; do not normalize a second time in the app |
| Probability conversion | The app applies sigmoid to each output logit |

An arbitrary posture model with different features, shapes, normalization, labels or output activation will not work unchanged. Update the classifier, feature pipeline and metadata together if you change this contract.

Model binaries are excluded by `.gitignore` as a safeguard against accidental redistribution. Keep them private unless their rights holders explicitly authorize public release and you have added the required licensing/attribution.

## 3. Enable Gemini with your own protected service

Cloud coaching is deliberately disconnected by default. Both of these are required:

1. An HTTPS service URL for a backend you operate.
2. A real sign-in/token integration in the Android client and matching token verification on the server.

Set the URL in ignored `local.properties`:

```properties
pose.geminiBaseUrl=https://your-coach.example
```

Alternatively, set `POSE_GEMINI_BASE_URL` as a Gradle property or environment variable. Precedence is Gradle property, then environment variable, then `local.properties`. Rebuild after changing it. HTTPS is required; embedded credentials, query strings and fragments are rejected.

Next, integrate your chosen sign-in SDK and supply `GeminiClient` with an `accessTokenProvider` when it is constructed in `MainActivity`. This is a suspend callback returning a fresh, short-lived user token, or null when the user is not signed in. Without a provider, cloud coaching stays disabled even if a URL is present. A blank token rejects a request locally before it reaches the network. No authentication SDK, login screen or token issuer is bundled.

The backend must verify and authorize users, enforce usage limits, handle image/request-size limits, and keep Google/Gemini credentials server-side. A URL or shared secret embedded in an APK is not a secure way to protect a billing-backed API.

See **[the backend contract](docs/backend-contract.md)** for the exact request, response and authentication interface. Your service must support both live photo/score guidance and whole-session report prompts. The original project's tuned model and service are not provided or reachable through this copy.

The app's configuration, including a service URL you choose, is compiled into the APK and is inspectable. Never put a Gemini API key, service-account key or long-lived token into it.

## 4. Use the configured app

1. Place the phone so the selected camera sees a clear **side view** of the seated user, including head, shoulder, hip and knee.
2. Choose the front/rear camera and optionally test the voice before starting.
3. Tap **Start session**, sit upright and still, and allow the pose history to warm up.
4. Read the large head/back indicators and coaching state. Once configured, Gemini tips appear as text and are spoken if the phone's English speech engine is available and audible.
5. Tap **Stop session** to see the report. When configured and sufficient data exists, Gemini prepares a recap, two practical adjustments and a small next-session goal.

Rotating or switching cameras keeps the session open but rebuilds pose history for the new view. Leaving the activity stops the session. Reports are held in memory; this package does not implement persistent session history or an export/account system.

### Feedback timing

The shipped metadata uses a fault trigger of 0.60, a movement gate of 0.50, five seconds of sustained fault detection, and a 20-second per-fault cooldown after relevant feedback is delivered. Missing poses and movement interrupt the sustained-fault timer. Cloud/network generation time is additional and varies; a physical posture does not guarantee the classifier will recognize it.

### Privacy and limitations

Landmark extraction and posture classification run on the device once the models are installed. If you enable cloud coaching, a cropped camera frame and classifier scores are sent for live tips. End-of-session recaps send aggregated session measurements as a generated graphic. Review your backend/provider retention, access controls and user disclosures before distributing a configured app.

This is a research prototype. Validate model accuracy, movement gating, camera framing, portrait/front-camera behavior, battery/thermal performance, network failures and actual speech playback on your target phones. Camera-derived labels and generated suggestions are not medical diagnoses. Frame-based tests do not establish real-world accuracy.

## Tests

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug
./gradlew :app:assembleDebugAndroidTest
```

This sanitized package was built in an isolated temporary copy: debug APK build, instrumentation-test APK build, all **46 JVM tests**, and lint passed (no lint errors). Checks also confirmed that the compiled default backend URL is empty, both model binaries are absent, unauthenticated/unconfigured cloud requests are blocked locally, and missing assets produce setup instructions. No live cloud service was called for this verification.

The JVM tests use synthetic landmark fixtures and Android UI/graphics simulation. They do not contain participant images and do not make live Gemini calls. The on-device classifier inference test requires the approved ONNX asset and is skipped if it has not been restored. Building the instrumentation APK is not the same as executing it on a phone.

There is no dependency on a private parent repository or checkpoint for these source-package tests. Training, re-export and source-checkpoint/ONNX parity checks are outside this package.

## Publishing this folder

Upload or initialize a new Git repository from **this folder's contents only**. The surrounding workspace is not part of the public package. No Git history is included.

The provided `.gitignore` excludes local configuration, credentials, IDE state, caches, build outputs, model binaries and common dataset/archive formats. GitHub's web uploader does not apply local Git ignore rules: if you later build inside this folder, remove generated/local files before a drag-and-drop upload, or publish through Git with the exclusions in place.

Before adding new files, review them for secrets and participant material. The preparation of this source copy does not secure or alter any previously deployed private/demo backend.

Read **[LICENSING.md](LICENSING.md)** and **[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)** before choosing a project license, adding model assets, granting reuse rights or distributing an APK.
