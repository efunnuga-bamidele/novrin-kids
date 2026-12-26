// Run: node --experimental-strip-types --test supabase/functions/push-device/
import { test } from "node:test";
import assert from "node:assert/strict";
import {
  classifyFcmError, type CommandState, decide, fcmMessage, fcmSendUrl, isUuid, jwtClaims, parseServiceAccount, secretMatches,
  PUSH_WINDOW_MS, signJwt, TOKEN_MARGIN_MS, tokenUsable,
} from "./decide.ts";

const NOW = new Date("2026-12-26T12:00:00Z");
const at = (msFromNow: number) => new Date(NOW.getTime() + msFromNow).toISOString();

/** A command queued 5 seconds ago for an active phone with a push token. */
const ready: CommandState = { status: "queued", createdAt: at(-5000), ownerStatus: "active", pushToken: "tok" };

test("queued, recent command for an active phone with a token is sent", () => assert.equal(decide(ready, NOW), "send"));

test("no command (or no device)", () => assert.equal(decide(null, NOW), "not_found"));

test("only queued commands are pushed", () => {
  for (const status of ["delivered", "done", "failed"]) assert.equal(decide({ ...ready, status }, NOW), "not_queued");
});

test("command older than the window is stale; exactly at the window is sent", () => {
  assert.equal(decide({ ...ready, createdAt: at(-PUSH_WINDOW_MS) }, NOW), "send");
  assert.equal(decide({ ...ready, createdAt: at(-PUSH_WINDOW_MS - 1) }, NOW), "stale");
});

test("created_at slightly ahead (clock difference) is sent; far in the future is stale", () => {
  assert.equal(decide({ ...ready, createdAt: at(3000) }, NOW), "send");
  assert.equal(decide({ ...ready, createdAt: at(PUSH_WINDOW_MS + 1) }, NOW), "stale");
});

test("unreadable created_at is stale", () => assert.equal(decide({ ...ready, createdAt: "garbage" }, NOW), "stale"));

test("device not active", () => {
  for (const ownerStatus of ["pending", "lost", "retired"]) {
    assert.equal(decide({ ...ready, ownerStatus }, NOW), "device_not_active");
  }
});

test("no push token", () => {
  assert.equal(decide({ ...ready, pushToken: null }, NOW), "no_token");
  assert.equal(decide({ ...ready, pushToken: "" }, NOW), "no_token");
});

test("isUuid", () => {
  assert.ok(isUuid("5f0c3a8e-1b2d-4c6e-9f10-2a3b4c5d6e7f"));
  assert.ok(isUuid("5F0C3A8E-1B2D-4C6E-9F10-2A3B4C5D6E7F"));
  for (const bad of ["", "5f0c3a8e1b2d4c6e9f102a3b4c5d6e7f", "5f0c3a8e-1b2d-4c6e-9f10-2a3b4c5d6e7", "x' or 1=1",
    "5f0c3a8e-1b2d-4c6e-9f10-2a3b4c5d6e7f\n", null, undefined, 42, {}]) {
    assert.equal(isUuid(bad), false, String(bad));
  }
});

test("FCM message: high-priority data-only sync, no command content", () => {
  assert.deepEqual(fcmMessage("tok"), {
    message: { token: "tok", data: { kind: "sync" }, android: { priority: "HIGH", ttl: "120s", collapse_key: "sync" } },
  });
  assert.equal(fcmSendUrl("my-proj"), "https://fcm.googleapis.com/v1/projects/my-proj/messages:send");
});

test("JWT claim set: FCM scope, Google token audience, one hour", () => {
  assert.deepEqual(jwtClaims("svc@p.iam.gserviceaccount.com", 1_800_000_000), {
    iss: "svc@p.iam.gserviceaccount.com",
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: 1_800_000_000,
    exp: 1_800_003_600,
  });
});

test("service account secret: missing or unusable is null", () => {
  const ok = { project_id: "p", client_email: "e@x", private_key: "-----BEGIN PRIVATE KEY-----\nAA\n-----END PRIVATE KEY-----\n" };
  assert.deepEqual(parseServiceAccount(JSON.stringify(ok)), { projectId: "p", clientEmail: "e@x", privateKey: ok.private_key });
  for (const bad of [undefined, null, "", "not json", "null", "[]", "42",
    JSON.stringify({ ...ok, project_id: "" }), JSON.stringify({ ...ok, client_email: undefined }),
    JSON.stringify({ ...ok, private_key: "nope" })]) {
    assert.equal(parseServiceAccount(bad), null, String(bad));
  }
});

