import "server-only";
import type { requireParent } from "@/lib/dal";
import { CURRICULUM_ID } from "@/lib/child-form";
import { isNotSwitchedOn } from "@/lib/review";

type Client = Awaited<ReturnType<typeof requireParent>>["supabase"];

/** Class ladder and every subject of the curriculum, for the child form and the curriculum browser. */
export async function loadClassesAndSubjects(supabase: Client) {
  const [levels, subjects] = await Promise.all([
    supabase.from("class_level").select("code, name, ord").order("ord"),
    supabase.from("subject").select("id, class_level, code, name, category, choose_group").eq("curriculum_id", CURRICULUM_ID).order("name"),
  ]);
  if (levels.error) throw new Error(levels.error.message);
  if (subjects.error) throw new Error(subjects.error.message);
  return { classLevels: levels.data, subjects: subjects.data };
}

/**
 * True when this parent may review lessons (parent.can_review, set only by the project owner); null when the database
 * does not have lesson review yet.
 */
export async function loadCanReview(supabase: Client, parentId: string): Promise<boolean | null> {
  const { data, error } = await supabase.from("parent").select("can_review").eq("id", parentId).maybeSingle();
  if (isNotSwitchedOn(error)) return null;
  if (error) throw new Error(error.message);
  return !!data?.can_review;
}

const PAGE = 1000;  // PostgREST returns at most this many rows per request, so longer lists are read page by page.

/** The topics of one subject with the status of each lesson and draft question (reviewers can read every status). */
export async function loadReviewRows(supabase: Client, subjectId: string) {
  const topics = await supabase.from("topic").select("id, term, week, ord, title").eq("subject_id", subjectId);
  if (topics.error) throw new Error(topics.error.message);
  const ids = topics.data.map((t) => t.id);
  if (ids.length === 0) return { topics: [], lessons: [], questions: [] };
  const lessons = [];
  for (let from = 0; ; from += PAGE) {
    const r = await supabase.from("lesson").select("topic_id, status").in("topic_id", ids).order("id").range(from, from + PAGE - 1);
    if (r.error) throw new Error(r.error.message);
    lessons.push(...r.data);
    if (r.data.length < PAGE) break;
  }
  const questions = [];
  for (let from = 0; ; from += PAGE) {
    const r = await supabase.from("question").select("topic_id, status, is_topic_test").in("topic_id", ids).eq("status", "draft")
      .order("is_topic_test").order("ord").order("id").range(from, from + PAGE - 1);
    if (r.error) throw new Error(r.error.message);
    questions.push(...r.data);
    if (r.data.length < PAGE) break;
  }
  return { topics: topics.data, lessons, questions };
}
