// Edge function: wake a child's phone with an FCM "sync now" push when a parent queues a command.
// See docs/specs/DEVICE_SYNC.md section 3.6 and docs/ADR/0002-instant-push.md.
// Called by the database (trigger private.push_command via pg_net) with {command_id}.
// Deployed with verify_jwt = false: the database sends no JWT. Instead every call must carry the header x-push-secret,
// equal to the PUSH_SECRET function secret (the trigger reads the same value from the Vault secret push_secret).
// The push carries no command content; the phone fetches and verifies its signed commands itself. Runs with the
// service role; answers every accepted call alike ({ok: true}) and never echoes tokens or database text.
import { createClient } from "npm:@supabase/supabase-js@2";
import {
  type CachedToken, classifyFcmError, decide, fcmMessage, fcmSendUrl, isUuid, jwtClaims, parseServiceAccount,
  secretMatches, type ServiceAccount, signJwt, TOKEN_URL, tokenUsable,
} from "./decide.ts";

const admin = createClient(
  Deno.env.get("SUPABASE_URL")!,
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  { auth: { persistSession: false, autoRefreshToken: false } },
);

function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json", "Cache-Control": "no-store" },
  });
}

const PUSH_FAILED = () => json(502, { error: "push_failed" });
// Every skip answers alike; the reason goes to the function log only.
function skipped(reason: string): Response {
  console.log("push-device: skipped", reason);
  return json(200, { ok: true });
}

// Google access token, kept while this worker lives.
let cached: CachedToken | null = null;

async function accessToken(sa: ServiceAccount): Promise<string | null> {
  if (tokenUsable(cached, Date.now())) return cached.token;
  const assertion = await signJwt(jwtClaims(sa.clientEmail, Math.floor(Date.now() / 1000)), sa.privateKey);
  const res = await fetch(TOKEN_URL, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }),
  });
  if (!res.ok) {
    console.error("push-device: token exchange failed", res.status);
    return null;
  }
  const j = await res.json() as { access_token?: unknown; expires_in?: unknown };
  if (typeof j.access_token !== "string") return null;
  const ttlSec = typeof j.expires_in === "number" ? j.expires_in : 3600;
  cached = { token: j.access_token, expiresAtMs: Date.now() + ttlSec * 1000 };
  return cached.token;
}

Deno.serve(async (req) => {
  if (req.method !== "POST") return json(405, { error: "method" });
  if (!await secretMatches(req.headers.get("x-push-secret"), Deno.env.get("PUSH_SECRET"))) {
    return json(401, { error: "unauthorized" });
  }

  let body: { command_id?: unknown };
  try { body = await req.json(); } catch { return json(400, { error: "bad_request" }); }
  if (!isUuid(body?.command_id)) return json(400, { error: "bad_request" });

  const sa = parseServiceAccount(Deno.env.get("FCM_SERVICE_ACCOUNT"));
  if (!sa) return skipped("not_configured");

  try {
    return await push(body.command_id, sa);
  } catch (e) {
    console.error("push-device: unexpected error", e instanceof Error ? e.name : "unknown");
    return PUSH_FAILED();
  }
});

async function push(commandId: string, sa: ServiceAccount): Promise<Response> {
  const { data: cmd, error } = await admin.from("command")
    .select("device_id, status, created_at, device:device_id(push_token, owner_status)")
    .eq("id", commandId).maybeSingle();
  if (error) return json(500, { error: "server" });

  const dev = cmd?.device as { push_token: string | null; owner_status: string } | null | undefined;
  const decision = decide(cmd && dev ? {
    status: cmd.status, createdAt: cmd.created_at, ownerStatus: dev.owner_status, pushToken: dev.push_token,
  } : null, new Date());
  if (decision !== "send" || !cmd || !dev?.push_token) return skipped(decision);
  const token = dev.push_token;

  const bearer = await accessToken(sa);
  if (!bearer) return PUSH_FAILED();

  const res = await fetch(fcmSendUrl(sa.projectId), {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${bearer}` },
    body: JSON.stringify(fcmMessage(token)),
  });
  if (res.ok) return json(200, { ok: true });

  let errBody: unknown = null;
  try { errBody = await res.json(); } catch { /* not JSON */ }
  if (res.status === 401) cached = null;   // a revoked token is not reused by the next request
  if (classifyFcmError(res.status, errBody) === "drop_token") {
    // Only if unchanged, so a fresh token the phone reported meanwhile is kept. The next heartbeat with a token restores it.
    const { error: uErr } = await admin.from("device").update({ push_token: null })
      .eq("id", cmd.device_id).eq("push_token", token);
    if (uErr) console.error("push-device: could not clear a dead push token for device", cmd.device_id);
    return skipped("token_dropped");
  }
  console.error("push-device: FCM send failed", res.status);
  return PUSH_FAILED();
}
