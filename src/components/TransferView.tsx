import { useEffect, useRef, useState } from "react";
import { Cable, Check, Download, FolderOpen, Pause, Play, RefreshCw, Send, ShieldCheck, Unplug, X } from "lucide-react";
import { deviceLink, linkProgress, linkStateLabels, type LinkState, type LinkTask } from "../link";
import { libraryRepository } from "../native";
import { errorMessage, formatSize } from "../utils";
import { Modal } from "./Modal";
import { StudySyncPanel } from "./StudySyncPanel";

export interface TransferSelection { video_id?: string; folder_id?: string | null; title?: string }
function ReceiveTask({ task, busy, execute, folders }: {
  task: LinkTask; busy: boolean; execute: (action: string, args: Record<string, unknown>) => Promise<unknown>;
  folders: { id: string; name: string }[];
}) {
  const [choices, setChoices] = useState<Record<string, string>>({});
  const [destination, setDestination] = useState("");
  const conflicts = task.preview?.filter(item => item.conflict) ?? [];
  return <div className="link-receive">
    <div className="link-summary"><Download /><div><h3>{task.offer.title}</h3><span>{task.offer.items.length} 个视频 · {formatSize(task.offer.total_bytes)}</span></div></div>
    {task.preview?.some(item => !item.existing) && <label className="field">新视频保存到<select value={destination} onChange={event => setDestination(event.target.value)}>
      <option value="">{task.offer.course_id?.startsWith("folder-") ? "新建课程分组" : "视频库根目录"}</option>{folders.map(folder => <option key={folder.id} value={folder.id}>{folder.name}</option>)}
    </select></label>}
    {task.preview?.some(item => item.existing) && <p className="muted">已有视频沿用原分组。</p>}
    {conflicts.length > 0 && <label className="field">全部冲突<select aria-label="全部冲突处理" defaultValue="" onChange={event => {
      if (event.target.value) setChoices(Object.fromEntries(conflicts.map(item => [item.id, event.target.value])));
    }}><option value="">逐项选择</option><option value="skip">全部跳过</option><option value="overwrite">全部覆盖</option></select></label>}
    <ul className="link-items">{task.offer.items.map(item => {
      const preview = task.preview?.find(row => row.id === item.id);
      return <li key={item.id}><div><strong>{item.name}</strong><span className="muted">{item.study ? `${item.study.subtitle_count} 条字幕 · ${item.study.marker_count} 个考点` : "仅视频"}
        {preview?.same ? " · 已有相同资料" : preview?.existing ? " · 复用已有视频" : ""}</span>
        {preview && !preview.available && <span className="error">已有视频不可访问，请先重新关联</span>}</div>
        {preview?.conflict && <select aria-label={`${item.name} 冲突处理`} value={choices[item.id] ?? "skip"} onChange={event => setChoices(value => ({ ...value, [item.id]: event.target.value }))}>
          <option value="skip">跳过</option><option value="overwrite">覆盖</option></select>}
      </li>;
    })}</ul>
    {conflicts.length > 0 && <p className="muted">覆盖将替换字幕、考点及随包携带的调整。保留本机播放进度，七天内可恢复。</p>}
    <div className="modal-actions"><button disabled={busy} onClick={() => void execute("accept", { id: task.id, accepted: false, items: [] })}><X />拒绝</button>
      <button className="primary" disabled={busy} onClick={() => void execute("accept", {
        id: task.id, accepted: true, target_folder_id: destination || null,
        items: task.offer.items.map(item => ({ id: item.id, action: choices[item.id] ?? (task.preview?.find(row => row.id === item.id)?.conflict ? "skip" : "receive") })),
      })}><Download />接收</button></div>
  </div>;
}
export function TransferView({ selection, onClose }: { selection: TransferSelection; onClose: () => void }) {
  const [state, setState] = useState<LinkState | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [peer, setPeer] = useState("");
  const [restoring, setRestoring] = useState<string | null>(null);
  const [folders, setFolders] = useState<{ id: string; name: string }[]>([]);
  const backState = useRef({ restoring, busy });
  backState.current = { restoring, busy };
  useEffect(() => {
    let mounted = true, polling = false;
    const poll = async () => {
      if (polling) return;
      polling = true;
      try { const result = await deviceLink.state(); if (mounted) setState(result); }
      catch (e) { if (mounted) setError(errorMessage(e)); }
      finally { polling = false; }
    };
    void deviceLink.active(true).then(poll).catch(e => setError(errorMessage(e)));
    const timer = setInterval(() => void poll(), 1500);
    const loadFolders = async () => {
      const result: { id: string; name: string }[] = [], queue: { id: string | null; prefix: string }[] = [{ id: null, prefix: "" }];
      const visited = new Set<string | null>();
      while (queue.length && mounted) {
        const current = queue.shift()!;
        if (visited.has(current.id)) continue;
        visited.add(current.id);
        const listing = await libraryRepository.list(current.id);
        for (const folder of listing.folders) {
          const name = current.prefix + folder.name;
          result.push({ id: folder.id, name }); queue.push({ id: folder.id, prefix: name + " / " });
        }
      }
      if (mounted) setFolders(result);
    };
    void loadFolders().catch(e => { if (mounted) setError(errorMessage(e)); });
    const back = (event: Event) => {
      event.preventDefault(); event.stopImmediatePropagation();
      if (backState.current.busy) return;
      if (backState.current.restoring) setRestoring(null);
      else onClose();
    };
    window.addEventListener("classcue-back", back);
    return () => { mounted = false; clearInterval(timer); window.removeEventListener("classcue-back", back); void deviceLink.active(false).catch(() => {}); };
  }, [onClose]);
  const execute = async (action: string, args: Record<string, unknown> = {}) => {
    if (busy) return false;
    setBusy(true); setError("");
    try { setState(await deviceLink.execute(action, args)); return true; }
    catch (e) { setError(errorMessage(e)); return false; }
    finally { setBusy(false); }
  };
  const selectedPeer = peer || state?.peers[0]?.peer_id || "";
  return <main className="link-page">
    <div className="link-heading"><div><h1>连接电脑</h1><span className="muted">有线传输</span></div><Cable size={28} /></div>
    {(error || state?.error) && <p className="error" role="alert">{error || state?.error}</p>}
    <section className="link-section" aria-label="连接">
      <div className="link-section-heading"><h2>接收目录</h2>{state?.configured && <span className="success"><Check size={18} />已授权</span>}</div>
      {!state?.configured && <p>连接数据线并选择“文件传输”。首次使用请在 Documents 下新建或选择 ClassCue-Link 文件夹。</p>}
      <button disabled={busy} onClick={async () => {
        setBusy(true); setError("");
        try { const result = await deviceLink.authorize(); if (!result.cancelled) setState(result); }
        catch (e) { setError(errorMessage(e)); } finally { setBusy(false); }
      }}><FolderOpen />{state?.configured ? "更换授权目录" : "选择接收目录"}</button>
    </section>
    {(state?.pairings ?? []).map(pairing => <section className="link-section" key={pairing.id} aria-label="配对请求">
      <h2><ShieldCheck size={22} />与 {pairing.name} 配对</h2><p>确认电脑上显示的配对码相同。</p><output className="link-pairing-code">{pairing.code}</output>
      <div className="modal-actions"><button disabled={busy} onClick={() => void execute("pair", { id: pairing.id, accept: false })}>拒绝</button>
        <button className="primary" disabled={busy} onClick={() => void execute("pair", { id: pairing.id, accept: true })}><Check />确认配对</button></div>
    </section>)}
    <section className="link-section" aria-label="已配对电脑">
      <h2>已配对电脑</h2>{state?.peers.length ? <ul className="link-peers">{state.peers.map(item => <li key={item.peer_id}>
        <span><ShieldCheck size={20} />{item.name}</span><button className="icon-button" title="解除配对" aria-label={`解除与 ${item.name} 的配对`} disabled={busy}
          onClick={() => void execute("forgetPeer", { id: item.peer_id })}><Unplug /></button></li>)}</ul> : <p className="muted">等待电脑端发起配对</p>}
      {!!state?.peers.length && <>{selection.title && <p className="link-selection muted">{selection.title}</p>}<div className="link-send-controls"><label className="field">发送到<select value={selectedPeer} onChange={event => setPeer(event.target.value)}>
        {state.peers.map(item => <option key={item.peer_id} value={item.peer_id}>{item.name}</option>)}</select></label>
        <button className="primary" disabled={busy || !state.configured} onClick={() => void execute("send", { ...selection, peer_id: selectedPeer })}><Send />{selection.video_id ? "发送所选视频" : selection.folder_id ? "发送当前分组" : "发送全部视频"}</button></div></>}
    </section>
    <StudySyncPanel state={state} peerId={selectedPeer} busy={busy} execute={execute} />
    <section className="link-section" aria-label="传输任务">
      <h2>传输任务</h2>{!state?.tasks.length && <p className="muted">暂无传输任务</p>}
      {[...(state?.tasks ?? [])].reverse().map(task => <article className="link-task" key={task.id}>
        <div className="link-task-heading"><div><h3>{task.offer.title}</h3><span className="muted">{task.direction === "incoming" ? "来自" : "发送到"} {task.peer_name}</span></div>
          <span className={task.state === "completed" ? "success" : ""}>{task.waiting && !["completed", "partial", "failed", "cancelled"].includes(task.state) ? "等待连接" : linkStateLabels[task.state] ?? task.state}</span></div>
        {task.direction === "incoming" && task.state === "awaiting_confirmation" ? <ReceiveTask task={task} busy={busy} execute={execute} folders={folders} /> : <>
          <progress aria-label={`${task.offer.title} 传输进度`} max={1} value={linkProgress(task)} />
          <div className="link-task-meta"><span>{task.offer.items.length} 个视频</span><span>{formatSize(task.bytes)} / {formatSize(task.offer.total_bytes)}</span></div>
          {task.error && <p className="error">{task.error}</p>}
          {!!task.results?.some(item => item.state === "failed") && <ul className="link-items">{task.results.filter(item => item.state === "failed").map(item =>
            <li key={item.id}><div><strong>{task.offer.items.find(source => source.id === item.id)?.name}</strong><span className="error">{item.message}</span></div></li>)}</ul>}
          {task.direction === "outgoing" && ["partial", "failed"].includes(task.state) &&
            <button disabled={busy} onClick={() => void execute("retry", { id: task.id })}><RefreshCw />重试失败项</button>}
          {!(["completed", "partial", "failed", "cancelled"].includes(task.state)) && <div className="link-task-actions">
            <button disabled={busy} onClick={() => void execute(task.state === "paused" ? "resume" : "pause", { id: task.id })}>{task.state === "paused" ? <Play /> : <Pause />}{task.state === "paused" ? "继续" : "暂停"}</button>
            <button disabled={busy} onClick={() => void execute("cancel", { id: task.id })}><X />取消</button></div>}
        </>}
      </article>)}
    </section>
    {!!state?.backups.length && <section className="link-section"><h2>覆盖前的资料</h2><ul className="link-items">{state.backups.map(backup => <li key={backup.id}><span>{backup.name}</span>
      <button disabled={busy} onClick={() => setRestoring(backup.id)}><RefreshCw />恢复</button></li>)}</ul></section>}
    {restoring && <Modal title="恢复覆盖前资料" onClose={() => setRestoring(null)} busy={busy}><p>恢复将替换此视频当前的字幕、考点和个人标记。播放进度与视频文件保留。</p>
      <div className="modal-actions"><button onClick={() => setRestoring(null)} disabled={busy}>取消</button><button className="primary" disabled={busy} onClick={() => {
        void execute("restore", { id: restoring }).then(success => { if (success) setRestoring(null); });
      }}>确认恢复</button></div></Modal>}
  </main>;
}
