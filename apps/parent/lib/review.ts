// Pure helpers for the Review page (docs/specs/STUDY_APP.md section 5). No I/O, so it is unit-tested (tests/review.test.ts).
import { UUID_RE } from "@/lib/requests";

type Topic = { id: string; term: number; week: number; ord: number; title: string };
type LessonRow = { topic_id: string; status: string };
type QuestionRow = { topic_id: string; status: string; is_topic_test: boolean };

/** A topic waiting for review, with how many draft notes, practice questions and test questions it has. */
export type WaitingTopic = Topic & { notes: number; practice: number; test: number };
export type ReviewCounts = { waiting: number; approved: number; rejected: number };

/**
 * Where a topic stands, from its lessons: any draft lesson means it is waiting (a redraft of a rejected topic is
 * waiting again); otherwise approved if any lesson is approved, rejected if any is rejected, or null with no lessons.
 */
export function topicState(statuses: string[]): keyof ReviewCounts | null {
  if (statuses.includes("draft")) return "waiting";
  if (statuses.includes("approved")) return "approved";
  if (statuses.includes("rejected")) return "rejected";
  return null;
}

/** The waiting topics in term, week and order, with their draft counts, and how many topics are in each state. */
export function summariseTopics(topics: Topic[], lessons: LessonRow[], questions: QuestionRow[]): { waiting: WaitingTopic[]; counts: ReviewCounts } {
  const statuses = new Map<string, string[]>();
  for (const l of lessons) statuses.set(l.topic_id, [...(statuses.get(l.topic_id) ?? []), l.status]);
  const counts: ReviewCounts = { waiting: 0, approved: 0, rejected: 0 };
  const waiting: WaitingTopic[] = [];
  for (const t of topics) {
    const state = topicState(statuses.get(t.id) ?? []);
    if (!state) continue;
    counts[state]++;
    if (state !== "waiting") continue;
    const drafts = questions.filter((q) => q.topic_id === t.id && q.status === "draft");
    waiting.push({
      ...t,
      notes: (statuses.get(t.id) ?? []).filter((s) => s === "draft").length,
      practice: drafts.filter((q) => !q.is_topic_test).length,
      test: drafts.filter((q) => q.is_topic_test).length,
    });
  }
  waiting.sort((a, b) => a.term - b.term || a.week - b.week || a.ord - b.ord);
  return { waiting, counts };
}

const plural = (n: number, one: string, many: string) => `${n} ${n === 1 ? one : many}`;

/** "4 notes · 15 practice · 10 test". */
export const describeCounts = (t: { notes: number; practice: number; test: number }) =>
  `${plural(t.notes, "note", "notes")} · ${t.practice} practice · ${t.test} test`;

/** True when `option` ("B 12 apples") is the one the answer letter ("B") names. */
export const isCorrectOption = (option: string, answer: string) => option.trim().charAt(0).toUpperCase() === answer.trim().toUpperCase();

export const CLASS_RE = /^[A-Z0-9]{1,8}$/;

/** The Review list, keeping the class and subject chosen (and a notice after a decision). Unsafe values are dropped. */
export function reviewHref(cls?: string, subject?: string, notice?: string): string {
  const q = new URLSearchParams();
  if (cls && CLASS_RE.test(cls)) q.set("class", cls);
  if (cls && CLASS_RE.test(cls) && subject && UUID_RE.test(subject)) q.set("subject", subject);
  if (notice) q.set("notice", notice);
  const s = q.toString();
  return s ? `/review?${s}` : "/review";
}

export const NOTE_MAX = 1000;
export type ReviewDecision = { topicId: string; decision: "approved" | "rejected"; note: string | null };

/** The Approve / Reject form: topic, decision (approved | rejected) and note, which a rejection must have. */
export function parseReview(form: FormData): { ok: ReviewDecision } | { errors: Record<string, string> } {
  const topicId = String(form.get("topic") ?? "");
  const decision = String(form.get("decision") ?? "");
  const note = String(form.get("note") ?? "").trim();
  if (!UUID_RE.test(topicId) || (decision !== "approved" && decision !== "rejected")) {
    return { errors: { form: "Something went wrong. Nothing was changed; please try again." } };
  }
  if (decision === "rejected" && !note) return { errors: { note: "Please write what needs to change, so the lesson can be fixed." } };
  if (note.length > NOTE_MAX) return { errors: { note: `Please keep the note under ${NOTE_MAX} characters.` } };
  return { ok: { topicId, decision, note: note || null } };
}

export const NOT_SWITCHED_ON = "Lesson review is not switched on yet.";

/**
 * True when the database does not have the review migration yet: undefined column (42703) or missing function
 * (PGRST202 from PostgREST, 42883 from Postgres).
 */
export const isNotSwitchedOn = (error: { code?: string } | null) => ["42703", "PGRST202", "42883"].includes(error?.code ?? "");

/** review_topic's error in plain words. */
export function reviewErrorText(message: string): string {
  const m = /has (\d+) practice questions .* and (\d+) topic test questions/.exec(message);
  if (m) {
    return `This topic cannot be approved yet. It has ${m[1]} practice questions (it needs at least 12) and ${m[2]} test questions (it needs exactly 10).`;
  }
  if (message.includes("not a reviewer")) return "Lesson review is not turned on for you, so nothing was changed.";
  if (message.includes("no draft lessons")) return "There is nothing waiting for review in this topic. It may already have been decided.";
  return "Something went wrong. Nothing was changed; please try again.";
}
