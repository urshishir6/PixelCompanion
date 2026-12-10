# API Keys & Configuration Guide

All API keys entered in Pixel's Settings screen are encrypted at rest on the tablet using **Android Keystore AES-256-GCM** (`KeystoreCrypto.kt`) and are excluded from cloud backups (`backup_rules.xml`).

## 1. AI Intelligence Provider (Choose One)

Open **Settings → AI Intelligence & API Keys**:

- **OpenAI**: Get a key from `https://platform.openai.com/api-keys`. Recommended model: `gpt-4o-mini` (fast & low cost) or `gpt-4o`.
- **Anthropic Claude**: Get a key from `https://console.anthropic.com/`. Recommended model: `claude-3-5-haiku-latest` or `claude-3-5-sonnet-latest`.
- **Google Gemini**: Get a key from `https://aistudio.google.com/apikey`. Recommended model: `gemini-2.5-flash`.

## 2. Natural Human-Like Voice (TTS)

Open **Settings → Natural Voice (TTS)**:

- **OpenAI Neural Voice**: Uses your OpenAI API key (`gpt-4o-mini-tts` streaming 24kHz PCM). Recommended voices: `coral`, `nova`, `ash`.
- **ElevenLabs Voice**: Enter your ElevenLabs API key and Voice ID from `https://elevenlabs.io/`. Uses `eleven_flash_v2_5` streaming PCM.
- **Device Local TTS (Offline)**: Works with zero API keys and zero internet!

## 3. Speech-to-Text (STT)

- **Android Speech Recognizer**: Works out of the box (uses device/Google recognition; offline if language pack is downloaded).
- **OpenAI Whisper**: Uses your OpenAI API key to transcribe recorded command clips after wake-word detection.
- **Vosk Offline Recognizer**: 100% offline transcription once you tap **Download Offline Wake Model (~40 MB)** in Settings.

## 4. Weather, News & Web Search

- **Open-Meteo Weather**: Requires **no API key**. Defaults to **Seoul**; use **Find** in Settings to switch cities.
- **Built-in Web Search & Tech News**: Uses Hacker News Algolia, DuckDuckGo Instant Answer, and Wikipedia REST with **no API key**.
- **Optional Tavily Search Key**: Add a key from `https://tavily.com/` in Settings for richer general web search results.

## 5. Offline Wake Word ("Hey Pixel")

Choose between:
1. **Offline Personal Voiceprint (Zero Download)**: Tap **Enroll "Hey Pixel"** in Settings and record 2–3 samples of your voice.
2. **Vosk Offline "Hey Pixel" Model**: Tap **Download Offline Wake Model (~40 MB)** for speaker-independent offline detection.
3. **Manual Tap-to-Talk Only**: Disables continuous microphone listening.
