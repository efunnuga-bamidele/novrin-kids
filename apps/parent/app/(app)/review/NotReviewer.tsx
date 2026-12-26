import { NOT_SWITCHED_ON } from "@/lib/review";

/** What a parent who is not a reviewer sees on the Review pages. */
export function NotReviewer() {
  return (
    <div className="card">
      <p>Lesson review is turned on for the parent who checks lessons. Ask the family&apos;s admin to turn it on.</p>
    </div>
  );
}

/** Shown until the review migration is applied to the database. */
export function NotSwitchedOn() {
  return (
    <div className="card">
      <p>{NOT_SWITCHED_ON}</p>
    </div>
  );
}
