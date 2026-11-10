import { describe, expect, it } from "vitest";
import { linkProgress, type LinkTask } from "./link";

describe("transfer progress", () => {
  it("keeps byte transfer separate from a committed completion receipt", () => {
    const task = { state: "receiving", bytes: 40, offer: { total_bytes: 100 } } as LinkTask;
    expect(linkProgress(task)).toBe(0.4);
    expect(linkProgress({ ...task, bytes: 200 })).toBe(1);
    expect(linkProgress({ ...task, bytes: -1 })).toBe(0);
    expect(linkProgress({ ...task, bytes: 0, state: "completed" })).toBe(1);
  });
});
