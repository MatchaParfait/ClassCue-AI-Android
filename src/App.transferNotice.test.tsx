import { act } from "react";
import { createRoot } from "react-dom/client";
import { expect, it, vi } from "vitest";

const device = vi.hoisted(() => {
  history.replaceState(null, "", "/?preview=1");
  return { active: vi.fn(), state: vi.fn(), authorize: vi.fn(), execute: vi.fn() };
});
vi.mock("./link", async importOriginal => ({
  ...await importOriginal<typeof import("./link")>(), deviceLink: device,
}));
import App from "./App";
import { progressRepository } from "./native";

it("keeps each USB action informational, with local study-package import still available", async () => {
  (globalThis as any).IS_REACT_ACT_ENVIRONMENT = true;
  const host = document.createElement("div");
  document.body.append(host);
  const root = createRoot(host);
  const button = (selector: string) => {
    const target = host.querySelector<HTMLButtonElement>(selector);
    expect(target, selector).not.toBeNull();
    return target!;
  };
  const click = async (target: HTMLButtonElement) => {
    await act(async () => { target.focus(); target.click(); });
  };
  try {
    await progressRepository.savePreferences({ onboardingDone: true });
    await act(async () => { root.render(<App />); });
    const connect = button('button[aria-label="连接电脑"]');
    const folder = button('button[aria-label="发送分组 示例分组 到电脑"]');
    const more = button('button[aria-label$="的更多操作"]');
    for (const entry of ["header", "folder", "video"]) {
      if (entry === "video") await click(more);
      const opener = entry === "header" ? connect : entry === "folder" ? folder : button('.menu-items button[aria-haspopup="dialog"]');
      await click(opener);
      expect(host.querySelector('[role="dialog"] p')?.textContent).toBe("正在开发当中，也欢迎其他开发者一起来开发");
      expect(host.querySelector(".link-page")).toBeNull();
      expect(host.textContent).not.toContain("同步学习修改");
      if (entry === "header") {
        act(() => { document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true })); });
      } else if (entry === "folder") {
        act(() => { window.dispatchEvent(new Event("classcue-back", { cancelable: true })); });
      } else {
        await click(button('[role="dialog"] .modal-actions button'));
      }
      expect(host.querySelector('[role="dialog"]')).toBeNull();
      expect(document.activeElement).toBe(entry === "video" ? more : opener);
    }
    await click(button('button[aria-label="导入学习包"]'));
    expect(host.querySelector('[role="dialog"]')?.getAttribute("aria-label")).toBe("导入学习包");
    expect(host.querySelector(".import-counts")).not.toBeNull();
    for (const command of Object.values(device)) expect(command).not.toHaveBeenCalled();
  } finally {
    act(() => root.unmount());
    host.remove();
    vi.unstubAllGlobals();
  }
});
