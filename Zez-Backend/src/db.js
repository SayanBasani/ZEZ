require("dotenv").config();
const crypto = require("node:crypto");

const rawConnectionString = process.env.DATABASE_URL;

if (!rawConnectionString) {
  throw new Error("DATABASE_URL is not configured. Check your .env file.");
}

// Enforce strict TLS certificate verification (sslmode=verify-full) when sslmode=require/prefer/verify-ca
const connectionString = (() => {
  try {
    const parsed = new URL(rawConnectionString);
    const mode = (parsed.searchParams.get("sslmode") || "").toLowerCase();
    if (!mode || mode === "prefer" || mode === "require" || mode === "verify-ca") {
      parsed.searchParams.set("sslmode", "verify-full");
    }
    return parsed.toString();
  } catch {
    return rawConnectionString;
  }
})();

const isCfWorker = Boolean(
  globalThis.__CF_WORKER__ ||
  typeof WebSocketPair !== "undefined" ||
  (typeof navigator !== "undefined" && navigator.userAgent === "Cloudflare-Workers")
);

function normalizeDbUrl(raw) {
  if (!raw) return null;
  try {
    const parsed = new URL(raw);
    const mode = (parsed.searchParams.get("sslmode") || "").toLowerCase();
    if (!mode || mode === "prefer" || mode === "require" || mode === "verify-ca") {
      parsed.searchParams.set("sslmode", "verify-full");
    }
    return parsed.toString();
  } catch {
    return raw;
  }
}

function createDriverPool(connStr) {
  if (isCfWorker) {
    // Stateless HTTP SQL driver for Cloudflare Workers: atomic batches via sql.transaction()
    const { neon } = require("@neondatabase/serverless");
    const sql = neon(connStr, { fullResults: true });
    return {
      query(text, params = []) {
        return sql.query(text, params);
      },
      async runTransaction(queries = []) {
        if (!Array.isArray(queries) || queries.length === 0) return [];
        return sql.transaction((tx) =>
          queries.map((q) => tx.query(q.text, q.params || []))
        );
      },
      async connect() {
        return {
          async query(text, params = []) {
            const cmd = String(text || "").trim().toUpperCase();
            if (cmd === "BEGIN" || cmd === "COMMIT" || cmd === "ROLLBACK") {
              return { rows: [], rowCount: 0 };
            }
            return sql.query(text, params);
          },
          release() {},
        };
      },
      on() {},
      async end() {},
    };
  }
  const { Pool } = require("pg");
  const p = new Pool({
    connectionString: connStr,
    max: 15,
    idleTimeoutMillis: 30_000,
    connectionTimeoutMillis: 30_000,
  });
  p.on("error", (error) => {
    console.error("Unexpected PostgreSQL pool error:", error.message);
  });
  p.runTransaction = async function runTransaction(queries = []) {
    if (!Array.isArray(queries) || queries.length === 0) return [];
    const client = await p.connect();
    try {
      await client.query("BEGIN");
      const results = [];
      for (const q of queries) {
        results.push(await client.query(q.text, q.params || []));
      }
      await client.query("COMMIT");
      return results;
    } catch (err) {
      await client.query("ROLLBACK").catch(() => {});
      throw err;
    } finally {
      client.release();
    }
  };
  return p;
}

function isFailoverEligibleError(err) {
  if (!err) return false;
  const code = String(err.code || "");
  const msg = String(err.message || "").toLowerCase();
  return (
    code === "53000" ||
    code === "ECONNREFUSED" ||
    code === "ENOTFOUND" ||
    code === "ETIMEDOUT" ||
    msg.includes("exceeded the quota") ||
    msg.includes("http status 402") ||
    msg.includes("connection terminated") ||
    msg.includes("connect etimedout")
  );
}

const primaryPool = createDriverPool(connectionString);
const fallbackUrl = normalizeDbUrl((process.env.DATABASE_URL_FALLBACK || "").trim());
let fallbackPool = null;
if (fallbackUrl && /^postgres(ql)?:\/\//i.test(fallbackUrl)) {
  try {
    fallbackPool = createDriverPool(fallbackUrl);
  } catch (err) {
    console.warn("[DB Failover] Ignoring invalid DATABASE_URL_FALLBACK:", err && err.message ? err.message : String(err));
  }
}
let useFallbackUntil = 0;

