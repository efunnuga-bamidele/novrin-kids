"use client";
import { useActionState, useState } from "react";
import { createParentInvite, type InviteState } from "@/app/(app)/settings/actions";
import { inviteExpiresIn } from "@/lib/parent-invite";
import { formatEnrolCode } from "@/lib/devices";

/** "Invite a parent": makes a one-time code and shows it with a message the parent can copy and send. */
export function ParentInvite() {
  const [state, action, pending] = useActionState<InviteState, FormData>(createParentInvite, {});
  const [copied, setCopied] = useState(false);
  const [now] = useState(() => Date.now());
  const left = state.expiresAt ? inviteExpiresIn(Date.parse(state.expiresAt), now) : null;

  async function copy() {
    if (!state.message) return;
    try {
      await navigator.clipboard.writeText(state.message);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  }

  return (
    <form action={action} className="card">
      <p className="muted">
        Give the other parent their own sign-in. They sign in with their own email, choose <strong>Join a family</strong> and
        type this code. They will see and manage all your children.
      </p>
      {state.code && (
        <>
          <p className="code" aria-label="Invite code">{formatEnrolCode(state.code)}</p>
          <p className="muted">{left ?? "Expired"}. Works once. A new code replaces this one.</p>
          {state.message && <p><button type="button" className="btn secondary small" onClick={copy}>{copied ? "Copied" : "Copy message to send"}</button></p>}
        </>
      )}
      {state.error && <p className="error">{state.error}</p>}
      <p><button className="btn" disabled={pending}>{pending ? "Making a code…" : state.code ? "Make a new code" : "Create invite code"}</button></p>
    </form>
  );
}
