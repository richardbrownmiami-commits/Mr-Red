# Mr-Red — Local AI and Android Device Assistant

Mr-Red is an Android 11+ application with an on-device GGUF language model, native llama.cpp inference, Android device tools, scheduled alarms and reminders, notification capture, online information tools, and a local activity database.

## Features

- Load a local GGUF model and run inference on-device using the ARMv7a 32-bit native llama.cpp runtime.
- Chat with the local model and let it request approved device tools through the tool registry.
- Open Android settings pages and launch installed applications.
- Open the phone dialer and draft SMS or WhatsApp messages.
- Set timers, alarms, one-time reminders, and recurring reminders.
- Capture notifications after the user grants Android Notification Listener access.
- Read device battery, storage, and memory status.
- Retrieve weather, news headlines, and web search results.
- Browse local activity and database records, including diagnostic events.

## Architecture

The UI is Kotlin and Jetpack Compose. `LocalLlmRuntime` calls the JNI bridge in `app/src/main/cpp/bridge.cpp`; that bridge loads llama.cpp and the selected GGUF model. The tool-calling agent dispatches approved actions through `AndroidToolExecutor`. Network-backed tools run off the UI thread.

The Android build targets API 35, supports Android 11 (API 30) and later, and packages the `armeabi-v7a` ABI. On 32-bit devices, model size and available address space are limiting factors; use a small quantized GGUF model (typically Q4) and a modest context size.

## Build

Requirements: JDK 17, Android SDK Platform 35, Android Build Tools 35.0.0, Android NDK 27.2.12479018, CMake 3.22.1, and Gradle 8.10.2.

Run `gradle :app:assembleRelease` to build the release APK. CI also runs unit tests, compiles instrumentation tests, checks APK integrity, and verifies the ARMv7 native library is present.