test("cached access token is reused until 5 minutes before expiry", () => {
  const t = NOW.getTime();
  assert.equal(tokenUsable(null, t), false);
  assert.equal(tokenUsable({ token: "a", expiresAtMs: t + TOKEN_MARGIN_MS + 1 }, t), true);
  assert.equal(tokenUsable({ token: "a", expiresAtMs: t + TOKEN_MARGIN_MS }, t), false);
  assert.equal(tokenUsable({ token: "a", expiresAtMs: t - 1 }, t), false);
});

const fcmErr = (code: number, status: string, details: unknown[], message = "x") =>
  ({ error: { code, status, message, details } });
const fcmCode = (errorCode: string) => ({ "@type": "type.googleapis.com/google.firebase.fcm.v1.FcmError", errorCode });

test("FCM errors that mean the token is dead drop it", () => {
  assert.equal(classifyFcmError(404, null), "drop_token");
  assert.equal(classifyFcmError(404, fcmErr(404, "NOT_FOUND", [fcmCode("UNREGISTERED")])), "drop_token");
  assert.equal(classifyFcmError(400, fcmErr(400, "INVALID_ARGUMENT", [fcmCode("UNREGISTERED")])), "drop_token");
  assert.equal(classifyFcmError(400, fcmErr(400, "INVALID_ARGUMENT", [fcmCode("INVALID_ARGUMENT"),
    { "@type": "type.googleapis.com/google.rpc.BadRequest",
      fieldViolations: [{ field: "message.token", description: "Invalid registration token" }] }])), "drop_token");
  assert.equal(classifyFcmError(400, fcmErr(400, "INVALID_ARGUMENT", [fcmCode("INVALID_ARGUMENT")],
    "The registration token is not a valid FCM registration token")), "drop_token");
});

test("other FCM errors fail without touching the token", () => {
  // INVALID_ARGUMENT about something other than the token (our own message) keeps the token.
  assert.equal(classifyFcmError(400, fcmErr(400, "INVALID_ARGUMENT", [fcmCode("INVALID_ARGUMENT"),
    { "@type": "type.googleapis.com/google.rpc.BadRequest", fieldViolations: [{ field: "message.android.ttl" }] }],
    "Invalid value at 'message.android.ttl'")), "failed");
  assert.equal(classifyFcmError(401, fcmErr(401, "UNAUTHENTICATED", [])), "failed");
  assert.equal(classifyFcmError(403, fcmErr(403, "PERMISSION_DENIED", [fcmCode("SENDER_ID_MISMATCH")])), "failed");
  assert.equal(classifyFcmError(429, fcmErr(429, "RESOURCE_EXHAUSTED", [fcmCode("QUOTA_EXCEEDED")])), "failed");
  assert.equal(classifyFcmError(500, null), "failed");
  assert.equal(classifyFcmError(503, "not an object"), "failed");
  assert.equal(classifyFcmError(400, { error: { details: "not a list" } }), "failed");
});

test("signJwt makes an RS256 JWT that verifies with the matching public key", async () => {
  const pair = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true, ["sign", "verify"],
  );
  const der = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
  const b64 = Buffer.from(der).toString("base64").replace(/(.{64})/g, "$1\n");
  const pem = `-----BEGIN PRIVATE KEY-----\n${b64}\n-----END PRIVATE KEY-----\n`;
  const claims = jwtClaims("svc@p.iam.gserviceaccount.com", 1_800_000_000);

  const jwt = await signJwt(claims, pem);
  const [h, p, s] = jwt.split(".");
  const unb64 = (x: string) => Buffer.from(x, "base64url");
  assert.deepEqual(JSON.parse(unb64(h).toString()), { alg: "RS256", typ: "JWT" });
  assert.deepEqual(JSON.parse(unb64(p).toString()), claims);
  assert.doesNotMatch(jwt, /[+/=]/);
  assert.ok(await crypto.subtle.verify("RSASSA-PKCS1-v1_5", pair.publicKey, unb64(s), new TextEncoder().encode(`${h}.${p}`)));
});

test("only the configured push secret is accepted", async () => {
  assert.equal(await secretMatches("s3cret-value", "s3cret-value"), true);
  assert.equal(await secretMatches("s3cret-valuf", "s3cret-value"), false);
  assert.equal(await secretMatches("s3cret", "s3cret-value"), false);
  assert.equal(await secretMatches("", "s3cret-value"), false);
  assert.equal(await secretMatches(null, "s3cret-value"), false);
  // Not configured: nothing is accepted, not even an empty header.
  assert.equal(await secretMatches("", ""), false);
  assert.equal(await secretMatches("anything", undefined), false);
});
