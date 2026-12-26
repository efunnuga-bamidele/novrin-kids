import { beforeEach, describe, expect, it, vi } from "vitest";

// reviewTopic is a server action: stand in for redirect and the session.
const redirect = vi.fn((url: string) => { throw new Error(`REDIRECT ${url}`); });
vi.mock("next/navigation", () => ({ redirect: (u: string) => redirect(u) }));
const rpc = vi.fn();
vi.mock("@/lib/dal", () => ({ requireParent: async () => ({ supabase: { rpc }, parent: { id: "p1" } }) }));

const { reviewTopic } = await import("@/app/(app)/review/actions");
const ID = "123e4567-e89b-12d3-a456-426614174000";
const form = (o: Record<string, string>) => { const f = new FormData(); Object.entries(o).forEach(([k, v]) => f.append(k, v)); return f; };

describe("reviewTopic", () => {
  beforeEach(() => { rpc.mockReset(); redirect.mockClear(); });

  it("approves through review_topic and returns to the list with the class and subject kept", async () => {
    rpc.mockResolvedValue({ error: null });
    await expect(reviewTopic({}, form({ topic: ID, decision: "approved", class: "JSS1", subject: ID })))
      .rejects.toThrow(`REDIRECT /review?class=JSS1&subject=${ID}&notice=topic_approved`);
    expect(rpc).toHaveBeenCalledWith("review_topic", { p_topic: ID, p_decision: "approved", p_note: null });
  });

  it("does not call the database for a rejection without a note", async () => {
    const state = await reviewTopic({}, form({ topic: ID, decision: "rejected", note: "" }));
    expect(state.errors?.note).toBeTruthy();
    expect(rpc).not.toHaveBeenCalled();
  });

  it("shows the database's refusal in plain words and stays on the page", async () => {
    rpc.mockResolvedValue({ error: { message: "cannot approve: the draft has 8 practice questions (need at least 12) and 10 topic test questions (need exactly 10)" } });
    const state = await reviewTopic({}, form({ topic: ID, decision: "approved" }));
    expect(state.errors?.form).toContain("It has 8 practice questions");
    expect(redirect).not.toHaveBeenCalled();
  });

  it("says review is not switched on when the database has no review_topic yet", async () => {
    rpc.mockResolvedValue({ error: { code: "PGRST202", message: "Could not find the function public.review_topic" } });
    const state = await reviewTopic({}, form({ topic: ID, decision: "approved" }));
    expect(state.errors?.form).toBe("Lesson review is not switched on yet.");
  });
});
