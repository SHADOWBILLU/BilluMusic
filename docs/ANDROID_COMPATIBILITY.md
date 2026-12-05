# Android & Zalith Launcher 2 Compatibility Guide

## Audio Engine Design
Desktop Java audio APIs (`javax.sound.sampled`, JavaFX Media, desktop FFmpeg binaries) fail or output silence on Android ARM64 launchers.
BilluMusic decodes **MP3 (JLayer)**, **FLAC (jFLAC)**, **OGG Vorbis (JOrbis)**, and **WAV (built-in PCM/IEEE float)** purely in Java on a single background daemon thread and streams reusable 32 KB PCM16 buffers directly into Minecraft's initialized **OpenAL (`AL10`)** engine (backed by OpenAL-Soft + Oboe/AAudio in Zalith Launcher 2).

## Storage Permissions & Folder Selection
Because Minecraft runs inside a child JVM process launched by Zalith Launcher 2 (not an Android `Activity`), Java mods cannot invoke Android's `ACTION_OPEN_DOCUMENT_TREE` intent directly.
Instead, BilluMusic auto-detects Android (`ANDROID_ROOT` / `/storage/emulated/0`) and includes a **touch-friendly in-game Folder & File Browser** inside `Settings` so you can select any music folder or single track on phone storage without copying music into `.minecraft`.

## Background Audio & Focus Behavior
When Zalith Launcher 2 is minimized, Android may suspend AAudio playback or freeze the child process. Enable **Pause on Focus Lost** in Settings if you want BilluMusic to pause cleanly when switching apps.

## Zalith Launcher 2 Custom Controls
In Zalith Launcher 2's control layout editor, add compact edge buttons mapped to:
- `F8` (Menu), `F9` (Play/Pause), `F10` (Next), `F7` (Previous).
All keybinds are strictly ignored while typing in chat or any text box.
