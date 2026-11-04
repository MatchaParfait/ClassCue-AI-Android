import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Folder, Video } from "../types";

const repository = vi.hoisted(() => ({
  list: vi.fn(), moveVideo: vi.fn(), createFolder: vi.fn(), renameFolder: vi.fn(),
  deleteFolder: vi.fn(), renameVideo: vi.fn(), removeVideo: vi.fn(),
}));
vi.mock("../native", () => ({ libraryRepository: repository }));
import { LibraryView } from "./LibraryView";

const video: Video = {
  id: "video-synthetic", name: "合成课程", durationMs: 60000, size: 100,
  hash: "synthetic", folderId: null, addedAt: 1, subtitleCount: 4, markerCount: 2,
  positionMs: 5000, available: true, copied: false, thumbnailUrl: null,
};
const folder: Folder = { id: "folder-synthetic", name: "复习分组", parentId: null };
let root: Root;
let container: HTMLDivElement;
const hitTestDescriptor = Object.getOwnPropertyDescriptor(document, "elementFromPoint");
const properties = () => ({
  folderId: null as string | null, onFolder: vi.fn(), onParent: vi.fn(),
  onOpen: vi.fn(), onImport: vi.fn(), onSend: vi.fn(), refreshKey: 0,
});

function rect(x: number, y: number, width: number, height: number) {
  return { x, y, left: x, top: y, right: x + width, bottom: y + height, width, height, toJSON() {} };
}
beforeEach(() => {
  (globalThis as any).IS_REACT_ACT_ENVIRONMENT = true;
  vi.clearAllMocks();
  vi.useFakeTimers();
  vi.spyOn(HTMLElement.prototype, "getBoundingClientRect").mockImplementation(function (this: HTMLElement) {
    if (this.classList.contains("folder-row")) return rect(0, 120, 320, 64);
    if (this.classList.contains("folder-drop-path")) return rect(0, 50, 110, 48);
    if (this.classList.contains("video-item")) return rect(0, 240, 320, 340);
    if (this.classList.contains("thumbnail-button")) return rect(0, 240, 320, 180);
    return rect(0, 0, 800, 900);
  });
  repository.list.mockImplementation(async (id: string | null) => id === null
    ? { videos: [structuredClone(video)], folders: [folder], breadcrumbs: [] }
    : { videos: [], folders: [], breadcrumbs: [folder] });
  repository.moveVideo.mockResolvedValue({});
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  Object.defineProperty(document, "elementFromPoint", { configurable: true, value: vi.fn((x: number, y: number) => {
    const targets = [...container.querySelectorAll<HTMLElement>(".folder-drop-path"), ...container.querySelectorAll<HTMLElement>(".folder-row")];
    return targets.find(item => {
      const bounds = item.getBoundingClientRect();
      return x >= bounds.left && x <= bounds.right && y >= bounds.top && y <= bounds.bottom;
    }) ?? container.querySelector(".library");
  }) });
});
afterEach(async () => {
  await act(async () => { root.unmount(); await vi.advanceTimersByTimeAsync(100); });
  container.remove(); vi.restoreAllMocks(); vi.useRealTimers();
  if (hitTestDescriptor) Object.defineProperty(document, "elementFromPoint", hitTestDescriptor);
  else Reflect.deleteProperty(document, "elementFromPoint");
});
async function render(props = properties()) {
  await act(async () => { root.render(<LibraryView {...props} />); });
  return props;
}
function cover() { return container.querySelector<HTMLButtonElement>(".thumbnail-button")!; }
function touch(target: EventTarget, type: string, x = 100, y = 300) {
  const point = { identifier: 1, clientX: x, clientY: y, target };
  const event = new TouchEvent(type, { bubbles: true, cancelable: true });
  Object.defineProperties(event, {
    touches: { value: type === "touchend" || type === "touchcancel" ? [] : [point] },
    changedTouches: { value: [point] },
  });
  target.dispatchEvent(event);
}
async function hold() {
  act(() => touch(cover(), "touchstart"));
  await act(async () => { await vi.advanceTimersByTimeAsync(460); });
}
async function moveTo(x = 100, y = 150) {
  await act(async () => touch(cover(), "touchmove", x, y));
}
async function drop(x = 100, y = 150) {
  await moveTo(x, y);
  await act(async () => touch(cover(), "touchend", x, y));
}

