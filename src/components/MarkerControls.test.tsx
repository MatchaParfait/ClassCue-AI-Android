import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { MarkerTimeEditor } from "./MarkerTimeEditor";
import { MarkerImportanceControl } from "./MarkerImportanceControl";
import type { Marker } from "../types";

const marker: Marker = { id: "synthetic", start_ms: 10000, end_ms: 20000, title: "合成", note: "", source_quote: "", trigger_phrase: "", confidence: 1, analysis_mode: "medium_recall", user_start_ms: null, importance: "standard", excluded: false };
let container: HTMLDivElement;
let root: Root;
beforeEach(() => { (globalThis as any).IS_REACT_ACT_ENVIRONMENT = true; container = document.createElement("div"); document.body.append(container); root = createRoot(container); });
afterEach(() => { act(() => root.unmount()); container.remove(); });
describe("migrated callback-only marker controls", () => {
  it("reads the live position, preserving zero and preventing double submission", async () => {
    let resolve!: () => void;
    const save = vi.fn(() => new Promise<void>(done => { resolve = done; }));
    const close = vi.fn();
    act(() => root.render(<MarkerTimeEditor marker={marker} durationMs={30000} currentTimeMs={17000} getCurrentTimeMs={() => 0} onSave={save} onClose={close} />));
    const button = [...container.querySelectorAll("button")].find(item => item.textContent?.includes("保存当前"))!;
    act(() => { button.click(); button.click(); });
    expect(save).toHaveBeenCalledTimes(1);
    expect(save).toHaveBeenCalledWith(0);
    expect(close).not.toHaveBeenCalled();
    await act(async () => { resolve(); });
    expect(close).toHaveBeenCalledOnce();
  });
  it("keeps the editor open after persistence failure and permits retry", async () => {
    const save = vi.fn().mockRejectedValueOnce(new Error("合成写入失败")).mockResolvedValue(undefined);
    const close = vi.fn();
    act(() => root.render(<MarkerTimeEditor marker={marker} durationMs={30000} currentTimeMs={17000} getCurrentTimeMs={() => 17001} onSave={save} onClose={close} />));
    const button = [...container.querySelectorAll("button")].find(item => item.textContent?.includes("保存当前"))!;
    await act(async () => { button.click(); });
    expect(container.textContent).toContain("合成写入失败");
    expect(close).not.toHaveBeenCalled();
    await act(async () => { button.click(); });
    expect(save).toHaveBeenLastCalledWith(17000);
    expect(close).toHaveBeenCalledOnce();
  });
  it("restores the original timestamp by explicitly writing null", async () => {
    const save = vi.fn().mockResolvedValue(undefined);
    act(() => root.render(<MarkerTimeEditor marker={{ ...marker, user_start_ms: 0 }} durationMs={30000} currentTimeMs={0} getCurrentTimeMs={() => 0} onSave={save} onClose={() => {}} />));
    await act(async () => { [...container.querySelectorAll("button")].find(button => button.textContent?.includes("恢复原始"))!.click(); });
    expect(save).toHaveBeenCalledWith(null);
  });
  it("keeps the saved importance on failure and exposes an accessible retry", async () => {
    const change = vi.fn().mockRejectedValueOnce(new Error("合成失败")).mockResolvedValue(undefined);
    act(() => root.render(<MarkerImportanceControl marker={marker} onChange={change} />));
    const button = container.querySelector<HTMLButtonElement>('button[aria-label="重要"]')!;
    await act(async () => { button.click(); });
    expect(container.querySelector('[aria-label="标准"]')?.getAttribute("aria-pressed")).toBe("true");
    expect(container.textContent).toContain("标签保存失败");
    await act(async () => { button.click(); });
    expect(change).toHaveBeenCalledTimes(2);
  });
});
