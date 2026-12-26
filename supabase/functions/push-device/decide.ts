// Pure rules for push-device (no I/O), so they can be read and tested on their own.
// See docs/specs/DEVICE_SYNC.md section 3.6 and docs/ADR/0002-instant-push.md. Tests: decide.test.ts.

/** A command is pushed only within this long of its created_at (either side, for clock differences). */
export const PUSH_WINDOW_MS = 2 * 60_000;
/** A cached Google access token is replaced this long before it expires. */
export const TOKEN_MARGIN_MS = 5 * 60_000;

export const FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
export const TOKEN_URL = "https://oauth2.googleapis.com/token";
export const fcmSendUrl = (projectId: string) =>
  `https://fcm.googleapis.com/v1/projects/${encodeURIComponent(projectId)}/messages:send`;

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export const isUuid = (v: unknown): v is string => typeof v === "string" && UUID_RE.test(v);

/** The command row and its device, as read with the service role. */
export interface CommandState {
  status: string;              // command.status
  createdAt: string;           // command.created_at
  ownerStatus: string;         // device.owner_status
  pushToken: string | null;    // device.push_token
}

export type Decision = "send" | "not_found" | "not_queued" | "stale" | "device_not_active" | "no_token";

/** Push only a still-queued, recent command for an active device that has reported a push token. */
export function decide(s: CommandState | null, now: Date): Decision {
  if (!s) return "not_found";
  if (s.status !== "queued") return "not_queued";
  // Also refuses an unreadable created_at, and one set far in the future (parents can write that column).
  if (!(Math.abs(now.getTime() - Date.parse(s.createdAt)) <= PUSH_WINDOW_MS)) return "stale";
  if (s.ownerStatus !== "active") return "device_not_active";
  if (!s.pushToken) return "no_token";
  return "send";
}

/** The FCM HTTP v1 request body: a high-priority data message with no command content. */
export function fcmMessage(token: string) {
  return {
    message: {
      token,
      data: { kind: "sync" },
      android: { priority: "HIGH", ttl: "120s", collapse_key: "sync" },
    },
  };
}

export interface ServiceAccount { projectId: string; clientEmail: string; privateKey: string }

/** The FCM_SERVICE_ACCOUNT secret (Google service-account JSON); null when missing or unusable. */
export function parseServiceAccount(raw: string | undefined | null): ServiceAccount | null {
  if (!raw) return null;
  let j: unknown;
  try { j = JSON.parse(raw); } catch { return null; }
  if (typeof j !== "object" || j === null) return null;
  const { project_id, client_email, private_key } = j as Record<string, unknown>;
  if (typeof project_id !== "string" || !project_id) return null;
  if (typeof client_email !== "string" || !client_email) return null;
  if (typeof private_key !== "string" || !private_key.includes("PRIVATE KEY")) return null;
  return { projectId: project_id, clientEmail: client_email, privateKey: private_key };
}

/** The claim set of the service-account JWT exchanged for an access token (valid one hour). */
export function jwtClaims(clientEmail: string, nowSec: number) {
  return { iss: clientEmail, scope: FCM_SCOPE, aud: TOKEN_URL, iat: nowSec, exp: nowSec + 3600 };
}

export interface CachedToken { token: string; expiresAtMs: number }

/** A cached access token is reused until TOKEN_MARGIN_MS before it expires. */
export const tokenUsable = (c: CachedToken | null, nowMs: number): c is CachedToken =>
  c !== null && nowMs < c.expiresAtMs - TOKEN_MARGIN_MS;

/**
 * An FCM send that failed: "drop_token" when the token itself is dead (404, UNREGISTERED, or INVALID_ARGUMENT about
 * the token), so the device's push_token is cleared; anything else is "failed" (the phone still polls).
 * `body` is the parsed JSON error response, or null when it was not JSON.
 */
export function classifyFcmError(status: number, body: unknown): "drop_token" | "failed" {
  if (status === 404) return "drop_token";
  const err = (body as { error?: { message?: unknown; details?: unknown } } | null)?.error;
  const details = Array.isArray(err?.details) ? err.details as Record<string, unknown>[] : [];
  const codes = details.map((d) => d?.errorCode);
  if (codes.includes("UNREGISTERED")) return "drop_token";
  if (codes.includes("INVALID_ARGUMENT")) {
    const aboutToken = details.some((d) =>
      Array.isArray(d?.fieldViolations) &&
      (d.fieldViolations as { field?: unknown }[]).some((v) => v?.field === "message.token")
    ) || (typeof err?.message === "string" && /registration token/i.test(err.message));
    if (aboutToken) return "drop_token";
  }
  return "failed";
}

// ---------- RS256 JWT with WebCrypto (same API in Deno and Node) ----------

const enc = new TextEncoder();
export const base64url = (bytes: Uint8Array) =>
  btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");

/** The DER bytes of a PKCS#8 PEM private key ("-----BEGIN PRIVATE KEY-----"), as in service-account JSON. */
export function pemToDer(pem: string): Uint8Array {
  const b64 = pem.replace(/-----(BEGIN|END) PRIVATE KEY-----/g, "").replace(/\\n/g, "").replace(/\s+/g, "");
  return Uint8Array.from(atob(b64), (c) => c.charCodeAt(0));
}

export async function signJwt(claims: object, privateKeyPem: string): Promise<string> {
  const key = await crypto.subtle.importKey(
    "pkcs8", pemToDer(privateKeyPem), { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"],
  );
  const input = base64url(enc.encode(JSON.stringify({ alg: "RS256", typ: "JWT" }))) + "." +
    base64url(enc.encode(JSON.stringify(claims)));
  const sig = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, enc.encode(input)));
  return input + "." + base64url(sig);
}

/** True when the caller's secret equals the configured one. Compares SHA-256 digests in constant time. */
export async function secretMatches(given: string | null | undefined, expected: string | null | undefined): Promise<boolean> {
  if (!given || !expected) return false;
  const enc = new TextEncoder();
  const [a, b] = await Promise.all([given, expected].map((v) => crypto.subtle.digest("SHA-256", enc.encode(v))));
  const x = new Uint8Array(a), y = new Uint8Array(b);
  let diff = 0;
  for (let i = 0; i < x.length; i++) diff |= x[i] ^ y[i];
  return diff === 0;
}
