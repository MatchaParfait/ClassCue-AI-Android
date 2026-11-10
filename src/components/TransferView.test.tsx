import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { deviceLink, type LinkState } from "../link";
import { TransferView } from "./TransferView";

vi.mock("../native", () => ({ libraryRepository: { list: vi.fn().mockResolvedValue({ folders: [] }) } }));
vi.mock("../link", async importOriginal => ({
  ...await importOriginal<typeof import("../link")>(),
  deviceLink: { active: vi.fn().mockResolvedValue(undefined), state: vi.fn(), execute: vi.fn() },
}));

let container: HTMLDivElement;
let root: Root;
let state: LinkState;
const close = vi.fn();
beforeEach(() => {
  (globalThis as any).IS_REACT_ACT_ENVIRONMENT = true;
  vi.clearAllMocks();
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  state = {
    configured: true, active: true, peerId: "synthetic", name: "Synthetic Pad", error: "", pairings: [], peers: [],
    backups: [{ id: "backup", name: "Synthetic video", createdAt: 1 }],
    tasks: [{
      id: "receive", direction: "incoming", state: "awaiting_confirmation", peer_id: "computer",
      peer_name: "Synthetic computer", bytes: 0,
      offer: { title: "Synthetic course", total_bytes: 3, items: [{ id: "video", name: "Synthetic video", size: 3, study: null }] },
      preview: [{ id: "video", name: "Synthetic video", existing: true, conflict: true, same: false, available: true }],
    }],
  };
  vi.mocked(deviceLink.state).mockImplementation(async () => state);
  vi.mocked(deviceLink.execute).mockImplementation(async () => state);
});
afterEach(() => { act(() => root.unmount()); container.remove(); });
const button = (text: string) => [...container.querySelectorAll("button")].find(item => item.textContent === text)!;
async function render() { await act(async () => { root.render(<TransferView selection={{}} onClose={close} />); }); }

it("defaults a conflict to skip and requires an explicit overwrite selection", async () => {
  await render();
  await act(async () => { button("接收").click(); });
  expect(deviceLink.execute).toHaveBeenLastCalledWith("accept", expect.objectContaining({ items: [{ id: "video", action: "skip" }] }));
  act(() => {
    const select = container.querySelector<HTMLSelectElement>('select[aria-label="Synthetic video 冲突处理"]')!;
    select.value = "overwrite"; select.dispatchEvent(new Event("change", { bubbles: true }));
  });
  await act(async () => { button("接收").click(); });
  expect(deviceLink.execute).toHaveBeenLastCalledWith("accept", expect.objectContaining({ items: [{ id: "video", action: "overwrite" }] }));
});

it("keeps restore confirmation open on failure and system back closes it before leaving", async () => {
  await render();
  act(() => { button("恢复").click(); });
  vi.mocked(deviceLink.execute).mockRejectedValueOnce(new Error("Synthetic restore failure"));
  await act(async () => { button("确认恢复").click(); });
  expect(container.querySelector('[role="dialog"]')).not.toBeNull();
  expect(container.textContent).toContain("Synthetic restore failure");
  act(() => { window.dispatchEvent(new CustomEvent("classcue-back", { cancelable: true })); });
  expect(container.querySelector('[role="dialog"]')).toBeNull();
  expect(close).not.toHaveBeenCalled();
  act(() => { window.dispatchEvent(new CustomEvent("classcue-back", { cancelable: true })); });
  expect(close).toHaveBeenCalledOnce();
});

it("retries a partial outgoing task through a new native request", async () => {
  state.tasks = [{
    ...state.tasks[0], direction: "outgoing", state: "partial",
    results: [{ id: "video", state: "failed", message: "Synthetic failure" }],
  }];
  await render();
  await act(async () => { button("重试失败项").click(); });
  expect(deviceLink.execute).toHaveBeenCalledWith("retry", { id: "receive" });
  expect(container.querySelector(".link-task-actions")).toBeNull();
});
