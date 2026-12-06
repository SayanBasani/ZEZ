function redactSensitiveText(input) {
  if (input === null || input === undefined) return "";
  let text = typeof input === "string" ? input : (input.message || String(input));
  // Redact Bearer tokens
  text = text.replace(/Bearer\s+[A-Za-z0-9._~+/=-]+/gi, "Bearer [REDACTED]");
  // Redact PostgreSQL / URL credentials (scheme://user:password@host)
  text = text.replace(/(postgres(?:ql)?|https?):\/\/([^:\s/@]+):([^@\s/]+)@/gi, "$1://$2:[REDACTED]@");
  // Redact common key=value or key: value secret patterns
  text = text.replace(/((?:password|secret|token|api[_-]?key|authorization)\s*[:=]\s*)([^\s,;]+)/gi, "$1[REDACTED]");
  return text;
}

function validateRuntimeConfig(env = process.env) {
  const errors = [];
  const warnings = [];

  if (!env.DATABASE_URL || !String(env.DATABASE_URL).trim()) {
    errors.push("DATABASE_URL is required.");
  }

  const isProd = String(env.NODE_ENV || "").toLowerCase() === "production";
  if (isProd) {
    const adminSecret = env.ADMIN_SESSION_SECRET ? String(env.ADMIN_SESSION_SECRET).trim() : "";
    if (adminSecret.length < 16) {
      errors.push("ADMIN_SESSION_SECRET must be at least 16 characters in production.");
    }
    if (!env.CORS_ALLOWED_ORIGINS || !String(env.CORS_ALLOWED_ORIGINS).trim()) {
      warnings.push("CORS_ALLOWED_ORIGINS is empty in production; only default origins and localhost will be allowed.");
    }
  }

  return {
    ok: errors.length === 0,
    errors,
    warnings,
  };
}

module.exports = {
  redactSensitiveText,
  validateRuntimeConfig,
};
