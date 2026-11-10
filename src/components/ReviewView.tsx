import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { App as CapacitorApp } from "@capacitor/app";
import { Link2, RefreshCw } from "lucide-react";
import { isAndroid, isPreview, mediaAccess, progressRepository, studyRepository } from "../native";
import type { Marker, Study, Subtitle } from "../types";
import { activeSubtitleId, errorMessage } from "../utils";
import { VideoPlayer, type PlayerSeek } from "./VideoPlayer";
import { SubtitleList } from "./SubtitleList";
import { MarkerList } from "./MarkerList";

function readViewed(videoId: string): ReadonlySet<string> {
  try {
    const value: unknown = JSON.parse(localStorage.getItem(`classcue-viewed:${videoId}`) ?? "[]");
    return new Set(Array.isArray(value) ? value.filter((id): id is string => typeof id === "string").slice(0, 20000) : []);
  } catch { return new Set(); }
}

export function ReviewView({ videoId, navigationTimeMs, navigationToken, subtitleSize, panelOpen, transcriptOpen, onName, onSubtitleSize, onReassociate, onError }: {
  videoId: string; navigationTimeMs?: number; navigationToken: number; subtitleSize: number;
  panelOpen: boolean; transcriptOpen: boolean; onName: (value: string) => void;
  onSubtitleSize: (value: number) => void; onReassociate: () => Promise<boolean>; onError: (value: string) => void;
}) {
  const [study, setStudy] = useState<Study | null>(null);
  const [subtitles, setSubtitles] = useState<Subtitle[]>([]);
  const [loadingSubtitles, setLoadingSubtitles] = useState(true);
  const [error, setError] = useState("");
  const [mediaError, setMediaError] = useState("");
  const [reload, setReload] = useState(0);
  const [mediaRevision, setMediaRevision] = useState(0);
  const [currentTimeMs, setCurrentTimeMs] = useState(0);
  const [durationMs, setDurationMs] = useState(0);
  const [viewed, setViewed] = useState<ReadonlySet<string>>(() => readViewed(videoId));
  const [seekRequest, setSeekRequest] = useState<PlayerSeek | undefined>(() => navigationTimeMs === undefined ? undefined : { timeMs: navigationTimeMs, token: navigationToken });
  const video = useRef<HTMLVideoElement>(null);
  const latest = useRef({ onError, currentTimeMs, videoId });
  latest.current = { onError, currentTimeMs, videoId };
  const seekCounter = useRef(navigationToken);
  const save = useCallback(() => {
    if (isPreview) return;
    const element = video.current;
    if (!element || element.readyState < 1 || !Number.isFinite(element.currentTime)) return;
    void progressRepository.save(videoId, Math.round(element.currentTime * 1000))
      .catch(failure => latest.current.onError(`播放进度保存失败：${errorMessage(failure)}`));
  }, [videoId]);
  useEffect(() => {
    let active = true;
    setLoadingSubtitles(true); setError("");
    void studyRepository.get(videoId).then(result => {
      if (!active) return;
      setStudy(result);
      onName(result.video.name);
      setDurationMs(current => current || result.video.durationMs);
      if (isPreview) setCurrentTimeMs(current => current || navigationTimeMs || result.video.positionMs);
    }).catch(failure => { if (active) setError(errorMessage(failure)); });
    const read = async () => {
      const result: Subtitle[] = [];
      let total = Infinity;
      while (active && result.length < total) {
        const page = await studyRepository.subtitles(videoId, result.length, 1000);
        if (!active) return;
        total = page.total;
        if (!page.subtitles.length && result.length < total) throw new Error("字幕读取不完整，请重试");
        result.push(...page.subtitles);
        setSubtitles([...result]);
        if (!page.subtitles.length) break;
      }
    };
    void read().catch(failure => { if (active) setError(`字幕读取失败：${errorMessage(failure)}`); })
      .finally(() => { if (active) setLoadingSubtitles(false); });
    return () => { active = false; };
  }, [videoId, reload, navigationToken, onName]);
  useEffect(() => {
    if (navigationTimeMs === undefined) return;
    seekCounter.current = Math.max(seekCounter.current + 1, navigationToken);
    setSeekRequest({ timeMs: navigationTimeMs, token: seekCounter.current });
  }, [navigationToken, navigationTimeMs]);
  useEffect(() => {
    const timer = setInterval(save, 5000);
    const suspend = () => { save(); video.current?.pause(); };
    const visibility = () => { if (document.hidden) suspend(); };
    const appState = isAndroid ? CapacitorApp.addListener("appStateChange", state => { if (!state.isActive) suspend(); }) : null;
    document.addEventListener("visibilitychange", visibility);
    window.addEventListener("pagehide", suspend);
    window.addEventListener("classcue-save-progress", save);
    return () => {
      clearInterval(timer); save(); video.current?.pause();
      document.removeEventListener("visibilitychange", visibility);
      window.removeEventListener("pagehide", suspend);
      window.removeEventListener("classcue-save-progress", save);
      if (appState) void appState.then(listener => listener.remove()).catch(() => {});
    };
  }, [save]);
  const seek = (timeMs: number) => {
    const next = Math.max(0, Math.min(durationMs || study?.video.durationMs || 0, timeMs));
    seekCounter.current++;
    setSeekRequest({ timeMs: next, token: seekCounter.current, play: true });
    setCurrentTimeMs(next);
  };
  const markViewed = (id: string) => {
    setViewed(current => {
      if (current.has(id)) return current;
      const next = new Set([...current, id]);
      try { localStorage.setItem(`classcue-viewed:${videoId}`, JSON.stringify([...next])); } catch { /* UI state only; Room study data is unaffected. */ }
      return next;
    });
  };
  const updateMarker = async (marker: Marker, change: Partial<Marker>) => {
    const nativeChange: Record<string, unknown> = {};
    if (change.importance !== undefined) nativeChange.importance = change.importance;
    if (change.excluded !== undefined) nativeChange.excluded = change.excluded;
    if (change.title !== undefined) nativeChange.title = change.title;
    if (change.note !== undefined) nativeChange.note = change.note;
    if (Object.hasOwn(change, "user_start_ms")) nativeChange.userStartMs = change.user_start_ms;
    await studyRepository.updateMarker(marker.id, nativeChange);
    setStudy(current => current ? { ...current, markers: current.markers.map(item => item.id === marker.id ? { ...item, ...change } : item) } : current);
  };
  const activeSubtitle = useMemo(() => {
    const id = activeSubtitleId(subtitles, currentTimeMs);
    return id === null ? "" : subtitles.find(subtitle => subtitle.id === id)?.text ?? "";
  }, [subtitles, currentTimeMs]);
  const reassociate = async () => {
    save();
    if (!await onReassociate()) return;
    setSeekRequest(undefined);
    setMediaError(""); setMediaRevision(value => value + 1); setReload(value => value + 1);
  };
  if (!study) return <main className="empty-state" role={error ? "alert" : "status"}>
    <span>{error || "正在读取资料…"}</span>
    {error && <button onClick={() => setReload(value => value + 1)}><RefreshCw />重试</button>}
  </main>;
  return <main className={`review-layout${panelOpen ? "" : " panel-collapsed"}`}>
    <section className="review-main">
      <VideoPlayer key={`${videoId}:${mediaRevision}`} videoRef={video} source={mediaAccess.url(videoId)} preview={isPreview}
        currentTimeMs={currentTimeMs} durationMs={durationMs || study.video.durationMs} initialPositionMs={mediaRevision > 0 ? currentTimeMs : study.video.positionMs} seekRequest={seekRequest}
        subtitle={activeSubtitle} subtitleSize={subtitleSize} onSubtitleSize={onSubtitleSize} onTime={setCurrentTimeMs} onDuration={setDurationMs} onSave={save} onError={setMediaError} />
      {(!study.video.available || mediaError) && <div className="media-warning" role="alert">
        <span>{mediaError || "视频文件不可访问，字幕、考点和复习记录仍已保留。"}</span><button onClick={() => void reassociate()}><Link2 />重新关联视频</button>
      </div>}
      {error && <div className="local-error" role="alert"><span>{error}</span><button onClick={() => setReload(value => value + 1)}><RefreshCw size={20} />重试</button></div>}
    </section>
    <section className={`review-data${transcriptOpen ? " transcript-data" : ""}`} aria-label={transcriptOpen ? "字幕全文" : "考点侧栏"}>
      {transcriptOpen ? <SubtitleList subtitles={subtitles} currentTimeMs={currentTimeMs} loading={loadingSubtitles} onSeek={seek} visible={panelOpen} /> : <div className="marker-data"><MarkerList markers={study.markers} runs={study.runs} currentTimeMs={currentTimeMs} durationMs={study.video.durationMs}
        getCurrentTimeMs={() => video.current?.currentTime === undefined ? currentTimeMs : video.current.currentTime * 1000}
        onSeek={seek} onChange={updateMarker} viewed={viewed} onViewed={markViewed}
        onCreate={async (kind, timeMs, title, note) => {
          const created = await studyRepository.createMarker(videoId, kind, timeMs, title, note);
          setStudy(current => {
            if (!current) return current;
            const exists = current.runs.some(run => run.mode === created.analysis_mode);
            return { ...current, markers: [...current.markers, created],
              runs: exists ? current.runs : [...current.runs, { mode: created.analysis_mode, name: kind === "question" ? "考题" : "手动考点", count: 1 }] };
          });
          return created;
        }} /></div>}
    </section>
  </main>;
}
