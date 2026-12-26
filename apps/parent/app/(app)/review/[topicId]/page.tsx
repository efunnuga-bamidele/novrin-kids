import { Suspense } from "react";
import Link from "next/link";
import { notFound } from "next/navigation";
import Markdown from "react-markdown";
import remarkGfm from "remark-gfm";
import { requireParent } from "@/lib/dal";
import { loadCanReview } from "@/lib/queries";
import { UUID_RE } from "@/lib/requests";
import { describeCounts, isCorrectOption, reviewHref, topicState } from "@/lib/review";
import { ActionForm } from "@/components/ActionForm";
import { NotReviewer, NotSwitchedOn } from "../NotReviewer";
import { reviewTopic } from "../actions";

type Params = PageProps<"/review/[topicId]">;

export default function ReviewTopicPage({ params, searchParams }: Params) {
  return (
    <Suspense fallback={<p className="muted">Loading…</p>}><ReviewTopic params={params} searchParams={searchParams} /></Suspense>
  );
}

const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

/** Lesson text is markdown from the lesson files; raw HTML in it is not rendered (react-markdown's default). */
const Body = ({ text }: { text: string }) => <div className="lesson-body"><Markdown remarkPlugins={[remarkGfm]}>{text}</Markdown></div>;

async function ReviewTopic({ params, searchParams }: { params: Params["params"]; searchParams: Params["searchParams"] }) {
  const [{ topicId }, sp] = await Promise.all([params, searchParams]);
  if (!UUID_RE.test(topicId)) notFound();
  const { supabase, parent } = await requireParent();
  const cls = one(sp.class);
  const subjectId = one(sp.subject);
  const back = <Link href={reviewHref(cls, subjectId)} className="back">‹ Back to review</Link>;
  const can = await loadCanReview(supabase, parent.id);
  if (!can) return <>{back}<h1>Review lessons</h1>{can === null ? <NotSwitchedOn /> : <NotReviewer />}</>;

  const [topic, lessons, questions] = await Promise.all([
    supabase.from("topic").select("id, subject_id, term, week, title").eq("id", topicId).maybeSingle(),
    supabase.from("lesson").select("id, ord, title, body, status, review_note").eq("topic_id", topicId).order("ord"),
    supabase.from("question").select("id, kind, body, options, answer, explanation, is_topic_test, status")
      .eq("topic_id", topicId).order("is_topic_test").order("ord").order("id"),
  ]);
  if (topic.error) throw new Error(topic.error.message);
  if (lessons.error) throw new Error(lessons.error.message);
  if (questions.error) throw new Error(questions.error.message);
  if (!topic.data) notFound();
  const subject = await supabase.from("subject").select("name, class_level").eq("id", topic.data.subject_id).maybeSingle();
  if (subject.error) throw new Error(subject.error.message);

  // Show what is waiting if anything is; otherwise what the children see; otherwise the rejected version.
  const state = topicState(lessons.data.map((l) => l.status));
  const shown = state === "waiting" ? "draft" : state ?? "draft";
  const notes = lessons.data.filter((l) => l.status === shown);
  const qs = questions.data.filter((q) => q.status === shown);
  const practice = qs.filter((q) => !q.is_topic_test);
  const test = qs.filter((q) => q.is_topic_test);
  const hidden = (
    <>
      <input type="hidden" name="topic" value={topicId} />
      <input type="hidden" name="class" value={cls ?? subject.data?.class_level ?? ""} />
      <input type="hidden" name="subject" value={subjectId ?? topic.data.subject_id} />
    </>
  );

  return (
    <>
      {back}
      <h1>{topic.data.title}</h1>
      <p className="muted">
        {subject.data ? `${subject.data.class_level} ${subject.data.name} · ` : ""}Term {topic.data.term}, week {topic.data.week}
        {state === "waiting" && ` · ${describeCounts({ notes: notes.length, practice: practice.length, test: test.length })}`}
      </p>
      {state === "approved" && <p className="notice" role="status">This topic is approved. Children can see it as shown below.</p>}
      {state === "rejected" && (
        <p className="notice warn" role="status">
          This topic was rejected{notes[0]?.review_note ? `: “${notes[0].review_note}”` : "."} A new draft will appear here when it is ready.
        </p>
      )}
      {state === null && <div className="card"><p className="muted">This topic has no lessons yet.</p></div>}

      {notes.length > 0 && <h2>Notes</h2>}
      {notes.map((l) => (
        <section key={l.id} className="card">
          <h3>{l.ord}. {l.title}</h3>
          <Body text={l.body} />
        </section>
      ))}
      <Questions title="Practice questions" list={practice} />
      <Questions title="Topic test" list={test} />

      {state === "waiting" && (
        <>
          <h2>Your decision</h2>
          <ActionForm action={reviewTopic} submitLabel="Approve topic">
            {hidden}
            <input type="hidden" name="decision" value="approved" />
            <p>Approving lets the children see these notes and questions.</p>
          </ActionForm>
          <ActionForm action={reviewTopic} submitLabel="Reject" submitClassName="btn danger-outline">
            {hidden}
            <input type="hidden" name="decision" value="rejected" />
            <label htmlFor="note">What needs to change?</label>
            <textarea id="note" name="note" required maxLength={1000} placeholder="For example: question 3 has the wrong answer." />
          </ActionForm>
        </>
      )}
    </>
  );
}

type Q = { id: string; kind: string; body: string; options: string[] | null; answer: string; explanation: string | null };

function Questions({ title, list }: { title: string; list: Q[] }) {
  if (list.length === 0) return null;
  return (
    <>
      <h2>{title} ({list.length})</h2>
      {list.map((q, i) => (
        <section key={q.id} className="card">
          <h3>Question {i + 1}</h3>
          <Body text={q.body} />
          {q.kind === "objective" && Array.isArray(q.options) ? (
            <ol className="options">
              {q.options.map((o) => {
                const correct = isCorrectOption(o, q.answer);
                return <li key={o} className={correct ? "correct" : undefined}>{o}{correct && " ✓ correct answer"}</li>;
              })}
            </ol>
          ) : <p><strong>Model answer:</strong> {q.answer}</p>}
          {q.explanation && <div className="explanation"><strong>Why:</strong> {q.explanation}</div>}
        </section>
      ))}
    </>
  );
}