describe("library touch drag", () => {
  it("keeps a normal tap opening the video", async () => {
    const props = await render();
    act(() => { touch(cover(), "touchstart"); touch(cover(), "touchend"); cover().click(); });
    expect(props.onOpen).toHaveBeenCalledWith(video.id);
    expect(repository.moveVideo).not.toHaveBeenCalled();
  });
  it("moves into the highlighted folder once, without opening the video", async () => {
    const props = await render();
    const oldCover = cover();
    await hold(); await moveTo();
    expect(container.querySelector(".folder-row.drop-over")).not.toBeNull();
    expect(container.querySelector(".video-is-dragging")).not.toBeNull();
    await drop();
    act(() => oldCover.click());
    expect(repository.moveVideo).toHaveBeenCalledTimes(1);
    expect(repository.moveVideo).toHaveBeenCalledWith(video.id, folder.id);
    expect(props.onOpen).not.toHaveBeenCalled();
    expect(container.querySelector(".video-item")).toBeNull();
    expect(container.textContent).toContain("已移到“复习分组”");
  });
  it("preserves scrolling when movement precedes the hold delay", async () => {
    await render();
    act(() => touch(cover(), "touchstart"));
    await moveTo(100, 270);
    await act(async () => { await vi.advanceTimersByTimeAsync(500); });
    await drop();
    expect(container.querySelector(".video-is-dragging")).toBeNull();
    expect(repository.moveVideo).not.toHaveBeenCalled();
  });
  it.each(["touchcancel", "back", "blur", "hidden", "resize", "pagehide"])("cancels on %s without saving", async signal => {
    await render(); await hold(); await moveTo();
    await act(async () => {
      if (signal === "touchcancel") touch(cover(), signal);
      else if (signal === "back") {
        const back = new Event("classcue-back", { cancelable: true });
        window.dispatchEvent(back);
        expect(back.defaultPrevented).toBe(true);
      } else if (signal === "hidden") {
        const hidden = vi.spyOn(document, "hidden", "get").mockReturnValue(true);
        document.dispatchEvent(new Event("visibilitychange"));
        hidden.mockRestore();
      } else window.dispatchEvent(new Event(signal));
    });
    expect(container.querySelector(".video-is-dragging")).toBeNull();
    expect(repository.moveVideo).not.toHaveBeenCalled();
  });
  it("cancels when a second finger touches the screen", async () => {
    await render(); await hold(); await moveTo();
    await act(async () => {
      const event = new TouchEvent("touchstart", { bubbles: true, cancelable: true });
      Object.defineProperty(event, "touches", { value: [
        { identifier: 1, clientX: 100, clientY: 150 },
        { identifier: 2, clientX: 110, clientY: 160 },
      ] });
      cover().dispatchEvent(event);
    });
    expect(container.querySelector(".video-is-dragging")).toBeNull();
    expect(repository.moveVideo).not.toHaveBeenCalled();
  });
  it("cancels a pending hold on back before it can pick up a video", async () => {
    await render();
    act(() => touch(cover(), "touchstart"));
    await act(async () => {
      const back = new Event("classcue-back", { cancelable: true });
      window.dispatchEvent(back);
      expect(back.defaultPrevented).toBe(true);
      await vi.advanceTimersByTimeAsync(500);
    });
    expect(container.querySelector(".video-is-dragging")).toBeNull();
    expect(repository.moveVideo).not.toHaveBeenCalled();
  });
  it("does not treat an empty area or current folder as a destination", async () => {
    await render(); await hold(); await drop(500, 700);
    expect(repository.moveVideo).not.toHaveBeenCalled();
    await act(async () => { await vi.advanceTimersByTimeAsync(60); });
    await hold(); await drop(50, 75);
    expect(repository.moveVideo).not.toHaveBeenCalled();
  });
  it("does not drop into a folder obscured by the sticky root path", async () => {
    const original = vi.mocked(HTMLElement.prototype.getBoundingClientRect).getMockImplementation()!;
    vi.mocked(HTMLElement.prototype.getBoundingClientRect).mockImplementation(function (this: HTMLElement) {
      return this.classList.contains("folder-row") ? rect(0, 45, 320, 64) : original.call(this);
    });
    await render(); await hold(); await moveTo(50, 75);
    expect(container.querySelector(".drop-over")).toBeNull();
    await drop(50, 75);
    expect(repository.moveVideo).not.toHaveBeenCalled();
    expect(container.querySelector(".video-item")).not.toBeNull();
  });
  it("keeps the visible parent path as the target when a folder lies underneath", async () => {
    const child = { id: "child-synthetic", name: "子分组", parentId: folder.id };
    const hidden = { id: "hidden-synthetic", name: "被遮挡分组", parentId: child.id };
    repository.list.mockResolvedValue({ videos: [{ ...video, folderId: child.id }], folders: [hidden], breadcrumbs: [folder, child] });
    const original = vi.mocked(HTMLElement.prototype.getBoundingClientRect).getMockImplementation()!;
    vi.mocked(HTMLElement.prototype.getBoundingClientRect).mockImplementation(function (this: HTMLElement) {
      if (this.classList.contains("folder-row")) return rect(100, 45, 320, 64);
      if (this.classList.contains("folder-drop-path") && this.textContent === folder.name) return rect(120, 50, 110, 48);
      if (this.classList.contains("folder-drop-path") && this.textContent === child.name) return rect(240, 50, 110, 48);
      return original.call(this);
    });
    await render({ ...properties(), folderId: child.id }); await hold(); await drop(170, 75);
    expect(repository.moveVideo).toHaveBeenCalledTimes(1);
    expect(repository.moveVideo).toHaveBeenCalledWith(video.id, folder.id);
  });
  it("can move a video from a child folder back to the root path", async () => {
    repository.list.mockResolvedValue({ videos: [{ ...video, folderId: folder.id }], folders: [], breadcrumbs: [folder] });
    await render({ ...properties(), folderId: folder.id });
    await hold(); await drop(50, 75);
    expect(repository.moveVideo).toHaveBeenCalledTimes(1);
    expect(repository.moveVideo).toHaveBeenCalledWith(video.id, null);
  });
  it("keeps the original entry and reports a failed save", async () => {
    repository.moveVideo.mockRejectedValue(new Error("目标分组不存在"));
    await render(); await hold(); await drop();
    expect(container.querySelector(".video-item")).not.toBeNull();
    expect(container.querySelector('[role="alert"]')?.textContent).toContain("目标分组不存在");
    expect(container.querySelector(".drop-over")).toBeNull();
  });
  it("locks repeat moves until the current save completes", async () => {
    let complete!: () => void;
    repository.moveVideo.mockReturnValue(new Promise<void>(resolve => { complete = resolve; }));
    await render(); await hold(); await drop();
    expect(cover().disabled).toBe(true);
    expect(repository.moveVideo).toHaveBeenCalledTimes(1);
    await act(async () => complete());
    expect(container.querySelector(".video-item")).toBeNull();
  });
  it("retains the menu move alternative for keyboard and accessibility users", async () => {
    await render();
    act(() => container.querySelector<HTMLButtonElement>(".item-menu > button")!.click());
    await act(async () => {
      [...container.querySelectorAll<HTMLButtonElement>(".menu-items button")].find(button => button.textContent === "移到分组")!.click();
    });
    expect(container.querySelector('[role="dialog"]')).not.toBeNull();
    const select = container.querySelector<HTMLSelectElement>('.modal select')!;
    act(() => { select.value = folder.id; select.dispatchEvent(new Event("change", { bubbles: true })); });
    await act(async () => {
      [...container.querySelectorAll<HTMLButtonElement>(".modal-actions button")].find(button => button.textContent === "确认")!.click();
    });
    expect(repository.moveVideo).toHaveBeenCalledWith(video.id, folder.id);
  });
});
