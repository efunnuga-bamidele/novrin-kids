import { beforeEach, describe, expect, it, vi } from "vitest";
import { BAD_CODE_TEXT, inviteMessage, inviteValidUntil, joinError, normaliseInviteCode } from "@/lib/parent-invite";

// The two server actions: stand in for redirect and the Supabase session.
const redirect = vi.fn((url: string) => { throw new Error(`REDIRECT ${url}`); });
vi.mock("next/navigation", () => ({ redirect: (u: string) => redirect(u) }));
vi.mock("next/cache", () => ({ refresh: () => {} }));
const rpc = vi.fn();
const supabase = { rpc };
vi.mock("@/lib/dal", () => ({
  requireUser: async () => ({ supabase, user: { id: "u1" } }),
  requireParent: async () => ({ supabase, user: { id: "u1" }, parent: { id: "p1", family_id: "f1" } }),
}));

const { joinFamily } = await import("@/app/onboarding/actions");
const { createParentInvite } = await import("@/app/(app)/settings/actions");

function joinForm(code: string, name = "Daddy Femi") {
  const f = new FormData();
  f.set("code", code);
  f.set("parent_name", name);
  return f;
}

describe("normaliseInviteCode", () => {
  it.each([["12345678", "12345678"], ["1234 5678", "12345678"], [" 1234-5678 ", "12345678"]])("accepts %j", (raw, code) =>
    expect(normaliseInviteCode(raw)).toBe(code));
  it.each(["", "1234567", "123456789", "1234 567a", "abcdefgh"])("rejects %j", (raw) => expect(normaliseInviteCode(raw)).toBeNull());
});

describe("joinError", () => {
  it("is null when the person joined or is already a parent", () => {
    expect(joinError("joined")).toBeNull();
    expect(joinError("already_parent")).toBeNull();
  });
  it("puts each failure under the right field", () => {
    expect(joinError("bad_code")).toEqual({ field: "code", text: BAD_CODE_TEXT });
    expect(joinError("too_many_attempts")?.text).toMatch(/15 minutes/);
    expect(joinError("bad_name")?.field).toBe("parent_name");
    expect(joinError("something else")?.field).toBe("form");
  });
});

describe("inviteValidUntil", () => {
  it("shows the day and time in the given time zone", () => {
    expect(inviteValidUntil("2026-12-27T10:30:00Z", "Africa/Lagos")).toBe("Works until 27 Dec, 11:30");
    expect(inviteValidUntil("2026-12-27T10:30:00Z", "UTC")).toBe("Works until 27 Dec, 10:30");
  });
  it("is null for an unreadable time", () => expect(inviteValidUntil("soon")).toBeNull());
});

describe("inviteMessage", () => {
  it("names the site and the spaced code", () => {
    const m = inviteMessage("https://novrin-parent.vercel.app", "12345678");
    expect(m).toContain("https://novrin-parent.vercel.app");
    expect(m).toContain("1234 5678");
    expect(m).toContain("Join a family");
  });
  it("still reads when the site address is not configured", () => expect(inviteMessage("", "12345678")).toContain("the Novrin Parent website"));
});

describe("joinFamily", () => {
  beforeEach(() => { rpc.mockReset(); redirect.mockClear(); });

  it("joins with the cleaned code and name, then goes to the dashboard", async () => {
    rpc.mockResolvedValue({ data: "joined", error: null });
    await expect(joinFamily({}, joinForm(" 1234 5678 ", "  Daddy Femi "))).rejects.toThrow("REDIRECT /");
    expect(rpc).toHaveBeenCalledWith("join_family", { p_code: "12345678", p_parent_name: "Daddy Femi" });
  });

  it("goes to the dashboard when the person is already a parent", async () => {
    rpc.mockResolvedValue({ data: "already_parent", error: null });
    await expect(joinFamily({}, joinForm("12345678"))).rejects.toThrow("REDIRECT /");
  });

  it.each([["123", "Daddy Femi", "code"], ["12345678", "", "parent_name"], ["12345678", "x".repeat(61), "parent_name"]])(
    "rejects code %j / name %j without asking Supabase", async (code, name, field) => {
      const res = await joinFamily({}, joinForm(code, name));
      expect(res.errors?.[field]).toBeTruthy();
      expect(rpc).not.toHaveBeenCalled();
      expect(redirect).not.toHaveBeenCalled();
    });

  it("shows the wrong-code message and stays on the page", async () => {
    rpc.mockResolvedValue({ data: "bad_code", error: null });
    expect(await joinFamily({}, joinForm("12345678"))).toEqual({ errors: { code: BAD_CODE_TEXT } });
    expect(redirect).not.toHaveBeenCalled();
  });

  it("gives a plain message when the call fails, without database text", async () => {
    rpc.mockResolvedValue({ data: null, error: { message: "permission denied for function join_family" } });
    const res = await joinFamily({}, joinForm("12345678"));
    expect(res.errors?.form).toMatch(/could not add you/);
    expect(JSON.stringify(res)).not.toContain("permission");
  });
});

describe("createParentInvite", () => {
  beforeEach(() => { rpc.mockReset(); vi.stubEnv("SITE_URL", "https://novrin-parent.vercel.app/"); });

  it("returns the code, its expiry and a message to send", async () => {
    rpc.mockResolvedValue({ data: [{ code: "87654321", expires_at: "2026-12-27T12:00:00Z" }], error: null });
    const res = await createParentInvite();
    expect(rpc).toHaveBeenCalledWith("create_parent_invite");
    expect(res).toEqual({ code: "87654321", expiresAt: "2026-12-27T12:00:00Z", message: expect.stringContaining("https://novrin-parent.vercel.app,") });
    expect(res.message).toContain("8765 4321");
  });

  it.each([
    [{ data: null, error: { message: "not a parent" } }],
    [{ data: [], error: null }],
  ])("returns a plain error when no code comes back", async (result) => {
    rpc.mockResolvedValue(result);
    expect(await createParentInvite()).toEqual({ error: "Could not make an invite code. Please try again." });
  });
});
