import { useState } from "react";
import { Check, RefreshCw, X } from "lucide-react";
import type { LinkState, StudySyncTask } from "../link";
import { formatTime } from "../utils";

const labels: Record<StudySyncTask["state"], string> = {
  waiting_peer: "等待电脑响应", awaiting_confirmation: "待确认修改", awaiting_ack: "已保存，等待电脑确认",
  completed: "已同步", rejected: "未接收",
};
const fieldLabels: Record<string, string> = {
  removed: "状态", title: "标题", note: "备注", user_start_ms: "跳转位置", importance: "重要程度",
  source_quote: "字幕引用", trigger_phrase: "来源提示", confidence: "置信度", origin: "来源",
  mode: "方案", kind: "类型", scheme_name: "方案名称", scheme_revision: "方案版本", start_ms: "原始开始", end_ms: "原始结束",
};
function display(field: string, value: unknown) {
  if (value === null || value === undefined) return field === "user_start_ms" ? "原始位置" : "未填写";
  if (field === "removed") return value ? "已移除" : "保留";
  if (field.endsWith("_ms") && typeof value === "number") return formatTime(value);
  if (field === "importance") return ({ standard: "普通", important: "重要", critical: "非常重要" } as Record<string, string>)[String(value)] ?? String(value);
  return String(value) || "未填写";
}
function SyncTask({ task, busy, execute }: {
  task: StudySyncTask; busy: boolean; execute: (action: string, args: Record<string, unknown>) => Promise<unknown>;
}) {
  const [choices, setChoices] = useState<Record<string, string>>({});
  const conflicts = task.preview?.conflicts ?? [];
  return <article className="link-task study-sync-task">
    <div className="link-task-heading"><div><h3>{task.name}</h3><span className="muted">{task.peer_name}</span></div>
      <span className={task.state === "completed" ? "success" : ""}>{labels[task.state]}</span></div>
    {task.error && <p className="error" role="alert">{task.error}</p>}
    {task.state === "awaiting_confirmation" && task.preview && <>
      <p>{task.preview.bootstrap ? "首次关联 · " : ""}新增 {task.preview.added} · 移除 {task.preview.removed} · 其他修改 {task.preview.edited}
        {conflicts.length > 0 && ` · 冲突 ${conflicts.length}`}</p>
      {conflicts.map(conflict => <section className="sync-conflict" key={conflict.id} aria-label={`处理冲突：${conflict.title}`}>
        <h4>{conflict.title}</h4>
        <div className="sync-conflict-versions">{(["local", "remote"] as const).map(side => <label key={side}>
          <span className="checkbox-row"><input type="radio" name={`sync-${task.id}-${conflict.id}`} value={side}
            checked={choices[conflict.id] === side} disabled={busy} onChange={() => setChoices(current => ({ ...current, [conflict.id]: side }))} />
          <strong>{side === "local" ? "保留平板修改" : "采用电脑修改"}</strong></span>
          <dl>{conflict.fields.map(field => <div key={field}><dt>{fieldLabels[field] ?? "内容"}</dt><dd>{display(field, conflict[side][field])}</dd></div>)}</dl>
        </label>)}</div>
      </section>)}
      <div className="link-task-actions">
        <button disabled={busy} onClick={() => void execute("refreshSync", { id: task.id })}><RefreshCw />刷新预览</button>
        {task.direction === "incoming" && <button disabled={busy} onClick={() => void execute("rejectSync", { id: task.id })}><X />拒绝</button>}
        <button className="primary" disabled={busy || conflicts.some(conflict => !choices[conflict.id])}
          onClick={() => void execute("acceptSync", { id: task.id, choices })}><Check />确认同步</button>
      </div>
    </>}
  </article>;
}
export function StudySyncPanel({ state, peerId, busy, execute }: {
  state: LinkState | null; peerId: string; busy: boolean;
  execute: (action: string, args: Record<string, unknown>) => Promise<unknown>;
}) {
  const summary = state?.syncPeers?.find(peer => peer.peer_id === peerId);
  return <section className="link-section" aria-label="学习修改同步">
    <div className="link-section-heading"><h2>学习修改同步</h2>
      <button disabled={busy || !state?.configured || !peerId || !summary?.linked}
        onClick={() => void execute("syncStudies", { peer_id: peerId })}><RefreshCw />同步学习修改</button></div>
    {summary?.linked ? <p className="muted">已关联 {summary.linked} 个视频{summary.unlinked > 0 && ` · ${summary.unlinked} 个待关联`}</p>
      : <p className="muted">尚未关联视频。首次关联需由支持学习修改同步的电脑版本发起。</p>}
    {[...(state?.syncTasks ?? [])].reverse().map(task =>
      <SyncTask key={`${task.id}:${task.local_digest ?? ""}`} task={task} busy={busy} execute={execute} />)}
  </section>;
}
