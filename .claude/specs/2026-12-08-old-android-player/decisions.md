# Decisions and open points

- **D1 One APK for 4.4 and 6** (`minSdk 19`), version gates for what is newer; no separate builds per Android version (owner, 2026-12-08).
- **D2 A shared library in a new repository; only the new player references it at first.** YAACC is not touched for a spike. After the player works
  stably the YAACC repository migrates to the library (owner, 2026-12-08). While the code exists twice: extract it **with its git history**
  (`git subtree split` or `git filter-repo`), **freeze** the Sendspin and `multiroom` packages in `yaacc-code` during the spike and make fixes in the
  library first, then port them; the migration is then mostly deleting the old packages.
- **D3 Sendspin first, Snapcast later, in the same library** as another module (owner, 2026-12-08, recommended). `multiroom` (engine, codecs, feed,
  discovery) is already shared by both protocols and goes first. The layout (modules `multiroom`, `sendspin`, later `snapcast`) makes the second step an
  addition, not a restructuring. The Snapcast client should work on old devices too (plain TCP, no handshake maths); it needs the server to send PCM,
  Vorbis or (on 6) Opus.
- **D4 F-Droid:** the library is taken **as source**: a **git submodule** in the player repository (F-Droid metadata `submodules: yes`), or an F-Droid
  **srclib**. No publishing to Maven Central (not needed, signing and release process not wanted). The existing JitPack use (PhotoView) shows that the
  build already accepts external repositories, but our own library is built from source. YAACC needs `submodules: yes` in its metadata once it migrates.
  Each app release must point at a pushed, tagged library commit. Expect one round of fixes at the first F-Droid build, as for the YAACC merge request.
- **D5 Names (decided, owner, 2026-12-23):** the library is `yaacc-libs`, the player is `yaasp` (yet another Android Sendspin player). Both repositories exist
  (`github.com/tobexyz/yaacc-libs`, `github.com/tobexyz/yaasp`) and are empty. The player name does not mention old Android, so the app stays general if
  `minSdk` is raised later; it holds the Sendspin app for really old devices.
- **D6 UPnP and Cling are not part of this.** Design rule only: discovery and network code stay behind small interfaces in the library so that a UPnP module
  could be added; decide after the library has proven itself in the player and in YAACC.
- **D7 A spike inside the YAACC repository as a module was considered and rejected** (owner, 2026-12-08): too much influence on YAACC for an experiment.

- **D8 A software FLAC decoder in the library** (owner, 2026-12-23: "we implemented it on the ESP, can we add it as a software codec"). It is added to the task
  list as its own task, after the extraction and before the player is tried on the old devices. **Pure Java** (recommended): no NDK, no ABI matrix, JVM
  tests, F-Droid builds from source without a native toolchain. Alternative, not chosen: bind the C++ decoder of the ESP core through the NDK (one code
  base for the format, but native builds for every ABI of old devices, `armeabi-v7a` and possibly `x86`/`mips`). The decision is reversible: the decoder
  sits behind `FrameDecoder`.

## Open points

- **O1 Dependencies of the candidate packages on app classes** (the logger, `Yaacc`, preferences, `R`): not measured yet. It decides whether the extraction
  is a few interfaces or a larger refactor. First task.
- **O2 FLAC from the platform** is believed to start at API 27; check on the devices (no longer blocking: D8 gives FLAC everywhere). **Opus on API 21 and 22** likewise.
- **O3 mDNS on 4.4:** system `NsdManager` or a bundled library.
- **O4 QR scanner** on API 19 (`zxing-android-embedded`) or paste only.
- **O5 Handshake time and CPU load** of the Java crypto on a slow device.
- **O7 Speed of the software FLAC decoder** on the slowest device (4.4, Dalvik without JIT): does it keep up at 44.1 kHz stereo and at 48 kHz? Measure on the device; the fallback is PCM.
- **O6 Which devices** (models, CPU, RAM) and whether they have working Wi-Fi power management.
