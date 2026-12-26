import { Suspense } from "react";
import Link from "next/link";
import { requireParent } from "@/lib/dal";
import { loadCanReview, loadClassesAndSubjects, loadReviewRows } from "@/lib/queries";
import { describeCounts, reviewHref, summariseTopics } from "@/lib/review";
import { ChevronIcon } from "@/components/icons";
import { Notice } from "@/components/Notice";
import { NotReviewer, NotSwitchedOn } from "./NotReviewer";

export default function ReviewPage({ searchParams }: PageProps<"/review">) {
  return (
    <>
      <h1>Review lessons</h1>
      <Suspense fallback={<p className="muted">Loading…</p>}><Review searchParams={searchParams} /></Suspense>
    </>
  );
}

const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

async function Review({ searchParams }: { searchParams: PageProps<"/review">["searchParams"] }) {
  const sp = await searchParams;
  const { supabase, parent } = await requireParent();
  const can = await loadCanReview(supabase, parent.id);
  if (can === null) return <NotSwitchedOn />;
  if (!can) return <NotReviewer />;
  const { classLevels, subjects } = await loadClassesAndSubjects(supabase);

  const cls = classLevels.find((c) => c.code === one(sp.class))?.code;
  const classSubjects = cls ? subjects.filter((s) => s.class_level === cls) : [];
  const subject = classSubjects.find((s) => s.id === one(sp.subject));

  return (
    <>
      <Notice code={sp.notice} />
      <p className="muted">New lessons reach the children only after you approve them.</p>
      <h2>Class</h2>
      <div className="chips">
        {classLevels.map((c) => <Link key={c.code} href={reviewHref(c.code)} aria-current={c.code === cls}>{c.name}</Link>)}
      </div>
      {cls && (
        <>
          <h2>Subject</h2>
          <div className="chips">
            {classSubjects.map((s) => <Link key={s.id} href={reviewHref(cls, s.id)} aria-current={s.id === subject?.id}>{s.name}</Link>)}
          </div>
        </>
      )}
      {cls && subject ? <Topics cls={cls} subjectId={subject.id} name={subject.name} /> : <p className="muted">Choose a class, then a subject.</p>}
    </>
  );
}

async function Topics({ cls, subjectId, name }: { cls: string; subjectId: string; name: string }) {
  const { supabase } = await requireParent();
  const rows = await loadReviewRows(supabase, subjectId);
  const { waiting, counts } = summariseTopics(rows.topics, rows.lessons, rows.questions);

  return (
    <>
      <h2>{name}</h2>
      <div className="stats">
        <div className="stat"><span className="stat-num">{counts.waiting}</span><span className="stat-label">Waiting</span></div>
        <div className="stat"><span className="stat-num">{counts.approved}</span><span className="stat-label">Approved</span></div>
        <div className="stat"><span className="stat-num">{counts.rejected}</span><span className="stat-label">Rejected</span></div>
      </div>
      {waiting.length === 0 ? <div className="card"><p className="muted">No topics waiting for review in {name}.</p></div> : (
        <ul className="list card flush">
          {waiting.map((t) => (
            <li key={t.id}>
              <Link href={`/review/${t.id}?${new URLSearchParams({ class: cls, subject: subjectId })}`} className="list-link">
                <span className="list-num" aria-hidden="true">{t.week}</span>
                <span className="list-main">
                  <strong>{t.title}</strong>
                  <span className="muted">Term {t.term}, week {t.week} · {describeCounts(t)}</span>
                </span>
                <ChevronIcon size={20} />
              </Link>
            </li>
          ))}
        </ul>
      )}
    </>
  );
}
