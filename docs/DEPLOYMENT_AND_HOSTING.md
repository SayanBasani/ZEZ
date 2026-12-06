# Deployment and Hosting

This document summarizes the current hosting configuration and known operational status without altering any production deployment.

---

## Current Architecture

1. **Node.js / Express + WebSocket Backend (Render):**
   - Configured in `Zez-Backend/render.yaml` (`name: zez-backend`, `runtime: node`, `plan: starter`, `region: singapore`, `healthCheckPath: /ready`, `autoDeploy: false`).
   - Android clients (`BackendFailoverManager.java` in both `QuackyAndroid` and `Zez`) list three Render candidate hosts:
     - `https://zez-chat-backend0-1.onrender.com`
     - `https://zez-chat-backend.onrender.com`
     - `https://zez-chat-backend-87vv.onrender.com`
2. **Cloudflare Worker (`Zez-Backend/wrangler.toml`):**
   - Listed first in `BackendFailoverManager.java`: `https://zez-backend.sayanbasani1.workers.dev`.
   - `getWebSocketCandidateUrls` skips `.workers.dev` and rotates across the Render URLs for `/ws/call` and `/ws/notify`.
3. **Database & Object Storage:**
   - **Neon PostgreSQL** (`DATABASE_URL`)
   - **Backblaze B2** (`B2_*` S3-compatible bucket for media and release APKs)

---

## Observed Current Operational Status (2026-12-06)

- **Render Hosts (OTA & REST):** All three Render URLs returned HTTP 200 with the newly published `quacky` `1.0.75` (`76`) and `zez` `1.0.15` (`16`) metadata, and Backblaze B2 APK downloads passed SHA-256 verification.
- **Cloudflare Worker (`zez-backend.sayanbasani1.workers.dev`):** Returned `500 {"success":false,"error":"Backend initialization failed."}` on `/api/app/latest`; Android `BackendFailoverManager` automatically fails over to Render.
- **WebSocket Primary Host (`UNRESOLVED`):** `callRelayWs.js` stores `callRooms` and `notifySubscribers` in process memory. Repository files do not establish which single Render URL is the intended always-on primary WebSocket host; owner confirmation is still pending.
- **Physical Two-Device Calling/Media:** `NOT TESTED` on physical hardware.
