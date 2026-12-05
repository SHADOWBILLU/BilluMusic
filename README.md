<div align="center">

<img src="icon.png" alt="Billu Music Icon" width="96" height="96" />

# 🎵 Billu Music

**In-Game Music Player & Audio Controller for Minecraft (Fabric 26.2 & Forge 1.8.9)**  
Built for **Zalith Launcher** on Android, Laptops & Desktop PCs.

![Minecraft](https://img.shields.io/badge/MINECRAFT-26.2%20%7C%201.8.9-2ea44f?style=for-the-badge)
![Loaders](https://img.shields.io/badge/LOADERS-FABRIC%20%7C%20FORGE-007ec6?style=for-the-badge)
![Launcher](https://img.shields.io/badge/ZALITH%20LAUNCHER-READY-8a2be2?style=for-the-badge)
![Release](https://img.shields.io/badge/RELEASE-1.2.6-ff69b4?style=for-the-badge)

</div>

---

## ✨ Why BilluMusic?

Most music setups on mobile or desktop force you to keep a heavy media app running in the background or break down across Java runtimes. **BilluMusic** streams audio straight through Minecraft's own OpenAL engine with pure-Java decoders, a Lunar-style customizable HUD, and smart library indexing built directly into the mod.

---

## 🚀 Core Features & Cool Details

### 🔊 1. Native OpenAL Audio Engine (Zero Background Apps)
* **Dual-Backend OpenAL Architecture:** Uses LWJGL2 OpenAL on **Forge 1.8.9** (Java 8) and LWJGL3 OpenAL on **Fabric 26.2** (Java 25 + Blaze3D) for low-latency audio streaming directly inside Minecraft.
* **Automatic Vanilla Music Muting:** Silences vanilla background music while BilluMusic tracks are playing so your soundtrack never clashes with in-game ambiance.
* **Built-In Audio Self-Test:** Run `/bmusic test` anytime to verify OpenAL source creation, active playback state, error flags (`0x0`), and master volume status.

### 🎶 2. Pure-Java ARM64-Safe Decoders & Online Streams
* **Local Lossless & Lossy Formats:** Decodes **MP3** (JLayer), **FLAC** (jFLAC), **OGG Vorbis** (JOrbis), and **WAV** without relying on external native binaries.
* **Online Radio & Stream Support:** Supports streaming **HTTP/HTTPS MP3**, **Icecast**, and **Shoutcast** streams with rapid socket abort support.
* **Metadata & Cover Art Extraction:** Reads ID3, FLAC, and Vorbis tags plus embedded album artwork so your tracks display clean titles, artists, albums, and covers in the GUI and HUD.

### 🎨 3. Lunar-Style Customizable HUD & GUI
* **Compact & Expanded HUD Modes:** Switch between a sleek minimal widget and a fuller card showing track details, progress, and live equalizer bars.
* **Interactive Drag-and-Drop HUD Editor:** Open `/bmusic editor` to move, scale, and tune your HUD directly over your screen.
* **Library Organization:** Automatically scans `/storage/emulated/0/Music/` and your instance `music/` directory, caching indexed tracks and grouping them into **All Songs**, **Albums**, **Playlists**, and **Radio Streams**.

---

## 🎮 Commands & Keybinds

### Commands (`/bmusic`)
| Command | Description |
| :--- | :--- |
| `/bmusic` | Open the main BilluMusic library & player menu |
| `/bmusic editor` | Open the interactive HUD layout editor |
| `/bmusic log` | Display recent tracker events in chat |
| `/bmusic minstop` | Toggle **Stop on Minimize** (`ON` by default) |
| `/bmusic autostop` | Toggle **Background Close Checker** (`ON` by default) |
| `/bmusic lagpause` | Toggle **300 ms Pause on Lag Spikes** (`OFF` by default) |
| `/bmusic test` | Run an OpenAL audio beep diagnostic test |

### Default Keybinds
* **`F8`** — Open Music GUI
* **`F9`** — Play / Pause
* **`F10`** — Next Track
* **`F7`** — Previous Track

---

## 📦 Install

1. Download the matching `.jar` from [**Releases**](https://github.com/SHADOWBILLU/BilluMusic/releases) (`BilluMusic-Fabric-26.2-1.2.6.jar` or `BilluMusic-Forge-1.8.9-1.2.6.jar`).
2. Place it inside your Minecraft instance's `mods/` folder.
3. Launch Minecraft, press **`F8`** (or run `/bmusic`), click **Rescan**, and enjoy your music.