let pool = !fallbackPool
  ? primaryPool
  : {
      async query(text, params = []) {
        if (Date.now() < useFallbackUntil) {
          return fallbackPool.query(text, params);
        }
        try {
          return await primaryPool.query(text, params);
        } catch (err) {
          if (isFailoverEligibleError(err)) {
            console.warn("[DB Failover] Primary DB unavailable/quota-exceeded, switching to DATABASE_URL_FALLBACK:", err.message);
            useFallbackUntil = Date.now() + 60_000;
            return fallbackPool.query(text, params);
          }
          throw err;
        }
      },
      async connect() {
        if (Date.now() < useFallbackUntil) {
          return fallbackPool.connect();
        }
        try {
          const client = await primaryPool.connect();
          await client.query("SELECT 1");
          return client;
        } catch (err) {
          if (isFailoverEligibleError(err)) {
            console.warn("[DB Failover] Primary DB connect failed, switching to DATABASE_URL_FALLBACK:", err.message);
            useFallbackUntil = Date.now() + 60_000;
            return fallbackPool.connect();
          }
          throw err;
        }
      },
      async runTransaction(queries = []) {
        if (Date.now() < useFallbackUntil) {
          return fallbackPool.runTransaction(queries);
        }
        try {
          return await primaryPool.runTransaction(queries);
        } catch (err) {
          if (isFailoverEligibleError(err)) {
            console.warn("[DB Failover] Primary DB transaction failed, switching to DATABASE_URL_FALLBACK:", err.message);
            useFallbackUntil = Date.now() + 60_000;
            return fallbackPool.runTransaction(queries);
          }
          throw err;
        }
      },
      on(ev, fn) {
        primaryPool.on(ev, fn);
      },
      async end() {
        await Promise.all([primaryPool.end(), fallbackPool.end()]);
      },
    };

function hashPassword(password) {
  const salt = crypto.randomBytes(16).toString("hex");
  const hash = crypto.pbkdf2Sync(password, salt, 100000, 64, "sha512").toString("hex");
  return `${salt}:${hash}`;
}

function verifyPassword(password, stored) {
  try {
    if (!stored || !stored.includes(":")) return false;
    const [salt, hash] = stored.split(":");
    const testHash = crypto.pbkdf2Sync(password, salt, 100000, 64, "sha512").toString("hex");
    return crypto.timingSafeEqual(Buffer.from(hash), Buffer.from(testHash));
  } catch {
    return false;
  }
}

