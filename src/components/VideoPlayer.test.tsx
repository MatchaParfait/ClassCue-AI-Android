import { act, createRef } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { VideoPlayer } from "./VideoPlayer";

let container: HTMLDivElement;
let root: Root;
beforeEach(() => {
  (globalThis as any).IS_REACT_ACT_ENVIRONMENT = true;
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  vi.spyOn(HTMLMediaElement.prototype, "play").mockResolvedValue(undefined);
  vi.spyOn(HTMLMediaElement.prototype, "pause").mockImplementation(() => {});
});
afterEach(() => { act(() => root.unmount()); container.remove(); vi.restoreAllMocks(); });
function props() {
  return { videoRef: createRef<HTMLVideoElement>(), source: "/__classcue_media/synthetic", preview: false, currentTimeMs: 0, durationMs: 100000,
    initialPositionMs: 7000, subtitle: "合成字幕", subtitleSize: 24, onSubtitleSize: vi.fn(), onTime: vi.fn(), onDuration: vi.fn(), onSave: vi.fn(), onError: vi.fn() };
}
function metadata() {
  const video = container.querySelector("video")!;
  Object.defineProperty(video, "duration", { configurable: true, value: 100 });
  Object.defineProperty(video, "readyState", { configurable: true, value: 1 });
  act(() => video.dispatchEvent(new Event("loadedmetadata")));
  return video;
}
describe("isolated local media presentation", () => {
  it("waits for metadata and restores native repository progress", () => {
    const value = props();
    act(() => root.render(<VideoPlayer {...value} />));
    const video = metadata();
    expect(video.currentTime).toBe(7);
    expect(value.onDuration).toHaveBeenCalledWith(100000);
  });
  it("gives explicit navigation priority and clamps a later seek", () => {
    const value = props();
    act(() => root.render(<VideoPlayer {...value} seekRequest={{ timeMs: 0, token: 1 }} />));
    const video = metadata();
    expect(video.currentTime).toBe(0);
    act(() => root.render(<VideoPlayer {...value} seekRequest={{ timeMs: 120000, token: 2 }} />));
    expect(video.currentTime).toBe(100);
  });
  it("saves on pause and retains accessible controls after a decode failure", () => {
    const value = props();
    act(() => root.render(<VideoPlayer {...value} />));
    const video = metadata();
    Object.defineProperty(video, "error", { configurable: true, value: { code: 3 } });
    act(() => { video.dispatchEvent(new Event("pause")); video.dispatchEvent(new Event("error")); });
    expect(value.onSave).toHaveBeenCalledOnce();
    expect(value.onError).toHaveBeenCalledWith(expect.stringContaining("解码失败"));
    expect(container.querySelector('button[aria-label="播放"]')).not.toBeNull();
  });
  it("toggles subtitles without touching media playback", () => {
    const value = props();
    act(() => root.render(<VideoPlayer {...value} />));
    expect(container.querySelector(".video-subtitle")?.textContent).toBe("合成字幕");
    act(() => container.querySelector<HTMLButtonElement>('button[aria-label="字幕"]')!.click());
    expect(container.querySelector(".video-subtitle")).toBeNull();
    expect(HTMLMediaElement.prototype.play).not.toHaveBeenCalled();
  });
  it("keeps floating subtitles inside the image canvas and controls outside it", () => {
    act(() => root.render(<VideoPlayer {...props()} />));
    expect(container.querySelector(".video-canvas > video")).not.toBeNull();
    expect(container.querySelector(".video-canvas > .video-subtitle")).not.toBeNull();
    expect(container.querySelector(".video-canvas .player-controls")).toBeNull();
    expect(container.querySelector('.player-timeline input[aria-label="播放进度"]')).not.toBeNull();
  });
  it("never creates a media element or enables playback for synthetic preview", () => {
    const value = props();
    act(() => root.render(<VideoPlayer {...value} preview />));
    expect(container.querySelector("video")).toBeNull();
    expect(container.querySelector<HTMLButtonElement>('button[aria-label="播放"]')!.disabled).toBe(true);
    expect(container.textContent).toContain("无视频媒体");
  });
});
