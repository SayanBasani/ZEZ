# Testing Guide

All commands below use Windows PowerShell syntax and verified test files in this repository.

---

## 1. Backend Tests (`Zez-Backend`)

### Offline / Non-DB Unit & Security Suites
Run without touching live Neon DB:
```powershell
cd "D:\Call Log Mannager\Zez-Backend"
node --test tests/phase12_security.test.js
node --test games/triangle-chain/tests/*.test.js
node --test games/snakes-and-ladders/tests/*.test.js
node --test tests/phase20_infrastructure.test.js
```

### Live Neon DB Integration & Security Suites (Run Sequentially)
Requires `Zez-Backend/.env` with `DATABASE_URL` configured. Run sequentially so shared DB integration fixtures do not collide:
```powershell
cd "D:\Call Log Mannager\Zez-Backend"
node tests/phase13_security_and_cors.test.js
node tests/phase14_call_and_ws_security.test.js
node tests/phase13_db_integration.test.js
node tests/phase15_pentest_suite.test.js
node tests/phase16_game_lifecycle.test.js
node tests/phase19_security_audit.test.js
node tests/phase21_ota_compatibility.test.js
node tests/phase22_devices_and_e2e.test.js
```

### Type Checking & Syntax Validation
```powershell
cd "D:\Call Log Mannager\Zez-Backend"
npm run type-check
node -c src/server.js
```

---

## 2. Android Unit Tests & Build Verification

### `QuackyAndroid` (`com.zez.app`)
```powershell
cd "D:\Call Log Mannager\QuackyAndroid"
.\gradlew.bat assembleDebug testDebugUnitTest --no-daemon
```

### `Zez` (`com.zez.manager`)
```powershell
cd "D:\Call Log Mannager\Zez"
.\gradlew.bat assembleDebug testDebugUnitTest --no-daemon
```

---

## 3. Two-Phone Physical Verification (`NOT TESTED`)

Real-device audio/video calling (`CallActivity`, `IncomingCallActivity`, lock-screen notifications, `RECORD_AUDIO` / `CAMERA` permissions, speaker/earpiece switching, Wi-Fi <-> cellular handoff) and live in-app OTA APK installation require two physical Android phones and remain **`NOT TESTED`**. See [archive/RELEASE_EXECUTION_CHECKLIST.md](archive/RELEASE_EXECUTION_CHECKLIST.md) for the 8-point physical-device test sheet.
