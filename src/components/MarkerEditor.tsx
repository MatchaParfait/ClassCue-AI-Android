import { useRef, useState } from "react";
import { Save } from "lucide-react";
import { errorMessage, formatTime } from "../utils";
import { Modal } from "./Modal";

export function MarkerEditor({ kind, initialTitle = "", initialNote = "", timeMs, editing = false, onSave, onClose }: {
  kind: "point" | "question"; initialTitle?: string; initialNote?: string; timeMs: number; editing?: boolean;
  onSave: (title: string, note: string) => Promise<void>; onClose: () => void;
}) {
  const [title, setTitle] = useState(initialTitle);
  const [note, setNote] = useState(initialNote);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const lock = useRef(false);
  const label = kind === "question" ? "考题" : "考点";
  const close = () => { if (!lock.current) onClose(); };
  return <Modal title={`${editing ? "编辑" : "新增"}${label}`} onClose={close} busy={busy}>
    <form className="marker-content-editor" onSubmit={event => {
      event.preventDefault();
      if (lock.current || !title.trim()) return;
      lock.current = true; setBusy(true); setError("");
      void onSave(title.trim(), note).then(onClose).catch(failure => setError(errorMessage(failure)))
        .finally(() => { lock.current = false; setBusy(false); });
    }}>
      <p className="muted">定位 {formatTime(timeMs)}</p>
      <label className="field">标题<textarea autoFocus aria-label={`${label}标题`} rows={2} maxLength={editing ? 2000 : 200}
        value={title} disabled={busy} onChange={event => setTitle(event.target.value)} required /></label>
      <label className="field">备注<textarea aria-label={`${label}备注`} rows={4} maxLength={100000}
        value={note} disabled={busy} onChange={event => setNote(event.target.value)} /></label>
      {error && <p className="error" role="alert">{error}</p>}
      <div className="modal-actions"><button type="button" disabled={busy} onClick={close}>取消</button>
        <button className="primary" type="submit" disabled={busy || !title.trim()}><Save size={20} />{busy ? "正在保存…" : "保存"}</button></div>
    </form>
  </Modal>;
}
