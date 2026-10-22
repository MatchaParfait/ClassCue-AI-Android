import { useEffect, useMemo, useRef, useState } from "react";
import { useVirtualizer } from "@tanstack/react-virtual";
import { ListEnd } from "lucide-react";
import type { Subtitle } from "../types";
import { activeSubtitleId, formatTime } from "../utils";

export function SubtitleList({ subtitles, currentTimeMs, loading, onSeek, visible = true }: {
  subtitles: Subtitle[]; currentTimeMs: number; loading: boolean; onSeek: (timeMs: number) => void; visible?: boolean;
}) {
  const scroll = useRef<HTMLDivElement>(null);
  const [following, setFollowing] = useState(true);
  const activeId = useMemo(() => activeSubtitleId(subtitles, currentTimeMs), [subtitles, currentTimeMs]);
  const virtualizer = useVirtualizer({
    count: subtitles.length, getScrollElement: () => scroll.current, estimateSize: () => 84, overscan: 5,
    getItemKey: index => subtitles[index].id,
  });
  useEffect(() => {
    if (!following || activeId === null || !visible) return;
    const index = subtitles.findIndex(subtitle => subtitle.id === activeId);
    const frame = requestAnimationFrame(() => { if (index >= 0) virtualizer.scrollToIndex(index, { align: "center" }); });
    return () => cancelAnimationFrame(frame);
  }, [activeId, following, subtitles, virtualizer, visible]);
  return <section className="subtitle-section">
    <header className="subtitle-heading"><h2>字幕 <span>{subtitles.length}{loading ? "…" : ""}</span></h2>
      <button className={`icon-button${following ? " selected" : ""}`} title="跟随播放" aria-label="跟随播放" aria-pressed={following} onClick={() => setFollowing(value => !value)}><ListEnd /></button></header>
    <div className="subtitle-list" ref={scroll} onTouchMove={() => setFollowing(false)} onWheel={() => setFollowing(false)} aria-label="课堂字幕">
      <div className="virtual-content" style={{ height: `${virtualizer.getTotalSize()}px` }}>
        {virtualizer.getVirtualItems().map(row => {
          const subtitle = subtitles[row.index];
          return <div className="virtual-row" key={row.key} data-index={row.index} ref={virtualizer.measureElement} style={{ transform: `translateY(${row.start}px)` }}>
            <button className={`subtitle-row${activeId === subtitle.id ? " active" : ""}`} aria-current={activeId === subtitle.id ? "true" : undefined} onClick={() => { setFollowing(true); onSeek(subtitle.start_ms); }}>
              <time>{formatTime(subtitle.start_ms)}</time><span>{subtitle.text}</span>
            </button>
          </div>;
        })}
      </div>
      {!loading && !subtitles.length && <p className="empty-subtitles muted">暂无字幕</p>}
    </div>
  </section>;
}
