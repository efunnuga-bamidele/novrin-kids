"use client";
import { useActionState } from "react";
import { joinFamily, type OnboardingState } from "./actions";

export function JoinFamilyForm() {
  const [state, action, pending] = useActionState<OnboardingState, FormData>(joinFamily, {});
  const e = state.errors ?? {};
  return (
    <form action={action}>
      <label htmlFor="code">Invite code</label>
      <input id="code" name="code" type="text" inputMode="numeric" autoComplete="one-time-code" placeholder="1234 5678" required maxLength={20} />
      {e.code && <p className="error">{e.code}</p>}
      <label htmlFor="join_parent_name">Your name</label>
      <input id="join_parent_name" name="parent_name" type="text" placeholder="e.g. Daddy Femi" required maxLength={60} />
      {e.parent_name && <p className="error">{e.parent_name}</p>}
      {e.form && <p className="error">{e.form}</p>}
      <p><button className="btn" disabled={pending}>{pending ? "Joining…" : "Join the family"}</button></p>
    </form>
  );
}
