# PHASE 18 — IMPLEMENTATION & VERIFICATION CHECKLIST

1. **Repository & Deployment Configuration Audit**
   - [ ] Inspect `render.yaml`, `vercel.json`, `wrangler.toml`, `package.json`, and `BackendFailoverManager.java`.
   - [ ] Identify current backend endpoints, WebSocket relay, background cleanup, and Neon DB config.
2. **Multi-Platform Hosting Evaluation (Verified Against Official Docs)**
   - [ ] Evaluate Render, Vercel, Cloudflare Workers, Cloudflare Durable Objects, and Fly.io / Railway.
   - [ ] Compare free-tier limits, sleep/cold starts, WebSockets, stateful rooms, background jobs, and pricing.
3. **Architecture Recommendation**
   - [ ] Design Architecture A (Single-Platform) and Architecture B (Hybrid).
   - [ ] Select recommended architecture and document deployment checklist (no automatic deploy).
4. **Complete Two-Device E2E Testing (`emulator-5556` & `emulator-5554`)**
   - [ ] Keep both emulators independently authenticated against local Node.js backend + live Neon DB.
   - [ ] A. Chat: bidirectional messaging, ordering, delivery/read states, background/foreground.
   - [ ] B. Voice/Video Calls: outgoing, incoming, accept, end, reject, WebSocket `/ws/call`.
   - [ ] C. Multiplayer Games: Triangle Chain (and Snakes & Ladders / Tic-Tac-Toe) invite, join, turn sync, finish, cleanup.
5. **Regression & Deliverable**
   - [ ] Run all 33 backend regression tests sequentially + `QuackyAndroid` & `Zez` Debug/Unit/Guard checks.
   - [ ] Deliver `PHASE18_FINAL_REPORT.md` and update Graphify.
