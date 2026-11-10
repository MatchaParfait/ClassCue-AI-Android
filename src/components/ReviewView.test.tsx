import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Study } from "../types";

const native = vi.hoisted(() => ({
  get: vi.fn(), subtitles: vi.fn(), updateMarker: vi.fn(), createMarker: vi.fn(), save: vi.fn(), addListener: vi.fn(),
  state: null as null | ((value: { isActive: boolean }) => void),
}));
vi.mock("../native", () => ({
  isAndroid: true, isPreview: false,
  mediaAccess: { url: (id: string) => `/__classcue_media/${id}` },
  progressRepository: { save: native.save },
  studyRepository: { get: native.get, subtitles: native.subtitles, updateMarker: native.updateMarker, createMarker: native.createMarker },
}));
vi.mock("@capacitor/app", () => ({ App: { addListener: native.addListener } }));
vi.mock("@tanstack/react-virtual", () => ({
  useVirtualizer: (options: { count: number; getItemKey: (index: number) => string | number }) => ({
    getTotalSize: () => options.count * 100,
    getVirtualItems: () => Array.from({ length: options.count }, (_, index) => ({ index, key: options.getItemKey(index), start: index * 100 })),
    measureElement: () => {}, scrollToIndex: () => {}, scrollToOffset: () => {},
  }),
}));
import { ReviewView } from "./ReviewView";

const study: Study = {
  video: { id: "synthetic", name: "合成课程", durationMs: 30000, size: 20, hash: "synthetic-only", folderId: null, addedAt: 0, subtitleCount: 3, markerCount: 1, positionMs: 4000, available: true, copied: false, thumbnailUrl: null },
  markers: [{ id: "marker-a", start_ms: 10000, end_ms: 20000, title: "合成考点", note: "", source_quote: "合成引用", trigger_phrase: "", confidence: 1, analysis_mode: "medium_recall", user_start_ms: null, importance: "standard", excluded: false }],
  runs: [{ mode: "medium_recall", name: "平衡重点", count: 1 }, { mode: "custom_empty", name: "零考点方案", count: 0 }],
};
let container: HTMLDivElement;
let root: Root;
const props = () => ({ videoId: "synthetic", navigationToken: 1, subtitleSize: 24, panelOpen: true, transcriptOpen: false,
  onName: vi.fn(), onSubtitleSize: vi.fn(), onReassociate: vi.fn().mockResolvedValue(true), onError: vi.fn() });
beforeEach(() => {
  (globalThis as any).IS_REACT_ACT_ENVIRONMENT = true;
  const storage = new Map<string, string>();
  vi.stubGlobal("localStorage", {
    getItem: (key: string) => storage.get(key) ?? null,
    setItem: (key: string, value: string) => storage.set(key, value),
    removeItem: (key: string) => storage.delete(key), clear: () => storage.clear(),
  });
  vi.clearAllMocks();
  native.get.mockResolvedValue(structuredClone(study));
  native.subtitles.mockImplementation(async (_id, offset) => ({ total: 3, subtitles: offset === 0
    ? [{ id: 1, start_ms: 0, end_ms: 1000, text: "合成一" }, { id: 2, start_ms: 1000, end_ms: 2000, text: "合成二" }]
    : [{ id: 3, start_ms: 2000, end_ms: 3000, text: "合成三" }] }));
  native.updateMarker.mockResolvedValue({});
  native.save.mockResolvedValue({});
  native.addListener.mockImplementation(async (_name, callback) => { native.state = callback; return { remove: async () => {} }; });
  vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue(undefined);
  vi.spyOn(HTMLMediaElement.prototype, "pause").mockImplementation(() => {});
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
});
afterEach(() => { if (root) act(() => root.unmount()); container?.remove(); vi.restoreAllMocks(); vi.unstubAllGlobals(); vi.useRealTimers(); });
async function render(value = props()) { await act(async () => { root.render(<ReviewView {...value} />); }); return value; }
function ready(time = 9.25) {
  const video = container.querySelector("video")!;
  Object.defineProperty(video, "readyState", { configurable: true, value: 1 });
  Object.defineProperty(video, "duration", { configurable: true, value: 30 });
  video.currentTime = time;
  return video;
}
function button(label: string) { return container.querySelector<HTMLButtonElement>(`button[aria-label="${label}"]`)!; }

