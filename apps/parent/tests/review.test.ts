import { describe, expect, it } from "vitest";
import { describeCounts, isCorrectOption, parseReview, reviewErrorText, reviewHref, summariseTopics, topicState, isNotSwitchedOn } from "@/lib/review";
import { contentReport, decidedLabel, describeDetail, kindLabel } from "@/lib/requests";
import { noticeFor } from "@/lib/notices";

const ID = "123e4567-e89b-12d3-a456-426614174000";
const form = (o: Record<string, string>) => { const f = new FormData(); Object.entries(o).forEach(([k, v]) => f.append(k, v)); return f; };
const topic = (id: string, term: number, week: number, ord = 1) => ({ id, term, week, ord, title: `Topic ${id}` });
const qs = (topic_id: string, practice: number, test: number, status = "draft") => [
  ...Array.from({ length: practice }, () => ({ topic_id, status, is_topic_test: false })),
  ...Array.from({ length: test }, () => ({ topic_id, status, is_topic_test: true })),
];

describe("topicState", () => {
  it("a draft lesson means waiting, even next to rejected ones (a redraft)", () => {
    expect(topicState(["rejected", "draft"])).toBe("waiting");
    expect(topicState(["approved"])).toBe("approved");
    expect(topicState(["rejected"])).toBe("rejected");
    expect(topicState([])).toBeNull();
  });
});

describe("summariseTopics", () => {
  it("lists waiting topics in term and week order with their draft counts, and counts every state", () => {
    const topics = [topic("b", 1, 2), topic("a", 1, 1), topic("c", 1, 3), topic("d", 1, 4), topic("e", 1, 5)];
    const lessons = [
      ...["draft", "draft", "draft", "draft"].map((status) => ({ topic_id: "b", status })),
      { topic_id: "a", status: "draft" }, { topic_id: "a", status: "rejected" },
      { topic_id: "c", status: "approved" },
      { topic_id: "d", status: "rejected" },
    ];
    const { waiting, counts } = summariseTopics(topics, lessons, [...qs("b", 15, 10), ...qs("a", 12, 9), ...qs("a", 3, 0, "rejected")]);
    expect(counts).toEqual({ waiting: 2, approved: 1, rejected: 1 });
    expect(waiting.map((t) => [t.id, t.notes, t.practice, t.test])).toEqual([["a", 1, 12, 9], ["b", 4, 15, 10]]);
  });

  it("describes the counts in words", () => {
    expect(describeCounts({ notes: 4, practice: 15, test: 10 })).toBe("4 notes · 15 practice · 10 test");
    expect(describeCounts({ notes: 1, practice: 0, test: 0 })).toBe("1 note · 0 practice · 0 test");
  });
});

describe("isCorrectOption", () => {
  it("matches the option that starts with the answer letter", () => {
    expect(isCorrectOption("B 12 apples", "B")).toBe(true);
    expect(isCorrectOption("A 10 apples", "B")).toBe(false);
    expect(isCorrectOption("c ₦500", " C ")).toBe(true);
  });
});

describe("reviewHref", () => {
  it("keeps a valid class and subject and drops anything else", () => {
    expect(reviewHref()).toBe("/review");
    expect(reviewHref("JSS1", ID, "topic_approved")).toBe(`/review?class=JSS1&subject=${ID}&notice=topic_approved`);
    expect(reviewHref("JSS1", "not-a-uuid")).toBe("/review?class=JSS1");
    expect(reviewHref("//evil.example", ID)).toBe("/review");
  });
});

describe("parseReview", () => {
  it("accepts an approval without a note", () => {
    expect(parseReview(form({ topic: ID, decision: "approved", note: "  " }))).toEqual({ ok: { topicId: ID, decision: "approved", note: null } });
  });

  it("a rejection needs a note", () => {
    expect(parseReview(form({ topic: ID, decision: "rejected", note: " " }))).toEqual({ errors: { note: expect.stringContaining("what needs to change") } });
    expect(parseReview(form({ topic: ID, decision: "rejected", note: " Q3 is wrong " }))).toEqual({ ok: { topicId: ID, decision: "rejected", note: "Q3 is wrong" } });
  });

  it("refuses a bad topic id, an unknown decision and a very long note", () => {
    expect("errors" in parseReview(form({ topic: "x", decision: "approved" }))).toBe(true);
    expect("errors" in parseReview(form({ topic: ID, decision: "maybe" }))).toBe(true);
    expect("errors" in parseReview(form({ topic: ID, decision: "rejected", note: "x".repeat(1001) }))).toBe(true);
  });
});

describe("reviewErrorText", () => {
  it("explains a draft with too few questions in plain words", () => {
    const msg = "cannot approve: the draft has 8 practice questions (need at least 12) and 10 topic test questions (need exactly 10)";
    expect(reviewErrorText(msg)).toBe("This topic cannot be approved yet. It has 8 practice questions (it needs at least 12) and 10 test questions (it needs exactly 10).");
  });

  it("explains the other refusals and never shows a raw database message", () => {
    expect(reviewErrorText("not a reviewer")).toContain("not turned on");
    expect(reviewErrorText("topic not found or has no draft lessons")).toContain("nothing waiting");
    expect(reviewErrorText("connection reset by peer")).toBe("Something went wrong. Nothing was changed; please try again.");
  });
});

describe("content_report requests", () => {
  it("are labelled 'This looks wrong' and show the child's note", () => {
    expect(kindLabel("content_report")).toBe("This looks wrong");
    expect(describeDetail("content_report", { topic_id: ID, note: "The answer to Q2 is 14" })).toBe("“The answer to Q2 is 14”");
  });

  it("read the topic and question ids only when they are uuids", () => {
    expect(contentReport({ topic_id: ID, question_id: ID, note: " wrong " })).toEqual({ topicId: ID, questionId: ID, note: "wrong" });
    expect(contentReport({ topic_id: "../x", question_id: 3 })).toEqual({ topicId: null, questionId: null, note: null });
    expect(contentReport(null)).toEqual({ topicId: null, questionId: null, note: null });
  });

  it("are shown as dealt with once decided", () => {
    expect(decidedLabel("content_report", "approved")).toBe("Dealt with");
    expect(decidedLabel("more_time", "approved")).toBe("Approved");
    expect(decidedLabel("more_time", "denied")).toBe("Denied");
  });

  it("have notices for the review and report outcomes", () => {
    expect(noticeFor("dealt_with")?.text).toBe("Marked as dealt with.");
    expect(noticeFor("topic_approved")?.error).toBe(false);
    expect(noticeFor("topic_rejected")?.error).toBe(false);
  });
});

describe("isNotSwitchedOn", () => {
  it("is true only for an undefined column or a missing function", () => {
    for (const code of ["42703", "PGRST202", "42883"]) expect(isNotSwitchedOn({ code })).toBe(true);
    for (const error of [{ code: "42501" }, { code: "P0001" }, {}, null]) expect(isNotSwitchedOn(error)).toBe(false);
  });
});
