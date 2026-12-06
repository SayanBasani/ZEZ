# Project Overview

This repository contains the complete **Quacky / Zez** ecosystem: two native Java Android applications and a shared Node.js / Express 5 backend with Neon PostgreSQL, Backblaze B2 object storage, WebSocket signaling, and an Admin Web Portal.

---

## Applications & Modules

### 1. `QuackyAndroid` (`com.zez.app`)
- **Current Published Release:** `1.0.75` (`versionCode 76`)
- **Stack:** Java 17, Android Gradle Plugin, `minSdk 26`, `compileSdk 34`, `targetSdk 34`, Gradle `9.6.0`
- **Capabilities:**
  - Encrypted 1-on-1 chat (Normal & Secret modes), reactions, replies, media sharing
  - In-app VoIP voice and video calls (`CallActivity`, `IncomingCallActivity`, `/ws/call`)
  - Background call-log synchronization (`WorkManager` + `CallLogObserver`)
  - Alarms (`AlarmHelper`, `AlarmRingingService`, `AlarmFiringActivity`)
  - Gallery & Recycle Bin (`ImageViewerActivity`, `ImageEditActivity`, `ManageStorageActivity`)
  - YMusic player (`MusicActivity`, `MusicPlayerService`)
  - In-chat multiplayer mini-games (Tic Tac Toe, Snakes & Ladders)
  - Themes, hardware telemetry graphs, and in-app OTA updater (`AppUpdateHelper`)

### 2. `Zez` (`com.zez.manager`)
- **Current Published Release:** `1.0.15` (`versionCode 16`)
- **Stack:** Java 17, `minSdk 26`, `compileSdk 34`, `targetSdk 34`, Gradle `9.6.0`
- **Capabilities:**
  - Companion Android client sharing the `Zez-Backend` API, media storage, OTA update pipeline (`appId=zez`), and failover routing (`BackendFailoverManager`).
  - Design specifications for companion modules are preserved in [Companion-App-Spec/README.md](../Companion-App-Spec/README.md).

### 3. `Zez-Backend`
- **Stack:** Node.js `>=20`, Express `5.1.0`, PostgreSQL (`pg` + `@neondatabase/serverless`), Backblaze B2 (`@aws-sdk/client-s3`), TypeScript `allowJs` checking
- **Capabilities:**
  - REST APIs (`/api/devices`, `/api/calls`, `/api/chat`, `/api/call`, `/api/storage`, `/api/app`, `/api/music`, `/api/admin`, `/api/games/*`)
  - Stateful WebSocket call/notification relay (`callRelayWs.js` for `/ws/call` & `/ws/notify`)
  - Admin Web Portal (`/admin`)
  - Isolated per-app OTA release management (`appId=quacky` and `appId=zez`)

---

## Further Reading

- Full API, 20-table DB schema & historical architecture reference: [PROJECT_DOCUMENTATION.md](../PROJECT_DOCUMENTATION.md)
- Companion App Design Specs: [Companion-App-Spec/README.md](../Companion-App-Spec/README.md)
- Permanent Signing & Release Manual: [ANDROID_SIGNING_AND_RELEASE_GUIDE.md](ANDROID_SIGNING_AND_RELEASE_GUIDE.md)
