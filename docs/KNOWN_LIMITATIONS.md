# Known Limitations & Honest Technical Disclosures

1. **YouTube Music Direct Streaming:** Google provides no official YouTube Music streaming API, and YouTube's Terms prohibit extracting audio streams or bypassing DRM/ads. BilluMusic provides an **optional External Media-Session Bridge** (`127.0.0.1`, disabled by default) that reads permitted metadata and sends OS media transport commands while the official YouTube Music app plays audio.
2. **OpenAL 16-Bit Output:** Standard OpenAL (`AL_FORMAT_STEREO16`) outputs 16-bit PCM. 24-bit FLAC/WAV files play cleanly by down-converting to 16-bit PCM; true lossless badge is displayed strictly for local FLAC and WAV files, never for MP3/OGG or external streaming apps.
3. **Unsupported Codecs (`.m4a` / `.aac` / `.opus`):** Excluded to avoid heavy native FFmpeg binaries on Android ARM64. Missing or unsupported files are skipped gracefully without crashing.
4. **Android Storage Access Framework (SAF):** Child JVM mods cannot launch Android's system SAF intent directly; BilluMusic uses Zalith Launcher's granted storage permissions + an in-game touch folder browser.
5. **Termux `runClient`:** Termux compiles and packages JARs natively (`./build-forge.sh`), while graphical gameplay testing runs inside Zalith Launcher 2.
