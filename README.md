<p align="center">
  <img src="store_assets/cloverpad_feature_graphic_1024x500.png" alt="CloverPad — Backlit TV Remote for LG webOS & Android TV" width="100%" />
</p>

<h1 align="center">CloverPad</h1>

<p align="center">
  <strong>A modern, privacy-first backlit Wi-Fi TV remote for LG webOS and Android TV / Google TV — built with Kotlin &amp; Jetpack Compose.</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.x-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Android-API%2028%2B-3DDC84?logo=android&logoColor=white" alt="Min SDK 28" />
  <img src="https://img.shields.io/badge/Network-100%25%20Local%20Wi--Fi-10B981" alt="Local Wi-Fi Only" />
  <img src="https://img.shields.io/badge/Release%20AAB-3.7%20MB%20(R8)-F59E0B" alt="Release AAB Size" />
</p>

---

## Overview

**CloverPad** (`com.fourleaftime.cloverpad`) turns an Android phone into a fast, customizable backlit remote control for **LG webOS** and **Android TV / Google TV** devices over local Wi-Fi — with **zero ads, zero analytics, zero cloud servers, and zero location permissions**.

Built from scratch in **Kotlin** and **Jetpack Compose**, CloverPad implements both TV protocols natively in-app, including remote-free on-screen PIN pairing so users can pair even if they lost their physical TV remote.

---

## Key Features

- **Dual-Platform TV Support:** Seamlessly discovers, pairs with, and controls both **LG webOS** (`wss://:3001`) and **Android TV / Google TV** (Remote Protocol v2 over mutual TLS on ports `6467` / `6466`).
- **Zero-Location Local Discovery:** Runs **Android NSD/mDNS** (`_androidtvremote2._tcp.`), **SSDP multicast**, and a **parallel LAN TCP subnet scan** concurrently without requiring `ACCESS_FINE_LOCATION` or Wi-Fi passwords.
- **Remote-Free PIN Pairing:**
  - **LG webOS:** Requests an **8-digit on-screen PIN** (`ssap://pairing/setPin`) with automatic fallback to `PROMPT` approval on older LG models.
  - **Android TV:** Implements the **6-character hexadecimal Polo pairing handshake** over TLS with an `AndroidKeyStore` RSA-2048 client certificate.
- **3 Navigation Modes:**
  - **Backlit D-Pad** with customizable primary & OK accent glow.
  - **Gesture Touchpad** (swipe to navigate, tap for OK) with live touch feedback and gesture isolation from outer scrolling.
  - **Magic Cursor** (LG webOS pointer WebSocket) with adjustable cursor sensitivity and a dedicated vertical scroll strip.
- **Auto Holiday & Custom Backlit Themes:** Automatically switches between 8 seasonal holiday colorways (Christmas, New Year's, Valentine's, St. Patrick's, Spring, July 4th, Halloween, Thanksgiving) plus 5 classic glow themes with adjustable brightness.
- **In-App TV Apps Launcher & Customizable Quick Shortcuts:** Fetches installed LG TV apps (including brand colors) or Android TV deep-link shortcuts, displays custom vector/Canvas app icons, and lets users customize two quick-launch buttons during onboarding or via long-press/Settings.
- **Tactile & Audio Feedback:** Uses `VibrationEffect` presets (`EFFECT_HEAVY_CLICK`, `EFFECT_CLICK`, `EFFECT_TICK`) paired with ringer-aware click sounds (`AudioManager.RINGER_MODE_NORMAL`) with independent toggles in Settings.
- **Interactive Onboarding & In-App Support:** 4-step first-launch walkthrough that pauses and auto-resumes across TV scanning, PIN pairing, and quick-action customization, plus a built-in troubleshooting & support dialog.

---

## Engineering & Security Highlights

| Area | Implementation |
| :--- | :--- |
| **Android TV Remote v2** | Custom zero-dependency length-delimited **Protobuf wire codec**, Polo **SHA-256 cryptographic PIN verification**, background ping/pong keep-alive reader, and hardware-backed **`AndroidKeyStore` RSA-2048** mutual TLS client certificate ([AndroidTvRemoteTransport.kt](app/src/main/java/com/example/universalremote/AndroidTvRemoteTransport.kt)). |
| **LG webOS SSAP & Pointer** | Async request/response correlation (`ConcurrentHashMap` + `CompletableDeferred`), `Mutex`-guarded WebSocket & pointer socket lifecycles, IME keyboard input, app/input queries, and PIN pairing ([WifiRemoteTransport.kt](app/src/main/java/com/example/universalremote/WifiRemoteTransport.kt)). |
| **TLS & LAN Hardening** | **Trust-On-First-Use (TOFU)** SHA-256 certificate pinning per TV IP, strict **RFC-1918 private-LAN** IP validation, pointer-socket URI host validation (SSRF protection), `usesCleartextTraffic="false"`, and exclusion of pairing keys from Android cloud backup & device transfer ([backup_rules.xml](app/src/main/res/xml/backup_rules.xml), [data_extraction_rules.xml](app/src/main/res/xml/data_extraction_rules.xml)). |
| **Compose UI & Gestures** | Custom `Canvas` vector icons, `awaitEachGesture` touch/cursor tracking that cleanly prevents outer `verticalScroll` conflicts, adaptive launcher icon + Material You monochrome vector, and R8 release optimization shrinking the `.aab` to **~3.7 MB**. |

---

## Tech Stack

- **Language:** Kotlin
- **UI:** Jetpack Compose, Material 3, Material Icons Extended, Custom Compose `Canvas`
- **Async & Concurrency:** Kotlin Coroutines (`Dispatchers.IO`, `Mutex`, `CompletableDeferred`, `withTimeout`)
- **Networking & Security:** OkHttp 4 (WebSockets), `javax.net.ssl` Mutual TLS, `AndroidKeyStore`, Android `NsdManager` (mDNS), `MulticastSocket` (SSDP), `ConnectivityManager.getLinkProperties`
- **Build:** Gradle (Kotlin DSL), AGP, R8 Release Optimization

---

## Project Structure

```text
app/src/main/java/com/example/universalremote/
├── MainActivity.kt               # Edge-to-edge Compose host & Android 16+ local network permission
├── RemoteTransport.kt            # Transport abstraction & RemoteCommand enum
├── WifiRemoteTransport.kt        # LG webOS SSAP WebSocket, pointer socket, PIN pairing, TOFU TLS
├── AndroidTvRemoteTransport.kt   # Android TV Remote v2 Protobuf codec, Polo PIN pairing, mTLS
├── NetworkScanner.kt             # Parallel mDNS (NSD), SSDP multicast, and LAN TCP TV discovery
├── RemoteScreen.kt               # Backlit UI, D-Pad/Touch/Cursor, Apps/Inputs, Holiday themes, Tutorial
└── ui/theme/                     # Material 3 dark theme configuration

store_assets/
├── cloverpad_play_store_icon_512.png
├── cloverpad_feature_graphic_1024x500.png
├── privacy_policy.html
└── play_store_listing.md
```

---

## Getting Started

1. Clone the repository:
   ```bash
   git clone https://github.com/Jmedina192/CloverPad.git
   ```
2. Open the project in **Android Studio** (JDK 11+, Android SDK 35+).
3. Build and run on a physical Android device connected to the same Wi-Fi network as your LG webOS or Android TV:
   ```bash
   ./gradlew :app:assembleDebug
   ```
4. To build an optimized release App Bundle:
   ```bash
   ./gradlew :app:bundleRelease
   ```

---

## Contact

**FourLeafTime** — [Fourleaftime@gmail.com](mailto:Fourleaftime@gmail.com)
