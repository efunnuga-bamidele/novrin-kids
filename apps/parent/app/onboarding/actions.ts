"use server";
import { redirect } from "next/navigation";
import { requireUser } from "@/lib/dal";
import { joinError, normaliseInviteCode } from "@/lib/parent-invite";

export type OnboardingState = { errors?: Record<string, string> };

export async function createFamily(_prev: OnboardingState, form: FormData): Promise<OnboardingState> {
  const familyName = String(form.get("family_name") ?? "").trim();
  const parentName = String(form.get("parent_name") ?? "").trim();
  const errors: Record<string, string> = {};
  if (familyName.length < 1 || familyName.length > 60) errors.family_name = "Enter a family name (up to 60 letters).";
  if (parentName.length < 1 || parentName.length > 60) errors.parent_name = "Enter your name (up to 60 letters).";
  if (Object.keys(errors).length) return { errors };

  const { supabase } = await requireUser();
  const { error } = await supabase.rpc("create_family", { family_name: familyName, parent_name: parentName });
  if (error && !error.message.includes("already a parent")) return { errors: { form: "We could not create your family. Please try again." } };
  redirect("/");
}

/** Joins the family that made the invite code (join_family), then goes to the dashboard. */
export async function joinFamily(_prev: OnboardingState, form: FormData): Promise<OnboardingState> {
  const code = normaliseInviteCode(String(form.get("code") ?? ""));
  const parentName = String(form.get("parent_name") ?? "").trim();
  const errors: Record<string, string> = {};
  if (!code) errors.code = "Enter the 8-digit code from the other parent.";
  if (parentName.length < 1 || parentName.length > 60) errors.parent_name = "Enter your name (up to 60 letters).";
  if (!code || Object.keys(errors).length) return { errors };

  const { supabase } = await requireUser();
  const { data, error } = await supabase.rpc("join_family", { p_code: code, p_parent_name: parentName });
  if (error) return { errors: { form: "We could not add you to the family. Please try again." } };
  const e = joinError(data);
  if (e) return { errors: { [e.field]: e.text } };
  redirect("/");
}
