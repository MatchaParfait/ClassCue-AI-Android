import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import type { LinkState } from "../link";
import { StudySyncPanel } from "./StudySyncPanel";

let container: HTMLDivElement;
let root: Root;
let state: LinkState;
const execute = vi.fn().mockResolvedValue(true);
beforeEach(() => {
  (globalThis as any).IS_REACT_ACT_ENVIRONMENT = true;
  vi.clearAllMocks();
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  state = { configured: true, peerId: "pad", name: "Synthetic", active: true, error: "", peers: [], tasks: [],
    pairings: [], backups: [], syncPeers: [{ peer_id: "pc", linked: 1, unlinked: 2 }], syncTasks: [{
      id: "exchange", peer_id: "pc", peer_name: "Synthetic PC", name: "Synthetic video", direction: "incoming",
      state: "awaiting_confirmation", preview: { added: 1, removed: 1, edited: 1, bootstrap: false, conflicts: [{
        id: "point", title: "Conflicting point", fields: ["note"], local: { note: "平板新备注" }, remote: { note: "电脑新备注" },
      }] },
    }] };
});
afterEach(() => { act(() => root.unmount()); container.remove(); });
function render() { act(() => root.render(<StudySyncPanel state={state} peerId="pc" busy={false} execute={execute} />)); }
function button(text: string) { return [...container.querySelectorAll("button")].find(item => item.textContent === text)!; }
it("shows both versions and requires a choice before applying a conflict", async () => {
  render();
  expect(container.textContent).toContain("平板新备注"); expect(container.textContent).toContain("电脑新备注");
  expect(button("确认同步").disabled).toBe(true);
  act(() => { container.querySelector<HTMLInputElement>('input[value="remote"]')!.click(); });
  expect(button("确认同步").disabled).toBe(false);
  await act(async () => button("确认同步").click());
  expect(execute).toHaveBeenCalledWith("acceptSync", { id: "exchange", choices: { point: "remote" } });
});
it("starts a metadata exchange only for linked videos", async () => {
  render();
  await act(async () => button("同步学习修改").click());
  expect(execute).toHaveBeenCalledWith("syncStudies", { peer_id: "pc" });
  state.syncPeers = [{ peer_id: "pc", linked: 0, unlinked: 3 }];
  render();
  expect(button("同步学习修改").disabled).toBe(true);
  expect(container.textContent).toContain("首次关联");
});
