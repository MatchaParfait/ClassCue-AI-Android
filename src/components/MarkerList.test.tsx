import { act, useState } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Marker } from "../types";

const virtual = vi.hoisted(() => ({ measureElement: vi.fn(), scrollToIndex: vi.fn(), scrollToOffset: vi.fn() }));
vi.mock("@tanstack/react-virtual", () => ({
  useVirtualizer: (options: { count: number; getItemKey: (index: number) => string | number }) => ({
    getTotalSize: () => options.count * 176,
    getVirtualItems: () => Array.from({ length: options.count }, (_, index) => ({ index, key: options.getItemKey(index), start: index * 176 })),
    ...virtual,
  }),
}));
import { MarkerList } from "./MarkerList";

const marker: Marker = {
  id: "first", start_ms: 10000, end_ms: 20000, title: "First marker", note: "First detailed note",
  source_quote: "First source quotation", trigger_phrase: "", confidence: 1, analysis_mode: "medium_recall",
  user_start_ms: 12000, importance: "standard", excluded: false,
};
const markers = [marker, { ...marker, id: "second", start_ms: 20000, title: "Second marker", note: "Second detailed note", source_quote: "Second source quotation", user_start_ms: null }];
let container: HTMLDivElement;
let root: Root;
beforeEach(() => {
  (globalThis as any).IS_REACT_ACT_ENVIRONMENT = true;
  vi.clearAllMocks();
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
});
afterEach(() => { act(() => root.unmount()); container.remove(); });

function render() {
  const change = vi.fn().mockResolvedValue(undefined);
  const seek = vi.fn();
  const seen = vi.fn();
  function StatefulList() {
    const [items, setItems] = useState(markers);
    const [viewed, setViewed] = useState<ReadonlySet<string>>(new Set());
    return <MarkerList markers={items} runs={[{ mode: "medium_recall", name: "Balanced", count: 2 }, { mode: "empty", name: "Empty", count: 0 }]}
      currentTimeMs={2345} durationMs={30000} getCurrentTimeMs={() => 2345} onSeek={seek}
      onChange={async (item, update) => {
        await change(item, update);
        setItems(previous => previous.map(value => value.id === item.id ? { ...value, ...update } : value));
      }}
      viewed={viewed} onViewed={id => { seen(id); setViewed(previous => new Set([...previous, id])); }} />;
  }
  act(() => root.render(<StatefulList />));
  return { change, seek, seen };
}
function button(label: string) { return container.querySelector<HTMLButtonElement>(`button[aria-label="${label}"]`)!; }
function title(index = 0) { return container.querySelectorAll<HTMLButtonElement>(".marker-main")[index]; }
function byText(text: string) { return [...container.querySelectorAll("button")].find(item => item.textContent === text)!; }

describe("compact marker list", () => {
  it("keeps unselected rows limited to time, title, and importance", () => {
    render();
    expect(container.querySelectorAll(".marker-main")).toHaveLength(2);
    expect(container.querySelector(".marker-time")?.textContent).toBe("0:12");
    expect(container.querySelectorAll(".swatches button")).toHaveLength(6);
    expect(container.querySelectorAll(".swatch-color")).toHaveLength(6);
    expect(container.querySelectorAll(".marker-time-row .importance-control")).toHaveLength(2);
    expect(container.querySelectorAll(".marker-actions .importance-control")).toHaveLength(0);
    expect(container.textContent).not.toContain("First detailed note");
    expect(container.textContent).not.toContain("First source quotation");
    expect(container.querySelector('button[aria-label="调整跳转时间：First marker"]')).toBeNull();
    expect(container.querySelector('button[aria-label="移除考点：First marker"]')).toBeNull();
    expect(title().getAttribute("aria-expanded")).toBe("false");
    expect(virtual.measureElement.mock.calls.some(([element]) => element?.classList.contains("virtual-row"))).toBe(true);
  });
  it("reveals only the selected note and quotation, and closes the previous editor", async () => {
    const { seek, seen } = render();
    act(() => title().click());
    expect(seek).toHaveBeenLastCalledWith(12000);
    expect(seen).toHaveBeenLastCalledWith("first");
    expect(container.querySelector(".expanded .marker-note")?.textContent).toBe("First detailed note");
    expect(container.querySelector(".expanded blockquote")?.textContent).toBe("First source quotation");
    expect(title().getAttribute("aria-expanded")).toBe("true");
    act(() => button("调整跳转时间：First marker").click());
    expect(container.querySelector(".time-editor")).not.toBeNull();
    act(() => title(1).click());
    expect(container.querySelector(".time-editor")).toBeNull();
    expect(container.textContent).not.toContain("First detailed note");
    expect(container.querySelector(".expanded .marker-note")?.textContent).toBe("Second detailed note");
    expect(seek).toHaveBeenLastCalledWith(20000);
    expect(seen).toHaveBeenLastCalledWith("second");
    act(() => title().click());
    expect(container.querySelector(".time-editor")).toBeNull();
  });
  it("preserves importance, jump-time editing, exclusion and undo", async () => {
    const { change } = render();
    await act(async () => button("重要").click());
    expect(change).toHaveBeenLastCalledWith(marker, { importance: "important" });
    act(() => title().click());
    act(() => button("调整跳转时间：First marker").click());
    await act(async () => byText("保存当前播放位置").click());
    expect(change).toHaveBeenLastCalledWith(expect.objectContaining({ id: "first" }), { user_start_ms: 2000 });
    expect(container.querySelector(".marker-time")?.textContent).toBe("0:02");
    await act(async () => button("移除考点：First marker").click());
    expect(container.querySelectorAll(".marker-main")).toHaveLength(1);
    expect(change).toHaveBeenLastCalledWith(expect.objectContaining({ id: "first" }), { excluded: true });
    await act(async () => byText("撤销").click());
    expect(container.querySelectorAll(".marker-main")).toHaveLength(2);
    expect(change).toHaveBeenLastCalledWith(expect.objectContaining({ id: "first" }), { excluded: false });
  });
  it("preserves viewed filtering and zero-result schemes", () => {
    render();
    act(() => title().click());
    act(() => byText("未看").click());
    expect(container.querySelectorAll(".marker-main")).toHaveLength(1);
    expect(title().textContent).toBe("Second marker");
    act(() => byText("已看").click());
    expect(title().textContent).toBe("First marker");
    act(() => {
      const select = container.querySelector<HTMLSelectElement>('select[aria-label="考点方案"]')!;
      select.value = "empty"; select.dispatchEvent(new Event("change", { bubbles: true }));
    });
    act(() => byText("全部").click());
    expect(container.textContent).toContain("此方案没有考点");
    expect(container.querySelector(".marker-main")).toBeNull();
  });
});
