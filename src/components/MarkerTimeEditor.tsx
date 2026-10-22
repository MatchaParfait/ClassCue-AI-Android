// Adapted from ClassCue-AI 4e1362c MarkerTimeEditor.tsx (MIT).
import { useRef, useState } from "react";
import { Clock3, LoaderCircle, RotateCcw, X } from "lucide-react";
import type { Marker } from "../types";
import { captureJumpTime, errorMessage, formatTime } from "../utils";

export function MarkerTimeEditor({ marker, durationMs, currentTimeMs, getCurrentTimeMs, onSave, onClose }: {
  marker: Marker; durationMs: number; currentTimeMs: number; getCurrentTimeMs: () => number;
  onSave: (timeMs: number | null) => Promise<void>; onClose: () => void;
}) {
  const lock = useRef(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const save = async (value: number | null) => {
    if (lock.current) return;
    lock.current = true; setSaving(true); setError("");
    try { await onSave(value); onClose(); } catch (failure) { setError(errorMessage(failure)); }
    finally { lock.current = false; setSaving(false); }
  };
  return <section className="time-editor" aria-label={`调整时间：${marker.title}`} aria-busy={saving}>
    <div className="row"><span>跳转时间</span><strong>{formatTime(currentTimeMs)}</strong><button className="icon-button" title="取消调整" aria-label="取消调整" disabled={saving} onClick={onClose}><X size={20} /></button></div>
    <p className="muted">原始定位 {formatTime(marker.start_ms)}</p>
    <div className="button-row"><button disabled={saving} onClick={() => {
      try { void save(captureJumpTime(getCurrentTimeMs(), durationMs)); } catch (failure) { setError(errorMessage(failure)); }
    }}>{saving ? <LoaderCircle className="spin" /> : <Clock3 />}保存当前播放位置</button>
      {marker.user_start_ms !== null && <button disabled={saving} onClick={() => void save(null)}><RotateCcw />恢复原始时间</button>}</div>
    {error && <p className="error" role="alert">{error}</p>}
  </section>;
}