describe("offline review composition", () => {
  it("reads every native subtitle page without a Windows service", async () => {
    await render({ ...props(), transcriptOpen: true });
    expect(native.subtitles).toHaveBeenCalledWith("synthetic", 0, 1000);
    expect(native.subtitles).toHaveBeenCalledWith("synthetic", 2, 1000);
    expect(container.textContent).toContain("合成三");
    expect(container.querySelector("video")?.getAttribute("src")).toBe("/__classcue_media/synthetic");
  });
  it("shows only floating captions by default and opens the full transcript on demand", async () => {
    const value = await render();
    const video = ready();
    video.currentTime = 1.5;
    act(() => video.dispatchEvent(new Event("timeupdate")));
    expect(container.querySelector(".video-subtitle")?.textContent).toBe("合成二");
    expect(container.querySelector(".review-main > .subtitle-section")).toBeNull();
    expect(container.querySelector(".subtitle-list")).toBeNull();
    await act(async () => { root.render(<ReviewView {...value} transcriptOpen />); });
    expect(container.querySelector(".review-data .subtitle-list")).not.toBeNull();
    expect(container.textContent).toContain("合成三");
    expect(container.querySelector("video")).toBe(video);
    expect(native.get).toHaveBeenCalledTimes(1);
    await act(async () => { root.render(<ReviewView {...value} panelOpen={false} />); });
    expect(container.querySelector(".review-layout")?.classList.contains("panel-collapsed")).toBe(true);
    expect(container.querySelector("video")).toBe(video);
  });
  it("adapts nullable jump-time writes to the established native contract", async () => {
    await render();
    await act(async () => { container.querySelector<HTMLButtonElement>(".marker-main")!.click(); });
    ready(2.345);
    await act(async () => { button("调整跳转时间：合成考点").click(); });
    await act(async () => { [...container.querySelectorAll("button")].find(item => item.textContent === "保存当前播放位置")!.click(); });
    expect(native.updateMarker).toHaveBeenLastCalledWith("marker-a", { userStartMs: 2000 });
    await act(async () => { button("调整跳转时间：合成考点").click(); });
    await act(async () => { [...container.querySelectorAll("button")].find(item => item.textContent === "恢复原始时间")!.click(); });
    expect(native.updateMarker).toHaveBeenLastCalledWith("marker-a", { userStartMs: null });
  });
  it("persists importance and exclusion only after local writes succeed", async () => {
    await render();
    await act(async () => { container.querySelector<HTMLButtonElement>(".marker-main")!.click(); });
    await act(async () => { button("重要").click(); });
    expect(native.updateMarker).toHaveBeenLastCalledWith("marker-a", { importance: "important" });
    expect(button("重要").getAttribute("aria-pressed")).toBe("true");
    await act(async () => { button("移除考点：合成考点").click(); });
    expect(native.updateMarker).toHaveBeenLastCalledWith("marker-a", { excluded: true });
    expect(container.querySelector(".marker-main")).toBeNull();
    await act(async () => { [...container.querySelectorAll("button")].find(item => item.textContent === "撤销")!.click(); });
    expect(native.updateMarker).toHaveBeenLastCalledWith("marker-a", { excluded: false });
    expect(container.querySelector(".marker-main")).not.toBeNull();
  });
  it("retains viewed UI state through a remount without writing it into imported data", async () => {
    await render(); ready();
    await act(async () => { container.querySelector<HTMLButtonElement>(".marker-main")!.click(); });
    expect(JSON.parse(localStorage.getItem("classcue-viewed:synthetic")!)).toEqual(["marker-a"]);
    act(() => root.unmount());
    root = createRoot(container);
    await render();
    expect(container.querySelector(".marker-item")?.classList.contains("viewed")).toBe(true);
    expect(native.updateMarker).not.toHaveBeenCalled();
  });
  it("saves every five seconds and on native background, then pauses", async () => {
    vi.useFakeTimers(); await render(); ready();
    await act(async () => { await vi.advanceTimersByTimeAsync(5000); });
    expect(native.save).toHaveBeenCalledWith("synthetic", 9250);
    await act(async () => { native.state?.({ isActive: false }); });
    expect(native.save).toHaveBeenCalledWith("synthetic", 9250);
    expect(HTMLMediaElement.prototype.pause).toHaveBeenCalled();
    await act(async () => { window.dispatchEvent(new Event("classcue-save-progress")); });
    expect(native.save).toHaveBeenCalledTimes(3);
  });
  it("reloads the same video after an import navigation token changes", async () => {
    const value = await render();
    native.get.mockResolvedValue({ ...structuredClone(study), video: { ...study.video, name: "刷新后的合成课程" } });
    await act(async () => { root.render(<ReviewView {...value} navigationToken={2} />); });
    expect(native.get).toHaveBeenCalledTimes(2);
    expect(value.onName).toHaveBeenLastCalledWith("刷新后的合成课程");
  });
  it("retains zero-result schemes without an AI or retry-analysis entry", async () => {
    await render();
    await act(async () => {
      const select = container.querySelector<HTMLSelectElement>('select[aria-label="考点方案"]')!;
      select.value = "custom_empty"; select.dispatchEvent(new Event("change", { bubbles: true }));
    });
    expect(container.textContent).toContain("此方案没有考点");
    expect(container.textContent).not.toContain("识别");
    expect(container.textContent).not.toContain("AI");
  });
  it("reports failed durable progress writes instead of claiming success", async () => {
    const value = await render(); ready();
    native.save.mockRejectedValue(new Error("合成存储失败"));
    await act(async () => { window.dispatchEvent(new Event("classcue-save-progress")); });
    expect(value.onError).toHaveBeenCalledWith(expect.stringContaining("播放进度保存失败"));
  });
  it("does not reset the media element when reassociation is cancelled", async () => {
    const value = await render();
    const video = ready();
    Object.defineProperty(video, "error", { configurable: true, value: { code: 2 } });
    act(() => video.dispatchEvent(new Event("error")));
    value.onReassociate.mockResolvedValue(false);
    await act(async () => { [...container.querySelectorAll("button")].find(item => item.textContent === "重新关联视频")!.click(); });
    expect(container.querySelector("video")).toBe(video);
    expect(native.get).toHaveBeenCalledTimes(1);
  });
  it("rejects an incomplete subtitle page without an endless fetch loop", async () => {
    native.subtitles.mockResolvedValue({ total: 3, subtitles: [] });
    await render();
    expect(native.subtitles).toHaveBeenCalledTimes(1);
    expect(container.textContent).toContain("字幕读取不完整");
  });
  it("adds a manual question at the player position and keeps the same player", async () => {
    await render();
    const video = ready(9.25);
    native.createMarker.mockResolvedValue({ ...study.markers[0], id: "manual-question", title: "合成手动题目",
      analysis_mode: "question_extraction", origin: "manual", start_ms: 9250, end_ms: 9251 });
    await act(async () => { [...container.querySelectorAll<HTMLButtonElement>('[role="tab"]')].find(item => item.textContent === "考题")!.click(); });
    expect(container.textContent).toContain("还没有考题");
    await act(async () => { button("新增考题").click(); });
    const input = container.querySelector<HTMLTextAreaElement>('textarea[aria-label="考题标题"]')!;
    act(() => {
      Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, "value")!.set!.call(input, "合成手动题目");
      input.dispatchEvent(new Event("input", { bubbles: true }));
    });
    await act(async () => { container.querySelector("form")!.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true })); });
    expect(native.createMarker).toHaveBeenCalledWith("synthetic", "question", 9250, "合成手动题目", "");
    expect(container.querySelector('[role="dialog"]')).toBeNull();
    expect(container.querySelector(".marker-main")?.textContent).toBe("合成手动题目");
    expect(container.querySelector("video")).toBe(video);
    expect(native.get).toHaveBeenCalledTimes(1);
    await act(async () => { button("移除考题：合成手动题目").click(); });
    expect(native.updateMarker).toHaveBeenLastCalledWith("manual-question", { excluded: true });
    await act(async () => { [...container.querySelectorAll("button")].find(item => item.textContent === "撤销")!.click(); });
    expect(native.updateMarker).toHaveBeenLastCalledWith("manual-question", { excluded: false });
  });
  it("keeps content edits open on storage failure and changes imported content only after saving", async () => {
    await render();
    act(() => container.querySelector<HTMLButtonElement>(".marker-main")!.click());
    await act(async () => { button("编辑内容：合成考点").click(); });
    const input = container.querySelector<HTMLTextAreaElement>('textarea[aria-label="考点标题"]')!;
    act(() => {
      Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, "value")!.set!.call(input, "人工修正标题");
      input.dispatchEvent(new Event("input", { bubbles: true }));
    });
    native.updateMarker.mockRejectedValueOnce(new Error("合成写入失败"));
    await act(async () => { container.querySelector("form")!.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true })); });
    expect(container.querySelector('[role="dialog"]')?.textContent).toContain("合成写入失败");
    expect(container.querySelector(".marker-main")?.textContent).toBe("合成考点");
    await act(async () => { container.querySelector("form")!.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true })); });
    expect(native.updateMarker).toHaveBeenLastCalledWith("marker-a", { title: "人工修正标题", note: "" });
    expect(container.querySelector(".marker-main")?.textContent).toBe("人工修正标题");
  });
  it("clamps added records to the study timeline when media duration has an allowed tail", async () => {
    await render();
    const video = ready(30.025);
    Object.defineProperty(video, "duration", { configurable: true, value: 30.05 });
    act(() => video.dispatchEvent(new Event("loadedmetadata")));
    video.currentTime = 30.025;
    native.createMarker.mockResolvedValue({ ...study.markers[0], id: "tail-point", title: "尾段考点" });
    await act(async () => { button("新增考点").click(); });
    const input = container.querySelector<HTMLTextAreaElement>('textarea[aria-label="考点标题"]')!;
    act(() => {
      Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, "value")!.set!.call(input, "尾段考点");
      input.dispatchEvent(new Event("input", { bubbles: true }));
    });
    await act(async () => { container.querySelector("form")!.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true })); });
    expect(native.createMarker).toHaveBeenCalledWith("synthetic", "point", 30000, "尾段考点", "");
  });
});
