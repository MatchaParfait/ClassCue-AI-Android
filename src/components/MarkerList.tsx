import { useEffect, useMemo, useRef, useState } from "react";
import { useVirtualizer } from "@tanstack/react-virtual";
import { ChevronLeft, ChevronRight, Pencil, Trash2, Undo2 } from "lucide-react";
import type { AnalysisRun, Importance, Marker } from "../types";
import { filterMarkers, formatTime, markerJumpTime } from "../utils";
import { MarkerTimeEditor } from "./MarkerTimeEditor";
import { MarkerImportanceControl } from "./MarkerImportanceControl";

export function MarkerList({ markers, runs, currentTimeMs, durationMs, getCurrentTimeMs, onSeek, onChange, viewed, onViewed }: {
  markers: Marker[]; runs: AnalysisRun[]; currentTimeMs: number; durationMs: number; getCurrentTimeMs: () => number;
  onSeek: (timeMs: number) => void; onChange: (marker: Marker, change: Partial<Marker>) => Promise<void>;
  viewed: ReadonlySet<string>; onViewed: (id: string) => void;
}) {
  const [mode, setMode] = useState(runs[0]?.mode ?? markers[0]?.analysis_mode ?? "");
  const [filter, setFilter] = useState("all");
  const [selected, setSelected] = useState<string | null>(null);
  const [editing, setEditing] = useState<string | null>(null);
  const [undo, setUndo] = useState<Marker | null>(null);
  const [statusError, setStatusError] = useState("");
  const [savingStatus, setSavingStatus] = useState(false);
  const statusLock = useRef(false);
  const [showExcluded, setShowExcluded] = useState(false);
  const scroll = useRef<HTMLDivElement>(null);
  const items = useMemo(() => filterMarkers(markers, mode, filter, viewed), [markers, mode, filter, viewed]);
  const excluded = useMemo(() => markers.filter(marker => marker.excluded && marker.analysis_mode === mode), [markers, mode]);
  const modes = useMemo(() => [...runs, ...[...new Set(markers.map(marker => marker.analysis_mode))]
    .filter(value => !runs.some(run => run.mode === value)).map(value => ({ mode: value, name: value === "strict_exam_intent" ? "旧版考点" : "历史方案", count: 0 }))], [runs, markers]);
  const virtualizer = useVirtualizer({ count: items.length, getScrollElement: () => scroll.current, estimateSize: () => 176, overscan: 3, getItemKey: index => items[index].id });
  const index = items.findIndex(marker => marker.id === selected);
  useEffect(() => {
    if (!modes.some(run => run.mode === mode)) setMode(modes[0]?.mode ?? "");
  }, [modes, mode]);
  useEffect(() => {
    if (scroll.current) scroll.current.scrollTop = 0;
    const frame = requestAnimationFrame(() => virtualizer.scrollToOffset(0));
    return () => cancelAnimationFrame(frame);
  }, [mode, filter]);
  useEffect(() => {
    if (editing && !items.some(marker => marker.id === editing)) setEditing(null);
  }, [items, editing]);
  useEffect(() => {
    const back = (event: Event) => { if (!event.defaultPrevented && (editing || showExcluded)) { event.preventDefault(); event.stopImmediatePropagation(); setEditing(null); setShowExcluded(false); } };
    window.addEventListener("classcue-back", back);
    return () => window.removeEventListener("classcue-back", back);
  }, [editing, showExcluded]);
  const select = (marker: Marker) => {
    if (marker.id !== selected) setEditing(null);
    setSelected(marker.id); onViewed(marker.id); onSeek(markerJumpTime(marker));
  };
  const move = (direction: number) => {
    const next = items[index < 0 ? 0 : index + direction];
    if (!next) return;
    select(next);
    virtualizer.scrollToIndex(items.indexOf(next), { align: "start" });
  };
  const changeExcluded = async (marker: Marker, excludedValue: boolean) => {
    if (statusLock.current) return false;
    statusLock.current = true; setSavingStatus(true); setStatusError("");
    try {
      await onChange(marker, { excluded: excludedValue });
      if (excludedValue) setUndo(marker);
      return true;
    } catch (failure) { setStatusError(failure instanceof Error ? failure.message : "保存失败，请重试"); return false; }
    finally { statusLock.current = false; setSavingStatus(false); }
  };
  const count = markers.filter(marker => marker.analysis_mode === mode && !marker.excluded).length;
  return <aside className="review-sidebar">
    <header className="sidebar-heading"><h2>考点</h2><span>{count}</span></header>
    {modes.length > 0 && <label className="scheme-select"><select aria-label="考点方案" value={mode} onChange={event => { setMode(event.target.value); setSelected(null); }}>{
      modes.map(run => <option key={run.mode} value={run.mode}>{run.name} ({markers.filter(marker => marker.analysis_mode === run.mode && !marker.excluded).length})</option>)
    }</select></label>}
    <div className="status-filters" role="tablist" aria-label="本次查看状态">
      {[["all", "全部"], ["unviewed", "未看"], ["viewed", "已看"]].map(([value, label]) => <button key={value} role="tab" aria-selected={filter === value} className={filter === value ? "selected" : ""} onClick={() => setFilter(value)}>{label}</button>)}
    </div>
    {undo && <div className="undo-line"><span>考点已移除</span><button disabled={savingStatus} onClick={() => {
      void changeExcluded(undo, false).then(success => { if (success) setUndo(null); });
    }}><Undo2 size={20} />撤销</button></div>}
    {statusError && <p className="error" role="alert">{statusError}</p>}
    <div ref={scroll} className="marker-list" aria-label="考点列表">
      <div className="virtual-content" style={{ height: `${virtualizer.getTotalSize()}px` }}>
        {virtualizer.getVirtualItems().map(row => {
          const marker = items[row.index];
          const expanded = selected === marker.id;
          return <div className="virtual-row" data-index={row.index} ref={virtualizer.measureElement} key={row.key} style={{ transform: `translateY(${row.start}px)` }}>
            <article className={`marker-item${expanded ? " selected expanded" : ""}${viewed.has(marker.id) ? " viewed" : ""}`}>
              <div className="marker-time-row"><button className="marker-time" onClick={() => select(marker)}>{formatTime(markerJumpTime(marker))}</button>
                {expanded && marker.user_start_ms !== null && <span className="muted">已调整</span>}
                <div className="marker-top-actions">
                  <MarkerImportanceControl marker={marker} onChange={(importance: Importance) => onChange(marker, { importance })} />
                  {expanded && <button className="icon-button" title="调整跳转时间" aria-label={`调整跳转时间：${marker.title}`} aria-expanded={editing === marker.id} onClick={() => setEditing(editing === marker.id ? null : marker.id)}><Pencil size={20} /></button>}
                </div>
              </div>
              <button className="marker-main" onClick={() => select(marker)} aria-current={expanded ? "true" : undefined} aria-expanded={expanded}><strong>{marker.title}</strong></button>
              {expanded && <div className="marker-details">
                {marker.note && <p className="marker-note">{marker.note}</p>}
                {marker.source_quote && <div className="marker-quote"><blockquote>{marker.source_quote}</blockquote></div>}
              </div>}
              {expanded && <div className="marker-actions">
                <button className="icon-button" disabled={savingStatus} title="移除考点" aria-label={`移除考点：${marker.title}`} onClick={() => void changeExcluded(marker, true)}><Trash2 size={20} /></button>
              </div>}
              {expanded && editing === marker.id && <MarkerTimeEditor marker={marker} durationMs={durationMs} currentTimeMs={currentTimeMs} getCurrentTimeMs={getCurrentTimeMs}
                onSave={time => onChange(marker, { user_start_ms: time })} onClose={() => setEditing(null)} />}
            </article>
          </div>;
        })}
      </div>
      {!items.length && <div className="empty-state"><h3>{filter === "all" ? "此方案没有考点" : "没有匹配的考点"}</h3></div>}
    </div>
    {excluded.length > 0 && <div className="excluded-section"><button className="excluded-toggle" aria-expanded={showExcluded} onClick={() => setShowExcluded(value => !value)}>已移除 {excluded.length}</button>
      {showExcluded && <div className="excluded-list">{excluded.map(marker => <div key={marker.id}><span>{marker.title}</span><button className="icon-button" disabled={savingStatus} aria-label={`恢复 ${marker.title}`} title="恢复考点" onClick={() => void changeExcluded(marker, false)}><Undo2 size={20} /></button></div>)}</div>}
    </div>}
    <footer className="sidebar-nav"><button disabled={index <= 0 || !items.length} onClick={() => move(-1)}><ChevronLeft />上一个</button><button disabled={!items.length || index >= items.length - 1} onClick={() => move(1)}>下一个<ChevronRight /></button></footer>
  </aside>;
}
