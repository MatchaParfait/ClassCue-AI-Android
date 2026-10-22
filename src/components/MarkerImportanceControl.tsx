// Adapted from ClassCue-AI 4e1362c MarkerImportanceControl.tsx (MIT).
import { useRef, useState } from "react";
import { Check } from "lucide-react";
import type { Importance, Marker } from "../types";

const levels: { value: Importance; label: string }[] = [
  { value: "standard", label: "标准" }, { value: "important", label: "重要" }, { value: "critical", label: "很重要" },
];
export function MarkerImportanceControl({ marker, onChange }: {
  marker: Marker; onChange: (importance: Importance) => Promise<void>;
}) {
  const lock = useRef(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState(false);
  const save = async (value: Importance) => {
    if (lock.current || value === marker.importance) return;
    lock.current = true; setSaving(true); setError(false);
    try { await onChange(value); } catch { setError(true); }
    finally { lock.current = false; setSaving(false); }
  };
  return <div className="importance-control">
    <div className="swatches" role="group" aria-label={`重要程度：${marker.title}`} aria-busy={saving}>
      {levels.map(level => <button key={level.value} className="swatch" type="button" title={level.label} aria-label={level.label} aria-pressed={marker.importance === level.value} disabled={saving} onClick={() => void save(level.value)}>
        <span className={`swatch-color ${level.value}`}>{marker.importance === level.value && <Check size={18} />}</span>
      </button>)}
    </div>
    {error && <p className="error" role="alert">标签保存失败，请重试</p>}
  </div>;
}