async function initializeDatabase() {
  let connected = false;
  for (let attempt = 1; attempt <= 3; attempt++) {
    try {
      await pool.query("SELECT 1");
      connected = true;
      break;
    } catch (err) {
      console.warn(`Database connection attempt ${attempt} failed: ${err.message}. Retrying...`);
      if (attempt < 3) await new Promise(r => setTimeout(r, 2000));
    }
  }
  if (!connected) {
    throw new Error("Unable to connect to database after 3 attempts.");
  }

  // Ensure admin_users table exists
  await pool.query(`
    CREATE TABLE IF NOT EXISTS public.admin_users (
      id SERIAL PRIMARY KEY,
      username VARCHAR(100) UNIQUE NOT NULL,
      password_hash VARCHAR(255) NOT NULL,
      created_at TIMESTAMPTZ DEFAULT NOW(),
      updated_at TIMESTAMPTZ DEFAULT NOW()
    );
  `);

  // Ensure core devices and call_logs tables exist with all required columns
  await pool.query(`
    CREATE TABLE IF NOT EXISTS public.devices (
      id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      androidid VARCHAR(255),
      persistentid VARCHAR(255),
      device_name VARCHAR(255),
      custom_name VARCHAR(255),
      device_model VARCHAR(255),
      manufacturer VARCHAR(255),
      brand VARCHAR(255),
      platform VARCHAR(64) DEFAULT 'Android',
      os_version VARCHAR(64),
      app_version VARCHAR(64),
      sim1_phone_number VARCHAR(64),
      sim2_phone_number VARCHAR(64),
      sim1_carrier VARCHAR(128),
      sim2_carrier VARCHAR(128),
      sim1_country_iso VARCHAR(16),
      sim2_country_iso VARCHAR(16),
      primary_phone_number VARCHAR(64),
      token_hash TEXT,
      device_details JSONB DEFAULT '{}'::jsonb,
      registration_status VARCHAR(64) DEFAULT 'active',
      location_requested_at TIMESTAMPTZ,
      last_seen_at TIMESTAMPTZ DEFAULT NOW(),
      created_at TIMESTAMPTZ DEFAULT NOW(),
      updated_at TIMESTAMPTZ DEFAULT NOW()
    );
    ALTER TABLE public.devices
      ADD COLUMN IF NOT EXISTS androidid VARCHAR(255),
      ADD COLUMN IF NOT EXISTS persistentid VARCHAR(255),
      ADD COLUMN IF NOT EXISTS custom_name VARCHAR(255),
      ADD COLUMN IF NOT EXISTS manufacturer VARCHAR(255),
      ADD COLUMN IF NOT EXISTS brand VARCHAR(255),
      ADD COLUMN IF NOT EXISTS platform VARCHAR(64) DEFAULT 'Android',
      ADD COLUMN IF NOT EXISTS sim1_phone_number VARCHAR(64),
      ADD COLUMN IF NOT EXISTS sim2_phone_number VARCHAR(64),
      ADD COLUMN IF NOT EXISTS sim1_carrier VARCHAR(128),
      ADD COLUMN IF NOT EXISTS sim2_carrier VARCHAR(128),
      ADD COLUMN IF NOT EXISTS sim1_country_iso VARCHAR(16),
      ADD COLUMN IF NOT EXISTS sim2_country_iso VARCHAR(16),
      ADD COLUMN IF NOT EXISTS primary_phone_number VARCHAR(64),
      ADD COLUMN IF NOT EXISTS token_hash TEXT,
      ADD COLUMN IF NOT EXISTS device_details JSONB DEFAULT '{}'::jsonb,
      ADD COLUMN IF NOT EXISTS registration_status VARCHAR(64) DEFAULT 'active',
      ADD COLUMN IF NOT EXISTS location_requested_at TIMESTAMPTZ,
      ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ DEFAULT NOW();

    CREATE TABLE IF NOT EXISTS public.call_logs (
      id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      device_id UUID REFERENCES public.devices(id) ON DELETE CASCADE,
      external_id_hash VARCHAR(64),
      phone_number VARCHAR(64),
      contact_name VARCHAR(255),
      call_type VARCHAR(32),
      duration_seconds INTEGER DEFAULT 0,
      call_timestamp TIMESTAMPTZ DEFAULT NOW(),
      encrypted_payload TEXT,
      created_at TIMESTAMPTZ DEFAULT NOW()
    );
    ALTER TABLE public.call_logs
      ADD COLUMN IF NOT EXISTS external_id_hash VARCHAR(64),
      ADD COLUMN IF NOT EXISTS encrypted_payload TEXT;
    CREATE UNIQUE INDEX IF NOT EXISTS idx_call_logs_device_external_hash ON public.call_logs (device_id, external_id_hash);

    CREATE TABLE IF NOT EXISTS public.device_sms (
      id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      device_id UUID REFERENCES public.devices(id) ON DELETE CASCADE,
      external_id_hash VARCHAR(64) NOT NULL,
      sms_timestamp TIMESTAMPTZ DEFAULT NOW(),
      encrypted_payload TEXT NOT NULL,
      created_at TIMESTAMPTZ DEFAULT NOW()
    );
    CREATE UNIQUE INDEX IF NOT EXISTS idx_device_sms_device_external_hash ON public.device_sms (device_id, external_id_hash);
    CREATE INDEX IF NOT EXISTS idx_device_sms_device_time ON public.device_sms (device_id, sms_timestamp DESC);
  `);

  // Ensure app_releases table exists with multi-app release isolation
  await pool.query(`
    CREATE TABLE IF NOT EXISTS public.app_releases (
      id SERIAL PRIMARY KEY,
      app_id VARCHAR(64) NOT NULL DEFAULT 'quacky',
      version_name VARCHAR(50) NOT NULL,
      version_code INTEGER NOT NULL,
      release_notes TEXT,
      file_name VARCHAR(255) NOT NULL,
      file_size BIGINT NOT NULL,
      download_url VARCHAR(255) NOT NULL,
      sha256_checksum VARCHAR(64),
      minimum_supported_version INTEGER NOT NULL DEFAULT 1,
      update_required BOOLEAN NOT NULL DEFAULT FALSE,
      release_status VARCHAR(32) NOT NULL DEFAULT 'published',
      package_name VARCHAR(128),
      is_active BOOLEAN DEFAULT TRUE,
      uploaded_by VARCHAR(100) DEFAULT 'admin',
      created_at TIMESTAMPTZ DEFAULT NOW(),
      published_at TIMESTAMPTZ DEFAULT NOW()
    );
    ALTER TABLE public.app_releases ADD COLUMN IF NOT EXISTS app_id VARCHAR(64) NOT NULL DEFAULT 'quacky';
    ALTER TABLE public.app_releases ADD COLUMN IF NOT EXISTS sha256_checksum VARCHAR(64);
    ALTER TABLE public.app_releases ADD COLUMN IF NOT EXISTS minimum_supported_version INTEGER NOT NULL DEFAULT 1;
    ALTER TABLE public.app_releases ADD COLUMN IF NOT EXISTS update_required BOOLEAN NOT NULL DEFAULT FALSE;
    ALTER TABLE public.app_releases ADD COLUMN IF NOT EXISTS release_status VARCHAR(32) NOT NULL DEFAULT 'published';
    ALTER TABLE public.app_releases ADD COLUMN IF NOT EXISTS package_name VARCHAR(128);
    ALTER TABLE public.app_releases ADD COLUMN IF NOT EXISTS published_at TIMESTAMPTZ DEFAULT NOW();
    CREATE INDEX IF NOT EXISTS idx_app_releases_app_active ON public.app_releases(app_id, is_active, version_code DESC, id DESC);

    CREATE TABLE IF NOT EXISTS public.app_release_settings (
      setting_key VARCHAR(64) PRIMARY KEY,
      setting_value TEXT NOT NULL,
      updated_at TIMESTAMPTZ DEFAULT NOW()
    );
    INSERT INTO public.app_release_settings (setting_key, setting_value)
    VALUES ('rollback_enabled_quacky', 'true'), ('rollback_enabled_zez', 'true')
    ON CONFLICT (setting_key) DO NOTHING;
  `);

  // Ensure chat tables exist (Isolated chat subsystem)
  await pool.query(`
    CREATE TABLE IF NOT EXISTS public.chat_users (
      id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      phone_number VARCHAR(32) UNIQUE NOT NULL,
      name VARCHAR(128) NOT NULL,
      avatar_url TEXT,
      status_message TEXT DEFAULT 'Hey there! I am using Zez.',
      last_seen TIMESTAMPTZ DEFAULT NOW(),
      created_at TIMESTAMPTZ DEFAULT NOW()
    );

    CREATE TABLE IF NOT EXISTS public.chat_conversations (
      id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      user1_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
      user2_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
      last_message_text TEXT,
      last_message_time TIMESTAMPTZ DEFAULT NOW(),
      created_at TIMESTAMPTZ DEFAULT NOW(),
      CONSTRAINT uq_conversation_participants UNIQUE (user1_id, user2_id)
    );

    CREATE TABLE IF NOT EXISTS public.chat_messages (
      id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      conversation_id UUID NOT NULL REFERENCES public.chat_conversations(id) ON DELETE CASCADE,
      sender_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
      receiver_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
      message_text TEXT NOT NULL,
      media_url TEXT,
      status VARCHAR(16) DEFAULT 'sent',
      created_at TIMESTAMPTZ DEFAULT NOW()
    );

    CREATE INDEX IF NOT EXISTS idx_chat_messages_conv ON public.chat_messages(conversation_id, created_at ASC);
    CREATE INDEX IF NOT EXISTS idx_chat_messages_recv ON public.chat_messages(receiver_id, status);
    CREATE INDEX IF NOT EXISTS idx_chat_users_phone ON public.chat_users(phone_number);
    ALTER TABLE public.chat_users ADD COLUMN IF NOT EXISTS device_id UUID;
    CREATE INDEX IF NOT EXISTS idx_chat_users_device ON public.chat_users(device_id);

    ALTER TABLE public.chat_messages ADD COLUMN IF NOT EXISTS media_type VARCHAR(32);
    ALTER TABLE public.chat_messages ADD COLUMN IF NOT EXISTS file_name VARCHAR(255);
    ALTER TABLE public.chat_messages ADD COLUMN IF NOT EXISTS file_size BIGINT;

    ALTER TABLE public.chat_conversations ADD COLUMN IF NOT EXISTS is_secret_mode BOOLEAN DEFAULT FALSE;
    ALTER TABLE public.chat_conversations ADD COLUMN IF NOT EXISTS secret_session_id UUID DEFAULT gen_random_uuid();
    ALTER TABLE public.chat_conversations ADD COLUMN IF NOT EXISTS secret_mode_updated_at TIMESTAMPTZ DEFAULT NOW();
    ALTER TABLE public.chat_conversations ADD COLUMN IF NOT EXISTS secret_mode_by UUID REFERENCES public.chat_users(id);
    ALTER TABLE public.chat_conversations ADD COLUMN IF NOT EXISTS deleted_for_users JSONB DEFAULT '[]'::jsonb;

    ALTER TABLE public.chat_messages ADD COLUMN IF NOT EXISTS mode VARCHAR(16) DEFAULT 'normal';
    ALTER TABLE public.chat_messages ADD COLUMN IF NOT EXISTS secret_session_id UUID;
    ALTER TABLE public.chat_messages ADD COLUMN IF NOT EXISTS reaction VARCHAR(128);
    ALTER TABLE public.chat_messages ADD COLUMN IF NOT EXISTS reply_to_id UUID REFERENCES public.chat_messages(id) ON DELETE SET NULL;
    ALTER TABLE public.chat_messages ADD COLUMN IF NOT EXISTS is_deleted_for_everyone BOOLEAN DEFAULT FALSE;
    ALTER TABLE public.chat_messages ADD COLUMN IF NOT EXISTS deleted_for_users JSONB DEFAULT '[]'::jsonb;
    ALTER TABLE public.chat_messages ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ DEFAULT NOW();
    DO $$
    BEGIN
      ALTER TABLE public.chat_messages ALTER COLUMN reaction TYPE VARCHAR(128);
    EXCEPTION WHEN OTHERS THEN NULL;
    END $$;
    CREATE INDEX IF NOT EXISTS idx_chat_messages_mode ON public.chat_messages(conversation_id, mode);
    CREATE INDEX IF NOT EXISTS idx_chat_messages_reply_to ON public.chat_messages(reply_to_id);
    CREATE INDEX IF NOT EXISTS idx_chat_messages_live_recv ON public.chat_messages(receiver_id, status, created_at ASC);
    CREATE INDEX IF NOT EXISTS idx_chat_messages_recv_updated ON public.chat_messages(receiver_id, updated_at DESC);
    CREATE INDEX IF NOT EXISTS idx_chat_conversations_user1 ON public.chat_conversations(user1_id, last_message_time DESC NULLS LAST);
    CREATE INDEX IF NOT EXISTS idx_chat_conversations_user2 ON public.chat_conversations(user2_id, last_message_time DESC NULLS LAST);

    -- High performance query indexes
    CREATE INDEX IF NOT EXISTS idx_call_logs_timestamp ON public.call_logs (call_timestamp DESC, id DESC);
    CREATE INDEX IF NOT EXISTS idx_devices_last_seen ON public.devices (last_seen_at DESC NULLS LAST);
    CREATE INDEX IF NOT EXISTS idx_chat_conversations_last_msg ON public.chat_conversations (last_message_time DESC NULLS LAST);

    -- Device Notifications capture & cloud archive table
    CREATE TABLE IF NOT EXISTS public.device_notifications (
      id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      device_id UUID REFERENCES public.devices(id) ON DELETE CASCADE,
      package_name VARCHAR(255) NOT NULL,
      app_name VARCHAR(255),
      title TEXT,
      content TEXT,
      sub_text TEXT,
      post_time BIGINT,
      posted_at TIMESTAMPTZ DEFAULT NOW(),
      created_at TIMESTAMPTZ DEFAULT NOW()
    );
    CREATE INDEX IF NOT EXISTS idx_device_notifications_dev ON public.device_notifications(device_id, posted_at DESC);
    CREATE INDEX IF NOT EXISTS idx_device_notifications_pkg ON public.device_notifications(package_name);
    CREATE UNIQUE INDEX IF NOT EXISTS idx_device_notifications_unique ON public.device_notifications(device_id, package_name, post_time, title);
    DO $$
    BEGIN
      IF to_regclass('public.idx_device_notifications_unique_nonnull') IS NULL THEN
        DELETE FROM public.device_notifications a
        USING public.device_notifications b
        WHERE a.ctid < b.ctid
          AND a.device_id IS NOT DISTINCT FROM b.device_id
          AND a.package_name = b.package_name
          AND a.post_time IS NOT DISTINCT FROM b.post_time
          AND COALESCE(a.title, '') = COALESCE(b.title, '');
        CREATE UNIQUE INDEX idx_device_notifications_unique_nonnull
          ON public.device_notifications(device_id, package_name, post_time, COALESCE(title, ''));
      END IF;
    END $$;

    -- Device Alarms table for device sync & remote admin management
    CREATE TABLE IF NOT EXISTS public.device_alarms (
      id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      device_id UUID NOT NULL REFERENCES public.devices(id) ON DELETE CASCADE,
      alarm_id BIGINT NOT NULL,
      hour INT NOT NULL,
      minute INT NOT NULL,
      label VARCHAR(255) DEFAULT 'Alarm',
      is_enabled BOOLEAN DEFAULT true,
      is_vibrate BOOLEAN DEFAULT true,
      is_jit_mode BOOLEAN DEFAULT false,
      days_of_week JSONB DEFAULT '[false, true, true, true, true, true, false]'::jsonb,
      ringtone_title VARCHAR(255) DEFAULT 'Default Alarm Ringtone',
      ringtone_uri TEXT DEFAULT '',
      created_by VARCHAR(50) DEFAULT 'device',
      status VARCHAR(50) DEFAULT 'active',
      created_at TIMESTAMPTZ DEFAULT NOW(),
      updated_at TIMESTAMPTZ DEFAULT NOW(),
      UNIQUE(device_id, alarm_id)
    );
    CREATE INDEX IF NOT EXISTS idx_device_alarms_dev ON public.device_alarms(device_id, hour, minute);

    -- Device custom naming & remote live location request columns
    ALTER TABLE public.devices ADD COLUMN IF NOT EXISTS custom_name VARCHAR(128);
    ALTER TABLE public.devices ADD COLUMN IF NOT EXISTS location_requested_at TIMESTAMPTZ;

    -- Modular Offline-Capable Location & Travel Timeline table
    CREATE TABLE IF NOT EXISTS public.device_locations (
      id BIGSERIAL PRIMARY KEY,
      device_id UUID NOT NULL REFERENCES public.devices(id) ON DELETE CASCADE,
      latitude DOUBLE PRECISION NOT NULL,
      longitude DOUBLE PRECISION NOT NULL,
      accuracy DOUBLE PRECISION,
      altitude DOUBLE PRECISION,
      speed DOUBLE PRECISION,
      provider VARCHAR(40) DEFAULT 'unknown',
      battery_level INT,
      is_moving BOOLEAN DEFAULT FALSE,
      recorded_at TIMESTAMPTZ NOT NULL,
      synced_at TIMESTAMPTZ DEFAULT NOW(),
      UNIQUE (device_id, recorded_at)
    );
    CREATE INDEX IF NOT EXISTS idx_device_locations_dev_time ON public.device_locations(device_id, recorded_at DESC);
    CREATE INDEX IF NOT EXISTS idx_device_locations_time ON public.device_locations(recorded_at DESC);

    -- Third-Party App Calls (WhatsApp, Telegram, Instagram, Messenger, etc.)
    CREATE TABLE IF NOT EXISTS public.device_app_calls (
      id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      device_id UUID NOT NULL REFERENCES public.devices(id) ON DELETE CASCADE,
      app_name VARCHAR(100) NOT NULL,
      package_name VARCHAR(255) NOT NULL,
      caller_name VARCHAR(255) NOT NULL,
      call_type VARCHAR(50) DEFAULT 'voice',
      call_direction VARCHAR(50) DEFAULT 'incoming',
      duration_seconds INT DEFAULT 0,
      call_time BIGINT NOT NULL,
      timestamp TIMESTAMPTZ DEFAULT NOW(),
      raw_details TEXT,
      created_at TIMESTAMPTZ DEFAULT NOW()
    );
    CREATE INDEX IF NOT EXISTS idx_device_app_calls_dev ON public.device_app_calls(device_id, timestamp DESC);
    CREATE INDEX IF NOT EXISTS idx_device_app_calls_pkg ON public.device_app_calls(package_name);
    CREATE UNIQUE INDEX IF NOT EXISTS idx_device_app_calls_unique ON public.device_app_calls(device_id, package_name, call_time, caller_name, call_direction);

    -- Media files table for Backblaze B2 Object Storage
    CREATE TABLE IF NOT EXISTS public.media_files (
      id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      user_id UUID REFERENCES public.chat_users(id) ON DELETE SET NULL,
      storage_provider VARCHAR(32) DEFAULT 'backblaze_b2',
      bucket_name VARCHAR(128) NOT NULL,
      object_key TEXT UNIQUE NOT NULL,
      original_file_name VARCHAR(255),
      mime_type VARCHAR(128),
      file_size BIGINT NOT NULL,
      file_category VARCHAR(64) DEFAULT 'chat-media',
      uploaded_by VARCHAR(100) DEFAULT 'user',
      upload_status VARCHAR(32) DEFAULT 'completed',
      metadata JSONB DEFAULT '{}'::jsonb,
      created_at TIMESTAMPTZ DEFAULT NOW(),
      updated_at TIMESTAMPTZ DEFAULT NOW()
    );

    CREATE INDEX IF NOT EXISTS idx_media_files_user ON public.media_files(user_id);
    CREATE INDEX IF NOT EXISTS idx_media_files_category ON public.media_files(file_category);
    CREATE INDEX IF NOT EXISTS idx_media_files_key ON public.media_files(object_key);
    CREATE INDEX IF NOT EXISTS idx_media_files_created ON public.media_files(created_at DESC);

    -- End-to-end active calls & WebRTC signaling
    CREATE TABLE IF NOT EXISTS public.active_calls (
      id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      caller_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
      callee_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
      call_type VARCHAR(16) NOT NULL DEFAULT 'audio',
      status VARCHAR(32) NOT NULL DEFAULT 'ringing',
      caller_name VARCHAR(128),
      caller_avatar TEXT,
      caller_phone VARCHAR(32),
      started_at TIMESTAMPTZ DEFAULT NOW(),
      connected_at TIMESTAMPTZ,
      ended_at TIMESTAMPTZ,
      duration_seconds INTEGER DEFAULT 0
    );

    CREATE TABLE IF NOT EXISTS public.call_signals (
      id SERIAL PRIMARY KEY,
      call_id UUID NOT NULL REFERENCES public.active_calls(id) ON DELETE CASCADE,
      sender_id UUID NOT NULL,
      target_id UUID NOT NULL,
      signal_type VARCHAR(32) NOT NULL,
      payload JSONB NOT NULL,
      is_read BOOLEAN DEFAULT FALSE,
      created_at TIMESTAMPTZ DEFAULT NOW()
    );

    CREATE INDEX IF NOT EXISTS idx_active_calls_callee ON public.active_calls(callee_id, status);
    CREATE INDEX IF NOT EXISTS idx_call_signals_target ON public.call_signals(call_id, target_id, is_read);

    -- Interactive 2-player in-chat games (Tic Tac Toe)
    CREATE TABLE IF NOT EXISTS public.chat_games (
      id UUID PRIMARY KEY,
      conversation_id UUID REFERENCES public.chat_conversations(id) ON DELETE CASCADE,
      game_type VARCHAR(32) NOT NULL DEFAULT 'tictactoe',
      host_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
      guest_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
      host_name VARCHAR(128),
      guest_name VARCHAR(128),
      board JSONB NOT NULL DEFAULT '["","","","","","","","",""]'::jsonb,
      current_turn UUID NOT NULL,
      winner_id UUID,
      winning_line JSONB,
      is_draw BOOLEAN DEFAULT FALSE,
      status VARCHAR(24) NOT NULL DEFAULT 'waiting',
      host_score INTEGER DEFAULT 0,
      guest_score INTEGER DEFAULT 0,
      draws_count INTEGER DEFAULT 0,
      round_number INTEGER DEFAULT 1,
      guest_joined BOOLEAN DEFAULT FALSE,
      version INTEGER DEFAULT 1,
      ended_by UUID,
      created_at TIMESTAMPTZ DEFAULT NOW(),
      updated_at TIMESTAMPTZ DEFAULT NOW()
    );
    CREATE INDEX IF NOT EXISTS idx_chat_games_players ON public.chat_games(host_id, guest_id, updated_at DESC);
    CREATE INDEX IF NOT EXISTS idx_chat_games_status_updated ON public.chat_games(status, updated_at DESC);
    CREATE INDEX IF NOT EXISTS idx_chat_games_conv ON public.chat_games(conversation_id, updated_at DESC);

    -- Web Chat rotating QR login challenges & HttpOnly linked browser sessions (Phase 13.0)
    CREATE TABLE IF NOT EXISTS public.web_qr_challenges (
      challenge_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      nonce_hash VARCHAR(64) NOT NULL,
      browser_poll_hash VARCHAR(64) NOT NULL,
      status VARCHAR(24) NOT NULL DEFAULT 'pending',
      user_agent TEXT,
      ip_address VARCHAR(128),
      approved_user_id UUID REFERENCES public.chat_users(id) ON DELETE CASCADE,
      approved_device_id UUID REFERENCES public.devices(id) ON DELETE CASCADE,
      session_id UUID,
      created_at TIMESTAMPTZ DEFAULT NOW(),
      expires_at TIMESTAMPTZ NOT NULL,
      approved_at TIMESTAMPTZ
    );
    CREATE INDEX IF NOT EXISTS idx_web_qr_challenges_expires ON public.web_qr_challenges(expires_at DESC);

    CREATE TABLE IF NOT EXISTS public.web_chat_sessions (
      id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      user_id UUID NOT NULL REFERENCES public.chat_users(id) ON DELETE CASCADE,
      phone_device_id UUID NOT NULL REFERENCES public.devices(id) ON DELETE CASCADE,
      token_hash VARCHAR(64) UNIQUE NOT NULL,
      browser_label VARCHAR(128),
      user_agent TEXT,
      ip_address VARCHAR(128),
      is_revoked BOOLEAN NOT NULL DEFAULT FALSE,
      created_at TIMESTAMPTZ DEFAULT NOW(),
      last_active_at TIMESTAMPTZ DEFAULT NOW(),
      expires_at TIMESTAMPTZ NOT NULL
    );
    CREATE INDEX IF NOT EXISTS idx_web_chat_sessions_user ON public.web_chat_sessions(user_id, is_revoked, last_active_at DESC);
    CREATE INDEX IF NOT EXISTS idx_web_chat_sessions_token ON public.web_chat_sessions(token_hash);

    -- Shared backend routing registry (Phase 29 / Phase 31 dynamic multi-host coordination)
    CREATE TABLE IF NOT EXISTS public.backend_routes (
      id BIGSERIAL PRIMARY KEY,
      url TEXT NOT NULL UNIQUE,
      label VARCHAR(120) NOT NULL DEFAULT '',
      supports_ws BOOLEAN NOT NULL DEFAULT TRUE,
      is_active BOOLEAN NOT NULL DEFAULT TRUE,
      is_primary BOOLEAN NOT NULL DEFAULT FALSE,
      priority INTEGER NOT NULL DEFAULT 100,
      updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
    );
    CREATE INDEX IF NOT EXISTS idx_backend_routes_active_prio ON public.backend_routes(is_active, is_primary DESC, priority ASC);
  `);

  // Idempotently pre-populate historical backend routes only when registry is empty
  const routeCountRes = await pool.query("SELECT COUNT(*)::int AS count FROM public.backend_routes");
  if ((routeCountRes.rows[0]?.count || 0) === 0) {
    const initialRoutes = [
      ["https://zez-backend.sayanbasani1.workers.dev", "Cloudflare Edge Worker", false, true, true, 10],
      ["https://zez-chat-backend.onrender.com", "Render Primary", true, true, false, 20],
      ["https://zez-chat-backend0-1.onrender.com", "Render Backup 1", true, true, false, 30],
      ["https://zez-chat-backend-87vv.onrender.com", "Render Backup 2", true, true, false, 40],
    ];
    for (const [url, label, supportsWs, isActive, isPrimary, priority] of initialRoutes) {
      await pool.query(
        `INSERT INTO public.backend_routes (url, label, supports_ws, is_active, is_primary, priority)
         VALUES ($1, $2, $3, $4, $5, $6)
         ON CONFLICT (url) DO NOTHING`,
        [url, label, supportsWs, isActive, isPrimary, priority]
      );
    }
  }

  // Seed default admin if table is empty
  const adminCount = await pool.query("SELECT COUNT(*)::int AS count FROM public.admin_users");
  if (adminCount.rows[0].count === 0) {
    const defaultUser = process.env.ADMIN_USERNAME || "admin";
    const defaultPass = process.env.ADMIN_PASSWORD || "admin123";
    const initialHash = hashPassword(defaultPass);
    await pool.query(
      `INSERT INTO public.admin_users (username, password_hash)
       VALUES ($1, $2)
       ON CONFLICT (username) DO NOTHING`,
      [defaultUser, initialHash]
    );
    console.log(`Initialized public.admin_users with default credentials for '${defaultUser}'.`);
  }

  // Cleanup ephemeral local disk avatar URLs so client falls back to initials rather than 404 dead links
  await pool.query(
    "UPDATE public.chat_users SET avatar_url = NULL WHERE avatar_url LIKE '/uploads/avatars/%'"
  ).catch(() => {});

  const tablesResult = await pool.query(
    `SELECT table_name
       FROM information_schema.tables
      WHERE table_schema = 'public'
        AND table_name IN ('devices', 'call_logs', 'admin_users')`
  );

  console.log("Neon database connected. All tables verified:", tablesResult.rows.map(r => r.table_name).join(", "));
}

async function closeDatabase() {
  await pool.end();
}

const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const BIGINT_REGEX = /^[1-9]\d{0,18}$/;

function isUuid(val) {
  return typeof val === "string" && UUID_REGEX.test(val);
}

function isPositiveBigInt(val) {
  return typeof val === "string" && BIGINT_REGEX.test(val) && (val.length < 19 || val <= "9223372036854775807");
}

let cachedCallLogsIdType = null;
async function getCallLogsIdType() {
  if (cachedCallLogsIdType) return cachedCallLogsIdType;
  try {
    const res = await pool.query(
      `SELECT data_type FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'call_logs' AND column_name = 'id'
        LIMIT 1`
    );
    const dt = (res.rows[0]?.data_type || "").toLowerCase();
    cachedCallLogsIdType = dt === "uuid" ? "uuid" : "bigint";
  } catch {
    return "uuid";
  }
  return cachedCallLogsIdType;
}

module.exports = {
  pool,
  hashPassword,
  verifyPassword,
  initializeDatabase,
  closeDatabase,
  isUuid,
  isPositiveBigInt,
  getCallLogsIdType,
};
