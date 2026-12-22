# PocketTavern for iPhone

An unofficial iPhone port of [PocketTavern](https://github.com/Starkka15/PocketTavern) by starkka15,
built from the Android app's own Kotlin code with Compose Multiplatform. The original
[license](../LICENSE) applies: free to use, **not for commercial use**.

The Android app in `../app` is untouched. This folder is a separate project.

## Getting the app

1. On GitHub, open **Actions → iPhone app**, and pick the latest successful run.
2. Download **PocketTavern-unsigned** and unzip it to get `PocketTavern-unsigned.ipa`.
3. Sign and install it with ESign or another signing tool.

## What works

Importing PNG and JSON cards, creating and editing characters, lorebooks built into cards, streaming chat,
several versions of a reply, continue, editing and deleting messages, multiple chats per character, reading
aloud, native text selection, persona, and backup/restore (including Android backups).

Connects to OpenRouter, OpenAI, Claude, Google AI Studio, NanoGPT, DeepSeek, Mistral, Groq, xAI, any
OpenAI-compatible server, KoboldCpp, Ollama, llama.cpp and Text Generation WebUI.

## Not ported yet

Group chat, Stories, separate lorebooks, sampler and chat presets, themes, image generation, JavaScript
extensions, character browsing, long-term memory, author's note, `.charx` cards, and on-device models.

## Layout

- `shared/src/commonMain`: the app: storage, AI connections, chat logic, screens
- `shared/src/iosMain`: iPhone features (Keychain, voice, file and photo pickers)
- `shared/src/jvmMain`: desktop stand-in used by the tests
- `iosApp`: small Swift wrapper, app icon, and the simulator test
- `ci`: sample character and fake AI server for the simulator test

Run the tests on any computer with `./gradlew :shared:jvmTest`. It also draws every screen into
`shared/build/screens`.
