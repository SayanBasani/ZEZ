# Backend Guide (`Zez-Backend`)

`Zez-Backend` is an Express 5 (`^5.1.0`) Node.js (`>=20`) API server providing device registration, encrypted chat & call-log synchronization, Backblaze B2 media storage, WebSocket call/notification relays, an Admin Web Portal, and OTA APK release distribution.

---

## Key Entry Points & Files

| Path | Role |
|---|---|
| `Zez-Backend/src/server.js` | Main Express server entry point, middleware, REST routes, HTTP/WS server |
| `Zez-Backend/src/worker.js` | Cloudflare Worker entry point (`wrangler.toml`) |
| `Zez-Backend/src/db.js` | PostgreSQL pool & schema initialization |
| `Zez-Backend/src/crypto.js` | AES-256-GCM & `@noble/ciphers` encryption helpers |
| `Zez-Backend/src/routes/appRelease.js` | OTA endpoints (`/api/app/latest`, `/api/app/rollback`, `/api/app/download/:id`, admin release routes) |
| `Zez-Backend/src/services/b2StorageService.js` | Backblaze B2 S3-compatible upload/download client |
| `Zez-Backend/scripts/publish_release.js` | Canonical CLI OTA publisher (`--app quacky` / `--app zez`) |
| `Zez-Backend/package.json` | Scripts: `start`, `dev`, `type-check`, `build` |

---

## Environment Variables (`Zez-Backend/.env`)

See `Zez-Backend/.env.example` for the exact template (never commit `.env`):
- **Server:** `PORT=3000`, `HOST=0.0.0.0`, `NODE_ENV=development|production`
- **Database:** `DATABASE_URL` (PostgreSQL / Neon connection string)
- **Crypto:** `ENCRYPTION_KEY`, `PORTABLE_ENCRYPTION_KEY`
- **Admin Auth:** `ADMIN_USERNAME`, `ADMIN_PASSWORD`, `ADMIN_API_PASSWORD`, `ADMIN_SESSION_SECRET`
- **CORS / WS Origins:** `CORS_ALLOWED_ORIGINS`
- **Backblaze B2:** `B2_KEY_ID`, `B2_APPLICATION_KEY`, `B2_KEY_NAME`, `B2_BUCKET_NAME`, `B2_BUCKET_ID`, `B2_ENDPOINT`

---

## OTA Release System (`appId` Isolation)

- `quacky` maps strictly to `com.zez.app`.
- `zez` maps strictly to `com.zez.manager`.
- `publish_release.js` reads `versionName` and `versionCode` from `<Project>/app/build.gradle`, stages a local copy under `Zez-Backend/src/public/downloads/`, uploads to Backblaze B2, deactivates prior `is_active = TRUE` rows for that `app_id`, and inserts a `published` row into `public.app_releases` with the SHA-256 checksum and file size.
- `publish_release.js` has **no `--dry-run` flag** — only run it after release APKs are built and verified.

For the full 20-table schema and REST endpoint reference, see [PROJECT_DOCUMENTATION.md](../PROJECT_DOCUMENTATION.md).
