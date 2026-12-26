// Invite a second parent (RPCs create_parent_invite and join_family, supabase/migrations/20261226120000_parent_invite.sql).
// Tested in tests/parent-invite.test.ts.

/** The 8 digits of an invite code typed with spaces or dashes, or null when it is not 8 digits. */
export function normaliseInviteCode(raw: string): string | null {
  const code = raw.replace(/[\s-]/g, "");
  return /^\d{8}$/.test(code) ? code : null;
}

export const BAD_CODE_TEXT = "That code did not work. It may be mistyped, used already or older than 24 hours. Ask the other parent for a new code.";

/** The field and message for a join_family status other than "joined", or null for "joined" and "already_parent". */
export function joinError(status: string): { field: "code" | "parent_name" | "form"; text: string } | null {
  switch (status) {
    case "joined":
    case "already_parent":
      return null;
    case "bad_name":
      return { field: "parent_name", text: "Enter your name (up to 60 letters)." };
    case "bad_code":
      return { field: "code", text: BAD_CODE_TEXT };
    case "too_many_attempts":
      return { field: "code", text: "Too many wrong codes. Please wait 15 minutes, then try again." };
    default:
      return { field: "form", text: "We could not add you to the family. Please try again." };
  }
}

/** "Expires in 23 h" / "Expires in 40 min" for an invite code, or null once expired. */
export function inviteExpiresIn(expiresAtMs: number, nowMs: number): string | null {
  const ms = expiresAtMs - nowMs;
  if (!(ms > 0)) return null;
  const min = Math.floor(ms / 60_000);
  if (min < 1) return "Expires in less than a minute";
  return min < 60 ? `Expires in ${min} min` : `Expires in ${Math.floor(min / 60)} h`;
}

/** The message the parent can send to the person they invite. */
export function inviteMessage(siteUrl: string, code: string): string {
  return `Join our family on Novrin Parent: open ${siteUrl || "the Novrin Parent website"}, sign in with your own email, choose "Join a family" and type the code ${code.slice(0, 4)} ${code.slice(4)}. It works once, within 24 hours.`;
}
