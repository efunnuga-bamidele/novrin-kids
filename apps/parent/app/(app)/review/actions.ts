"use server";
import { redirect } from "next/navigation";
import { requireParent } from "@/lib/dal";
import type { ActionState } from "@/components/ActionForm";
import { NOT_SWITCHED_ON, isNotSwitchedOn, parseReview, reviewErrorText, reviewHref } from "@/lib/review";

/**
 * Approves or rejects every draft lesson and question of a topic at once (review_topic, which checks the parent is a
 * reviewer and that an approval has enough questions). On success, back to the list with the class and subject kept.
 */
export async function reviewTopic(_prev: ActionState, form: FormData): Promise<ActionState> {
  const parsed = parseReview(form);
  if ("errors" in parsed) return parsed;
  const { supabase } = await requireParent();
  const { topicId, decision, note } = parsed.ok;
  const { error } = await supabase.rpc("review_topic", { p_topic: topicId, p_decision: decision, p_note: note });
  if (error) return { errors: { form: isNotSwitchedOn(error) ? NOT_SWITCHED_ON : reviewErrorText(error.message) } };
  redirect(reviewHref(String(form.get("class") ?? ""), String(form.get("subject") ?? ""), `topic_${decision}`));
}
