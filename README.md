# Agent Messenger

Agent Messenger is an Android chat and voice-call client for a local Codex agent. The Android app connects to the PC bridge over Tailscale. ChatGPT plan sign-in and agent execution happen on the PC through Codex app-server.

## Open the Android app

1. Install Android Studio on the development PC.
2. Clone this repository and open its root folder in Android Studio.
3. Let Android Studio install the configured Android SDK and sync Gradle.
4. Connect an Android phone with USB debugging enabled, then run the app configuration.

The project currently targets Android API 37 and requires Android API 36 or newer.

## Run the PC bridge

The `pc-bridge` folder contains the Windows bridge and its launcher.

1. Install Node.js and Tailscale on the PC.
2. Install and sign in to Codex on that PC.
3. Start the bridge using `pc-bridge/start-bridge.cmd`.
4. Pair the phone with the PC bridge from Agent Messenger's Connection settings.

The bridge exposes its phone-facing listener only on the PC's Tailscale IPv4 address. Pairing and ChatGPT sign-in credentials are stored on the PC and must be set up separately on each PC. Never commit local bridge data, OAuth credentials, Android signing keys, or `local.properties`.

## Project contents

- `app/`: Android app source, resources, and manifest.
- `pc-bridge/`: Windows bridge and call tools.
- `gradle/`, `gradlew*`, and Gradle build files: Gradle wrapper and project configuration.

This repository excludes generated APKs, build output, machine-specific Android SDK paths, and per-PC authentication state.
