import { registerPlugin } from "@capacitor/core";
import { isAndroid } from "./native";

export interface LinkItem {
  id: string; name: string; size: number;
  study: { subtitle_count: number; marker_count: number } | null;
}
export interface LinkTask {
  id: string; peer_id: string; peer_name: string; direction: "incoming" | "outgoing";
  state: string; bytes: number; error?: string; waiting?: boolean;
  offer: { title: string; course_id?: string; items: LinkItem[]; total_bytes: number };
  preview?: { id: string; name: string; existing: boolean; conflict: boolean; same: boolean; available: boolean }[];
  results?: { id: string; state: string; message: string }[];
}
export interface LinkState {
  configured: boolean; peerId: string; name: string; active: boolean; error: string;
  peers: { peer_id: string; name: string }[];
  pairings: { id: string; name: string; code: string }[];
  tasks: LinkTask[];
  backups: { id: string; name: string; createdAt: number }[];
  syncPeers?: { peer_id: string; linked: number; unlinked: number }[];
  syncTasks?: StudySyncTask[];
}
export interface StudySyncTask {
  id: string; peer_id: string; peer_name: string; name: string; direction: "incoming" | "outgoing";
  state: "waiting_peer" | "awaiting_confirmation" | "awaiting_ack" | "completed" | "rejected";
  local_digest?: string; error?: string;
  preview?: { added: number; removed: number; edited: number; bootstrap: boolean;
    conflicts: { id: string; title: string; fields: string[]; local: Record<string, unknown>; remote: Record<string, unknown> }[] };
}
const plugin = registerPlugin<{
  execute(data: { action: string; [key: string]: unknown }): Promise<LinkState>;
  setActive(data: { active: boolean }): Promise<void>;
  authorize(): Promise<LinkState & { cancelled?: boolean }>;
}>("ClassCueLink");
const empty: LinkState = { configured: false, peerId: "", name: "浏览器预览", active: false, error: "", peers: [], pairings: [], tasks: [], backups: [] };
export const deviceLink = {
  state: () => isAndroid ? plugin.execute({ action: "state" }) : Promise.resolve(empty),
  active: (active: boolean) => isAndroid ? plugin.setActive({ active }) : Promise.resolve(),
  authorize: async () => {
    if (!isAndroid) throw new Error("目录授权需在安卓应用中完成");
    return plugin.authorize();
  },
  execute: async (action: string, args: Record<string, unknown> = {}) => {
    if (!isAndroid) throw new Error("设备传输需在安卓应用中完成");
    return plugin.execute({ action, ...args });
  },
};
export function linkProgress(task: LinkTask): number {
  if (task.state === "completed") return 1;
  return Math.max(0, Math.min(1, task.bytes / Math.max(1, task.offer.total_bytes)));
}
export const linkStateLabels: Record<string, string> = {
  preparing: "正在准备", awaiting_confirmation: "等待接收确认", sending: "正在发送", receiving: "正在接收",
  paused: "已暂停", verifying: "正在校验", importing: "正在保存", completed: "已完成",
  partial: "部分完成", cancelled: "已取消", failed: "传输失败",
};
