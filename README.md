# BilluMusic — Cross-Platform Minecraft Music Mod (v1.2.6)

Integrated, OpenAL-native music player for **Minecraft Forge 1.8.9** and **Minecraft Fabric 26.2**, built for **Zalith Launcher 2 (POCO X6 Pro / Android ARM64)**, **PojavLauncher**, and **Desktop (Windows / Linux / macOS)**.

## Quick Build in Termux (Android — No PC Needed)
```bash
pkg update && pkg install openjdk-17 openjdk-25 unzip -y
termux-setup-storage
cd ~
unzip -o /storage/emulated/0/Download/BilluMusic-Workspace-v2.7.zip
cd ~/BilluMusic
chmod +x build-forge.sh build-fabric.sh build-all.sh

# Build Forge 1.8.9 only (OpenJDK 17):
./build-forge.sh

# Build Fabric 26.2 only (OpenJDK 25):
./build-fabric.sh

# Or build BOTH versions in one command:
./build-all.sh
```

Compiled JARs are exported automatically to:
`/storage/emulated/0/BilluMusic-Builds/`
- `BilluMusic-Forge-1.8.9-1.2.6.jar`
- `BilluMusic-Fabric-26.2-1.2.6.jar`

## Installing on Zalith Launcher 2
- **Forge 1.8.9:** Set instance runtime to **Java 8**, copy `BilluMusic-Forge-1.8.9-1.2.6.jar` to `mods/`.
- **Fabric 26.2:** Set instance runtime to **Java 25**, install **Fabric Loader 0.19.3+** and **Fabric API (26.2)**, copy `BilluMusic-Fabric-26.2-1.2.6.jar` to `mods/`.
- Put `.mp3`, `.flac`, `.wav`, or `.ogg` songs in `/storage/emulated/0/Music/` (enable All Files Access for Zalith Launcher 2) or in `<instance>/music/`.
- Press **`F8`** or type **`/bmusic`** in chat to open the menu, and **`/bmusic test`** to verify OpenAL sound output.
