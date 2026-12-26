import { Suspense } from "react";
import Link from "next/link";
import { requireParent } from "@/lib/dal";
import { contentReport, decidedLabel, describeDetail, kindLabel, timeAgo } from "@/lib/requests";
import { SubmitButton } from "@/components/ActionForm";
import { Notice } from "@/components/Notice";
import { decideRequest } from "./actions";

export default function RequestsPage({ searchParams }: PageProps<"/requests">) {
  return (
    <>
      <h1>Requests</h1>
      <Suspense fallback={<p className="muted">Loading requests…</p>}><Requests searchParams={searchParams} /></Suspense>
    </>
  );
}

async function Requests({ searchParams }: { searchParams: PageProps<"/requests">["searchParams"] }) {
  const sp = await searchParams;
  const { supabase } = await requireParent();
  const [children, pending, decided] = await Promise.all([
    supabase.from("child").select("id, name"),
    supabase.from("request").select("id, child_id, kind, detail, created_at").eq("status", "pending").order("created_at"),
    supabase.from("request").select("id, child_id, kind, detail, status, created_at, decided_at")
      .neq("status", "pending").order("decided_at", { ascending: false }).limit(20),
  ]);
  if (children.error) throw new Error(children.error.message);
  if (pending.error) throw new Error(pending.error.message);
  if (decided.error) throw new Error(decided.error.message);
  const name = new Map(children.data.map((c) => [c.id, c.name]));
  // Titles of the topics that "This looks wrong" reports point at.
  const topicIds = [...new Set([...pending.data, ...decided.data].filter((r) => r.kind === "content_report")
    .map((r) => contentReport(r.detail).topicId).filter((id): id is string => !!id))];
  const topics = topicIds.length ? await supabase.from("topic").select("id, title").in("id", topicIds) : null;
  if (topics?.error) throw new Error(topics.error.message);
  const topicTitle = new Map((topics?.data ?? []).map((t) => [t.id, t.title]));
  const now = new Date();

  return (
    <>
      <Notice code={sp.notice} />
      <div className="section-head"><h2>Waiting for you</h2></div>
      {pending.data.length === 0 && <div className="card"><p className="muted">No requests waiting.</p></div>}
      {pending.data.map((r) => {
        const child = name.get(r.child_id) ?? "Child";
        const detail = describeDetail(r.kind, r.detail);
        return (
          <section key={r.id} className="card">
            <div className="request-head">
              <span className="avatar" aria-hidden="true">{child.trim().charAt(0).toUpperCase()}</span>
              <div className="card-title">
                <strong>{child}: {kindLabel(r.kind)}</strong>
              </div>
              <span className="time">{timeAgo(r.created_at, now)}</span>
            </div>
            {detail && <p className="request-detail">{detail}</p>}
            {r.kind === "content_report" && <ReportTopic topicId={contentReport(r.detail).topicId} title={topicTitle} />}
            <form action={decideRequest} className="split">
              <input type="hidden" name="id" value={r.id} />
              {r.kind === "content_report" ? <SubmitButton name="decision" value="approve" label="Mark as dealt with" /> : (
                <>
                  <SubmitButton name="decision" value="approve" label="Approve" />
                  <SubmitButton name="decision" value="deny" label="Deny" className="btn secondary" />
                </>
              )}
            </form>
          </section>
        );
      })}

      <div className="section-head"><h2>Recently decided</h2></div>
      {decided.data.length === 0 ? <p className="muted">Nothing decided yet.</p> : (
        <ul className="list card flush">
          {decided.data.map((r) => {
            const detail = describeDetail(r.kind, r.detail);
            return (
              <li key={r.id} className="list-row">
                <span className="list-main">
                  <span>{name.get(r.child_id) ?? "Child"}: {kindLabel(r.kind)}</span>
                  <span className="muted">
                    {detail}{detail ? " · " : ""}asked {timeAgo(r.created_at, now)}
                    {r.decided_at ? `, decided ${timeAgo(r.decided_at, now)}` : ""}
                  </span>
                </span>
                <span className={r.status === "approved" ? "status ok" : "status muted"}>{decidedLabel(r.kind, r.status)}</span>
              </li>
            );
          })}
        </ul>
      )}
    </>
  );
}

/** Which topic a "This looks wrong" report is about, with a link to see it on the Review page. */
function ReportTopic({ topicId, title }: { topicId: string | null; title: Map<string, string> }) {
  if (!topicId) return null;
  return (
    <p>
      {title.get(topicId) ?? "The topic"}: <Link href={`/review/${topicId}`}>see the lesson</Link>
    </p>
  );
}
