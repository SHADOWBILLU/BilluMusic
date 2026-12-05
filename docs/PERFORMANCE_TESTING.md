# BilluMusic Performance Testing Protocol

Do not assume zero FPS impact without measuring on your target device. Use this checklist on **POCO X6 Pro (Zalith Launcher 2)** and Desktop:

## Test Matrix
| Scenario | Device | Avg FPS | 1% Low FPS | Used RAM (F3) | Notes |
| :--- | :--- | :---: | :---: | :---: | :--- |
| Vanilla / Baseline (no BilluMusic) | POCO X6 Pro | _TBD_ | _TBD_ | _TBD_ | Stand in hub/world for 60s |
| BilluMusic Installed (Idle, HUD Hidden) | POCO X6 Pro | _TBD_ | _TBD_ | _TBD_ | Confirm 0 background scans |
| Playing Local MP3 + Compact HUD | POCO X6 Pro | _TBD_ | _TBD_ | _TBD_ | Check for GC stutter |
| Playing Lossless FLAC + Expanded HUD + Art | POCO X6 Pro | _TBD_ | _TBD_ | _TBD_ | Measure decode thread overhead |
| Skipping 10 Tracks Rapidly | POCO X6 Pro | _TBD_ | _TBD_ | _TBD_ | Verify no clicks/pops or VRAM leak |

## Built-In Optimizations Verified in Code
1. **Zero Main-Thread I/O:** Library scanning, audio decoding, tag parsing, and image downscaling run exclusively off-thread.
2. **Pre-Allocated Audio Buffers:** One reusable `byte[32768]` PCM buffer + one direct `ByteBuffer` per backend instance.
3. **Persistent Library Cache (`billumusic-index.json`):** Unchanged files skip disk reads on launch.
4. **Bounded 16-Entry Artwork LRU Cache:** Evicted GPU textures are explicitly deleted via `TextureManager.deleteTexture`.
5. **Timestamp String Caching:** `mm:ss` strings update once per second instead of allocating strings every render frame.
