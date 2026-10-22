import { describe, expect, it } from "vitest";
import { activeSubtitleId, captureJumpTime, filterMarkers, folderLabel, formatTime, markerJumpTime, sortVideos } from "./utils";
import type { Marker } from "./types";

const marker: Marker = { id: "a", start_ms: 10000, end_ms: 20000, title: "合成考点", note: "", source_quote: "", trigger_phrase: "", confidence: 1, analysis_mode: "medium_recall", user_start_ms: null, importance: "standard", excluded: false };
describe("Android-owned study helpers", () => {
  it("formats milliseconds, including one hour and invalid input", () => {
    expect(formatTime(65000)).toBe("1:05");
    expect(formatTime(3661000)).toBe("1:01:01");
    expect(formatTime(-1)).toBe("0:00");
    expect(formatTime(NaN)).toBe("0:00");
  });
  it("preserves a zero custom jump and keeps original order", () => {
    expect(markerJumpTime({ ...marker, user_start_ms: 0 })).toBe(0);
    expect(markerJumpTime(marker)).toBe(10000);
    const later = { ...marker, id: "b", start_ms: 30000, user_start_ms: 0 };
    expect(filterMarkers([later, marker], "medium_recall", "all", new Set()).map(item => item.id)).toEqual(["a", "b"]);
  });
  it("filters visit state independently and never includes excluded markers", () => {
    const markers = [marker, { ...marker, id: "b", excluded: true }, { ...marker, id: "c", analysis_mode: "other" }];
    expect(filterMarkers(markers, "medium_recall", "viewed", new Set(["a", "b"]))).toEqual([marker]);
    expect(filterMarkers(markers, "medium_recall", "unviewed", new Set(["a"]))).toEqual([]);
  });
  it("captures the live position with bounds and refuses non-finite values", () => {
    expect(captureJumpTime(1999, 10000)).toBe(1000);
    expect(captureJumpTime(12000, 10000)).toBe(10000);
    expect(captureJumpTime(-100, 10000)).toBe(0);
    expect(() => captureJumpTime(NaN, 10000)).toThrow();
  });
  it("uses half-open subtitle intervals, preserving gaps", () => {
    const subtitles = [{ id: 1, start_ms: 0, end_ms: 1000, text: "合成" }];
    expect(activeSubtitleId(subtitles, 0)).toBe(1);
    expect(activeSubtitleId(subtitles, 1000)).toBeNull();
  });
  it("bounds folder ancestry even for a corrupt cycle", () => {
    const folders = [{ id: "a", name: "A", parentId: "b" }, { id: "b", name: "B", parentId: "a" }];
    expect(folderLabel(folders[0], folders)).toBe("B / A");
  });
});
