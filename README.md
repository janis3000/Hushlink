<p align="center">
  <img src="docs/icon.jpg" width="120" alt="Hushlink icon" />
</p>

<h1 align="center">Hushlink</h1>

<p align="center">
  <strong>100% local, end-to-end encrypted Android audio baby monitor with on-device cry & wind detection.</strong>
</p>

Hushlink turns two Android phones (Android 10+ / API 29+) into a private, phone-to-phone baby monitor over your local Wi-Fi network or personal hotspot — with zero servers, zero accounts, zero subscriptions, and zero analytics.

---

## Features

- **Single APK, Dual Mode** — Install the same app on both phones and choose **Baby Unit** (transmitter) or **Parent Unit** (receiver/analyzer).
- **100% Local & Private** — No cloud APIs, Firebase, FCM, WebRTC signaling servers, ads, or analytics SDKs. Audio never leaves your LAN or hotspot.
- **End-to-End Encrypted Streaming** — Every connection performs an ephemeral **ECDH (P-256)** key exchange with **HKDF-SHA256** key derivation and mutual **HMAC-SHA256** PIN verification (the PIN is never sent in plaintext). All post-handshake audio, heartbeat, and shutdown frames use **AES-256-GCM** with strict monotonic sequence numbers (replay/reorder protection) and AAD binding. Failed PIN attempts are rate-limited per IP (30 s lockout after 5 failures).
- **On-Device ML Cry Detection** — Runs Google's **YAMNet** (`yamnet.tflite`, MediaPipe Tasks Audio on CPU) on the Parent Unit independently of speaker mute state:
  - ~975 ms sliding window with a configurable **Silence Noise Gate** (`-45 dBFS` default) to save battery.
  - Watches cry classes (`Baby cry, infant cry`, `Crying, sobbing`, `Whimper`, `Wail, moan`) with **2-of-3 consecutive-window confirmation**.
  - **Sustained-Noise Fallback** for continuous loud noise (`>= 3.0 s` above threshold, tolerating `< 300 ms` dips).
  - Configurable sensitivity, cooldown (`30s`–`120s`), **Auto-Unmute on Alert**, **5-minute Snooze**, and optional live YAMNet calibration label.
- **Outdoor Mode & Wind Filtering** — Stateful 2nd-order **300 Hz Butterworth high-pass filter** removes low-frequency wind rumble while keeping the baby-cry frequency band intact. Combines DSP energy-ratio detection with YAMNet wind classes (`Wind`, `Rustling leaves`, `Wind noise (microphone)`) to suppress wind-induced false noise alerts while keeping cry detection 100% active. Includes a Baby Unit **Wind Filter** pill for its breathing sound ring.
- **Reliable Local Discovery** — Combines **mDNS (`_hushlink._tcp.`)** with a lightweight local **UDP probe/responder** (port `54322`) and unicast probing to the last-known IP, plus a **Rescan** button and **Connect Manually** fallback (`IP : Port : PIN`) for networks that block multicast.
- **Background Reliability & Calm Night UI** — Foreground services (`microphone` / `mediaPlayback`) with `WakeLock`, low-latency `WifiLock`, `MulticastLock`, bidirectional keepalives, graceful shutdown (`TYPE_GOODBYE` so intentionally turning off the Baby Unit never triggers a false alarm), looping `USAGE_ALARM` disconnect alarm with non-re-ringing silence, Android 16/17 **Live Update** ongoing notifications, edge-to-edge **Nursery Night** Material 3 theme, and **Dim Screen** mode on the Baby Unit.
- **Smartwatch Mirroring** — Alerts use standard Android `IMPORTANCE_HIGH` notification channels (`hushlink_cry_alerts`, `hushlink_connection_lost`) so paired smartwatches mirror them automatically.

---

## How It Works

