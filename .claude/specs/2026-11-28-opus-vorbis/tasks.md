# Tasks: Opus and Vorbis for Snapcast (`feat/opus-vorbis`)

Rules as in the other specs: spec first, tests first for the pure parts, texts in 7 locales when a string is added, docs and CHANGELOG with the change, a review at the end.

## Group 1: protocol (pure)
- [x] 1.1 `Codec` gets `OPUS`, `OGG`; `OpusHeader` (parse and build), `OggPacketReader`, `VorbisHeaders`; `CodecHeaderMessage` carries them; tests first (including a real Ogg Vorbis file).
## Group 2: client
- [x] 2.1 `OggFrameDecoder` (pure, packet decoder seam), `MediaCodecDecoder` (generalised from the FLAC one), `AndroidDecoderFactory`, `DefaultDecoderFactory`; engine: FLAC positions for FLAC only.
- [x] 2.2 (done as `SnapcastClientEngineOpusTest` for the engine with a pass-through decoder, and `SnapcastServerTest` for the server with the app's own client; `ogg` by `OggFrameDecoderTest` with a fake platform decoder) End to end on the JVM.
## Group 3: server (API 29+)
- [x] 3.1 `OpusChunkEncoder` with the `OpusPacketEncoder` seam, `MediaCodecOpusEncoder`, capability check, `StreamSpec codec=opus`, settings.
## Group 4: docs and review
- [x] 4.1 `docs/index.md`, `docs/tech.md`, CHANGELOG, THIRD_PARTY (no library).
- [x] 4.2 (2026-11-28, own read of the diff: hostile Ogg input is fuzzed in `OggPacketReaderTest` (checksum, lacing, serial, sequence, 64 KB packet cap, bounded buffer), the headers are strict (`OpusHeader`, `VorbisHeaders`: unsigned numbers, ranges, order), the decoders are bounded by the chunk limit (`OggFrameDecoder`, `CodecDrain`), the encoder is freed with its stream and when the server closes, a refused or failed stream frees it too; no finding left. A second reviewer has not looked at it.) Review (general and security: hostile Ogg and Opus input).
## Later (after the owner tested `feat/issue325`)
- [ ] 5.1 Sendspin: Opus decode in the player, Opus encode in the hub on API 29+.
## Checks only the owner can do
- A real snapserver with `codec=opus` and `codec=ogg`... (Snapcast's `ogg` is Vorbis) against the phone's client; the phone's server with `codec=opus` against a real snapclient; sound, sync, a phone below API 29.
