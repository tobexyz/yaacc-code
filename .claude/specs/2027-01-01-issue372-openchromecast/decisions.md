# Decisions and open questions: Cast (#372)

Status 2027-01-01: **nothing decided yet.** The recommendations are mine; the owner answers.

## Recommended decisions (to confirm)
### D1. YAACC is a Cast **sender** only
Recommended: yes. Reasons: the receiver direction needs a Google-issued device identity for the stock apps (not possible), and third-party senders are already served by the other receivers in YAACC. Same line as FCast D1.

### D2. The protocol layer is written by hand, no Google SDK
Recommended: yes. The Cast SDK for Android needs Google Play Services (not on F-Droid builds, not on every TV box) and a Google account context; the protocol needs about 100 lines of protobuf and JSON. No new dependency.

### D3. No device authentication check in the first version
Recommended: send the challenge, do not verify the answer (as OpenChromecast's own sender and pychromecast do). Verifying would mean embedding Google's two Cast root certificates and would **reject OpenChromecast itself** (it cannot be signed by them). A later option: show "verified Google device" when the chain validates and nothing otherwise.

### D4. One card per device, no grouping of Google devices as a YAACC feature
Recommended: a Google speaker group is one device to YAACC.

### D5. YAACC keeps the queue, one `LOAD` per item
Recommended: as FCast phase 1; the Cast queue messages are optional later.

### D6. The receiver id is the endpoint, not the device id (implementation, 2027-01-02)
`cast:<host>:<port>`, as `fcast:` and the Snapcast server key are. The design text said "keyed by device id"; it is not, because a device that is typed in by hand has no device id, and a hand-made entry and a found one must be one card. The device id (`id` of the TXT record) is kept as a hint only. A device whose address changed is a new card, the same as for FCast. The name shown is the one the owner gave (`fn`), then the instance name, then the address.

### D7. Group detection by model only
`md=Google Cast Group` marks a speaker group. The capability bit 32 is not used: a single Google Home announces `ca=199204`, which has it set.

## Questions for the owner
- **Q1. Build it at all?** It is a new protocol (roughly FCast phase 1 in size). OpenChromecast is young; the value for YAACC users is mostly the **real Chromecasts and Google TV devices**, which many people have, not OpenChromecast. If the answer is "not now", this folder stays as the analysis and the issue can be answered with the short answers of `requirements.md`.
- **Q2. Is there a real Chromecast / Google TV / Nest speaker to test with?** Without one the codec and session can be built and tested against OpenChromecast and a fake, but not released with confidence (notes.md, section 3 items 3 and 4).
- **Q3. Spike first?** Recommended: yes: Group 1 of `tasks.md` (one afternoon with a device: discover, connect, `LAUNCH CC1AD845`, `LOAD` a music file and a picture from YAACC's own server, check the heartbeat and what happens without CORS headers) before anything is built. The result decides whether CORS headers and codec checks are needed.
- **Q4. Display and speaker-group devices:** show them with a hint (recommended) or hide devices that do not look like media targets?
- **Q5. Naming:** "Cast" as the protocol name in the UI and "Chromecast/Google Cast compatible devices" in the docs with Google's disclaimer (recommended), or avoid the Google names in the UI entirely ("Cast receivers")?
- **Q6. First page switch:** one more switch (*Cast support*) in the list, or only in the settings page?
