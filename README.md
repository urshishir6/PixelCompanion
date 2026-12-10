# Project PIXEL — Android Tablet AI Companion

**PIXEL** is a native Kotlin + Jetpack Compose AI companion designed specifically to turn an older Android tablet (Android 6.0 Marshmallow / API 23+) into an expressive, voice-controlled virtual desk companion.

## Key Features Implemented

- **Expressive Animated Character (`PixelCharacterCanvas`)**: Custom Compose `Canvas` vector character with natural blinking, pupil gaze tracking toward touch, floating/breathing motion, real-time lip-sync mouth movement, and 14 contextual emotional states (`HAPPY`, `SAD`, `ANGRY`, `SLEEPY`, `EXCITED`, `SURPRISED`, `CONFUSED`, `CURIOUS`, `THINKING`, `LISTENING`, `SPEAKING`, `EMBARRASSED`, `PLAYFUL`, `ANNOYED`).
- **Touch & Motion Sensors (`EmotionManager`, `ShakeDetector`)**: Drag to make Pixel follow your finger, tap his head to cheer him up, tap repeatedly to annoy him, or shake the tablet to trigger his angry shake quips (with automatic UI fallback when a tablet lacks accelerometer/gyroscope hardware).
- **Offline Wake Word & Privacy-First Audio**:
  - **Personal Offline Voiceprint (MFCC + DTW)**: Pure Kotlin DSP wake-word matching with zero external downloads.
  - **Vosk Offline Grammar Mode**: Optional ~40 MB one-tap offline `"Hey Pixel"` model download inside Settings.
  - **Foreground Microphone Service**: Adaptive RMS+ZCR VAD gates audio frames locally; standby audio is never uploaded to the cloud.
- **Natural Human-Like Voice (`TtsManager`)**: Streaming 24kHz PCM playback for **OpenAI Neural TTS** (`gpt-4o-mini-tts`) and **ElevenLabs**, plus emotion-modulated offline **Android Local TTS**, with instant tap/wake interruption.
- **Multi-Provider AI Brain + Local Fast Path**:
  - Switchable **OpenAI**, **Anthropic Claude**, and **Google Gemini** providers with unified tool calling.
  - Deterministic `LocalIntentRouter` handles time, date, volume, mute, media controls, brightness, app launching, timers, and basic reminders locally with zero API cost.
- **Live Weather, Web Search & Daily Companion**:
  - **Open-Meteo** live weather + 3-day forecast (defaults to Seoul; searchable for any city, cached for offline view).
  - **AI & Tech News + Web Search** via Hacker News Algolia, DuckDuckGo Instant Answer, Wikipedia REST, and optional Tavily API.
  - **Daily Briefing** combining greeting, time, weather, due reminders, optional Calendar events, and top tech news.
- **Persistent Room Memory & Keystore Security**:
  - SQLite (`Room`) stores long-term memories, conversation context, reminders, alarms, notes, to-dos, and custom voice shortcuts with export/delete controls.
  - API keys are encrypted at rest using hardware/TEE-backed **Android Keystore AES-256-GCM**.

## Compatibility Target

- `minSdk = 23` (Android 6.0 Marshmallow)
- `compileSdk = 34` / `targetSdk = 34`
- `coreLibraryDesugaring` enabled for `java.time` on older tablets
- Battery-Saver animation intensity mode for low-end GPUs/CPUs

## Documentation

- [API Keys & Configuration Guide](docs/SETUP_AND_API_KEYS.md)
- [Building & Installing on an Older Android Tablet](docs/TABLET_INSTALL_GUIDE.md)
