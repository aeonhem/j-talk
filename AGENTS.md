# J-Talk Android Dictation App

J-Talk is an offline-first Android dictation app merging Ramblr's Android UI and cloud-fallback pipeline with Telegram's TinyASR (`tinyasr/`, Apache-2.0) Rust speech-to-text engine.

## Toolchain
- JDK: OpenJDK 21 (Gradle compiles Kotlin/Java with JVM target 17)
- Android SDK: `C:\Users\aeonh\AppData\Local\Android\Sdk` (`ANDROID_HOME`), NDK `27.2.12479018`, CMake `3.22.1`
- Rust: `C:\Users\aeonh\.cargo\bin\cargo.exe` with `aarch64-linux-android` target installed
- Build `libtinyasr.a`: `cargo build --release --target aarch64-linux-android --features c-api` inside `tinyasr/`

## Build and Test Gates
- Unit tests: `.\gradlew.bat testStorefrontDebugUnitTest`
- Debug APK: `.\gradlew.bat assembleStorefrontDebug`
- Output APK: `app\build\outputs\apk\storefront\debug\J-Talk-*-storefront-debug.apk`

## Invariants
- Keep `applicationId = "com.jtalk.app"` (separate from `com.trevornk.ramblr`).
- Keep `namespace = "com.trevornk.ramblr"` to avoid unnecessary package churn across existing files.
- Never ship `sherpa-onnx`, `onnxruntime`, or `llama.cpp` native binaries in J-Talk.
- Preserve Ramblr's cloud fallback chain (OpenAI-compatible custom base URL, Gemini, Groq, Anthropic) so a self-hosted PC server over Tailscale can be configured later.
- Never commit secrets or API keys.