1. **Discovery** — The Baby Unit opens a TCP server (default port `54321`, ephemeral fallback if busy), advertises `_hushlink._tcp.` via `NsdManager`, and responds to local UDP discovery probes on port `54322`.
2. **Handshake & Encryption** — The Parent Unit and Baby Unit exchange fresh ephemeral ECDH P-256 public keys and 16-byte random nonces, bind the shared secret to the 4-digit PIN via HKDF-SHA256, verify mutual HMAC-SHA256 proofs, and switch to bidirectional AES-256-GCM framing:
   - `0x01` / `0x02`: Mutual PIN proof & auth response (`OK` / `Rejected` / `Rate Limited`)
   - `0x03`: Encrypted 16 kHz mono 16-bit signed LE PCM audio (~100 ms / 3,200 bytes)
   - `0x04`: Encrypted bidirectional heartbeats (Baby→Parent every 1 s, Parent→Baby every 2 s)
   - `0x05`: Encrypted graceful goodbye (distinguishes intentional Turn Off from Wi-Fi loss)
   - `0x10`: Ephemeral ECDH key exchange hello
3. **Decoupled Audio & ML** — Audio capture (`AudioRecord`) and playback (`AudioTrack`) are decoupled from TCP sockets via bounded `DROP_OLDEST` channels so brief Wi-Fi hiccups never stall audio I/O or trigger false reconnect loops.

---

## Quick Start

1. Install the Hushlink APK on **two Android phones** (Android 10 / API 29 or newer).
   - For most modern phones, use `app-arm64-v8a-debug.apk` (smaller).
   - Use `app-universal-debug.apk` if unsure about device architecture.
2. Put both phones on the **same Wi-Fi network** (or turn on a personal hotspot on one phone and connect the other to it — no internet required).
3. On both phones, grant **Microphone** & **Notifications** permissions and allow the **Battery Optimization exemption** from the Home screen. On Android 16+, tap **Enable Live Updates** to allow the status-bar monitoring chip.
4. On **Phone 1**, tap **Baby Unit** → **Start Monitoring** and note the **4-digit PIN**.
5. On **Phone 2**, tap **Parent Unit**, select Phone 1 under **Nearby Baby Units** (or expand **Connect Manually**), and enter the **4-digit PIN**.

---

## Building from Source

### Prerequisites
- **JDK 17+** (Android Studio's bundled JBR works cleanly)
- **Android SDK** with `platforms;android-36` and `build-tools;36.0.0`

### Commands
Run unit tests:
```bash
./gradlew testDebugUnitTest
```

Build debug APKs (with ABI splits):
```bash
./gradlew assembleDebug
```

Generated APKs appear in `app/build/outputs/apk/debug/`:
- `app-arm64-v8a-debug.apk` *(recommended for modern Android phones)*
- `app-armeabi-v7a-debug.apk` *(older 32-bit ARM phones)*
- `app-x86_64-debug.apk` *(emulators / x86_64 devices)*
- `app-universal-debug.apk` *(all ABIs bundled)*

> On Windows PowerShell, use `.\gradlew.bat` and ensure `JAVA_HOME` and `ANDROID_HOME` are set.

---

## Safety Disclaimer

**Hushlink is not a medical device and is not intended to diagnose, treat, cure, or prevent any condition.** Audio monitoring depends on device hardware, OS power management, Wi-Fi stability, and ambient noise. Always use Hushlink only as a convenience aid — it is **not a substitute for direct, responsible adult supervision**.

---

## Third-Party Notices

- **MediaPipe Tasks Audio & YAMNet (`app/src/main/assets/yamnet.tflite`)** — Google LLC, licensed under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
- **AndroidX, Jetpack Compose & Material 3** — Google LLC, licensed under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
- **Kotlin & Kotlin Coroutines** — JetBrains s.r.o., licensed under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).

---

## License

Hushlink is free software licensed under the **GNU General Public License v3.0 (GPL-3.0)**. See [LICENSE](LICENSE) for the full text.
