// Akses Supabase Postgres lewat PostgREST dengan service-role key (secret).
// Tabel-tabelnya RLS deny-all untuk anon/authenticated; hanya Worker ini
// (service role) yang bisa membaca/menulis. Lihat supabase/schema.sql.
// Interface ini juga yang diimplementasikan fake DB di test.

export function createSupabaseDb({ url, serviceRoleKey, fetchImpl = fetch }) {
  const base = String(url || "").replace(/\/+$/, "");
  // Service-role key tidak boleh pernah jalan lewat http plaintext
  // (localhost dikecualikan untuk dev).
  if (base && !/^https:\/\//.test(base) && !/^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(base))
    throw new Error("SUPABASE_URL harus https");
  const headers = {
    apikey: serviceRoleKey,
    Authorization: `Bearer ${serviceRoleKey}`,
    "Content-Type": "application/json",
  };

  async function req(method, path, body, extraHeaders = {}) {
    const res = await fetchImpl(`${base}/rest/v1/${path}`, {
      method,
      headers: { ...headers, ...extraHeaders },
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: AbortSignal.timeout(15000),
    });
    const text = await res.text();
    let data = null;
    try { data = text ? JSON.parse(text) : null; } catch { /* biarkan null */ }
    if (!res.ok) {
      const err = new Error(`db_${res.status}`);
      err.status = res.status;
      err.dbCode = data?.code || "";
      throw err;
    }
    return data;
  }

  const one = async (path) => {
    const rows = await req("GET", path);
    return Array.isArray(rows) && rows.length ? rows[0] : null;
  };
  const eq = (col, val) => `${col}=eq.${encodeURIComponent(val)}`;

  return {
    getUserByEmailIndex: (idx) => one(`ym_users?${eq("email_idx", idx)}&select=*`),
    getUserByUsernameIndex: (idx) => one(`ym_users?${eq("username_idx", idx)}&select=*`),
    getUserById: (id) => one(`ym_users?${eq("id", id)}&select=*`),
    async createUser(row) {
      const rows = await req("POST", "ym_users", row, { Prefer: "return=representation" });
      return rows[0];
    },
    updateUser: (id, patch) =>
      req("PATCH", `ym_users?${eq("id", id)}`, patch, { Prefer: "return=representation" })
        .then((r) => r?.[0] || null),
    deleteUser: (id) => req("DELETE", `ym_users?${eq("id", id)}`),

    async createSession(row) {
      const rows = await req("POST", "ym_sessions", row, { Prefer: "return=representation" });
      return rows[0];
    },
    getSessionByAccessHash: (h) => one(`ym_sessions?${eq("access_hash", h)}&select=*`),
    getSessionByRefreshHash: (h) => one(`ym_sessions?${eq("refresh_hash", h)}&select=*`),
    getSessionByPrevRefreshHash: (h) => one(`ym_sessions?${eq("prev_refresh_hash", h)}&select=*`),
    /** Rotasi atomik: hanya berhasil bila refresh_hash masih yang lama. */
    async rotateSession(id, oldRefreshHash, patch) {
      const rows = await req(
        "PATCH",
        `ym_sessions?${eq("id", id)}&${eq("refresh_hash", oldRefreshHash)}&revoked_at=is.null`,
        patch,
        { Prefer: "return=representation" }
      );
      return Array.isArray(rows) && rows.length ? rows[0] : null;
    },
    updateSession: (id, patch) => req("PATCH", `ym_sessions?${eq("id", id)}`, patch),
    revokeFamily: (familyId, at) =>
      req("PATCH", `ym_sessions?${eq("family_id", familyId)}&revoked_at=is.null`, { revoked_at: at }),
    revokeAllUserSessions: (userId, at, exceptId) =>
      req(
        "PATCH",
        `ym_sessions?${eq("user_id", userId)}&revoked_at=is.null` +
          (exceptId ? `&id=neq.${encodeURIComponent(exceptId)}` : ""),
        { revoked_at: at }
      ),

    createEmailToken: (row) => req("POST", "ym_email_tokens", row),
    getEmailToken: (hash, purpose) =>
      one(`ym_email_tokens?${eq("token_hash", hash)}&${eq("purpose", purpose)}&select=*`),
    consumeEmailToken: (id, at) =>
      req("PATCH", `ym_email_tokens?${eq("id", id)}&used_at=is.null`, { used_at: at },
        { Prefer: "return=representation" }).then((r) => Array.isArray(r) && r.length > 0),
    invalidateEmailTokens: (userId, purpose, at) =>
      req("PATCH", `ym_email_tokens?${eq("user_id", userId)}&${eq("purpose", purpose)}&used_at=is.null`,
        { used_at: at }),

    /** Fixed-window rate limit atomik lewat RPC (lihat schema.sql). */
    async rateHit(key, windowSec, limit) {
      const rows = await req("POST", "rpc/ym_rate_hit", {
        p_key: key, p_window_sec: windowSec, p_limit: limit,
      });
      const r = Array.isArray(rows) ? rows[0] : rows;
      return {
        allowed: !!r?.allowed,
        count: Number(r?.hit_count || 0),
        retryAfterSec: Number(r?.retry_after_sec || windowSec),
      };
    },

    async createShare(row) {
      const rows = await req("POST", "ym_shares", row, { Prefer: "return=representation" });
      return rows[0];
    },
    getShare: (userId, codeHash) =>
      one(`ym_shares?${eq("user_id", userId)}&${eq("code_hash", codeHash)}&select=*`),
    listShares: (userId) =>
      req("GET", `ym_shares?${eq("user_id", userId)}&select=id,title,creator,thumb,created_at,expires_at,revoked_at,view_count&order=created_at.desc`),
    updateShare: (id, patch) => req("PATCH", `ym_shares?${eq("id", id)}`, patch),
    deleteShare: (id, userId) =>
      req("DELETE", `ym_shares?${eq("id", id)}&${eq("user_id", userId)}`,
        undefined, { Prefer: "return=representation" }).then((r) => Array.isArray(r) && r.length > 0),

    /** Pembersihan berkala (cron Worker): sesi/token/rate-limit kedaluwarsa. */
    cleanup: () => req("POST", "rpc/ym_cleanup", {}),

    listEffectPacks: () =>
      req("GET", "ym_effect_packs?active=eq.true&select=id,version,sha256,size_bytes&order=id.asc"),
    getEffectPack: (id) => one(`ym_effect_packs?${eq("id", id)}&active=eq.true&select=*`),
  };
}
