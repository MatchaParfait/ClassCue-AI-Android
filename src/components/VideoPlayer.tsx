import { useCallback, useEffect, useRef, useState, type RefObject } from "react";
import { Captions, Maximize, Minimize, Pause, Play, RotateCcw, Type, Volume2, VolumeX } from "lucide-react";
import { formatTime } from "../utils";

export interface PlayerSeek { timeMs: number; token: number; play?: boolean }
export function VideoPlayer({ videoRef, source, preview, currentTimeMs, durationMs, initialPositionMs, seekRequest, subtitle, subtitleSize, onSubtitleSize, onTime, onDuration, onSave, onError }: {
  videoRef: RefObject<HTMLVideoElement>; source: string; preview: boolean; currentTimeMs: number; durationMs: number;
  initialPositionMs: number; seekRequest?: PlayerSeek; subtitle: string; subtitleSize: number; onSubtitleSize: (value: number) => void;
  onTime: (value: number) => void; onDuration: (value: number) => void; onSave: () => void; onError: (value: string) => void;
}) {
  const frame = useRef<HTMLDivElement>(null);
  const settingsPanel = useRef<HTMLDivElement>(null);
  const settingsButton = useRef<HTMLButtonElement>(null);
  const [playing, setPlaying] = useState(false);
  const [muted, setMuted] = useState(false);
  const [speed, setSpeed] = useState(1);
  const [captions, setCaptions] = useState(true);
  const [subtitleSettings, setSubtitleSettings] = useState(false);
  const [fullscreen, setFullscreen] = useState(false);
  const consumed = useRef<number | null>(null);
  const restored = useRef(false);
  const latest = useRef({ onTime, onDuration, onSave, onError, initialPositionMs, seekRequest });
  latest.current = { onTime, onDuration, onSave, onError, initialPositionMs, seekRequest };
  const applySeek = useCallback((element: HTMLVideoElement) => {
    const request = latest.current.seekRequest;
    if (!request || consumed.current === request.token || element.readyState < 1 || !Number.isFinite(element.duration)) return false;
    const next = Math.max(0, Math.min(request.timeMs / 1000, element.duration));
    element.currentTime = next;
    latest.current.onTime(next * 1000);
    consumed.current = request.token;
    restored.current = true;
    if (request.play) void element.play().catch(() => { /* The visible play control remains available if activation expired. */ });
    return true;
  }, []);
  useEffect(() => { restored.current = false; consumed.current = null; setPlaying(false); }, [source]);
  useEffect(() => {
    if (preview && seekRequest) { onTime(Math.max(0, Math.min(durationMs, seekRequest.timeMs))); return; }
    const element = videoRef.current;
    if (element) applySeek(element);
  }, [seekRequest?.token, source, preview, applySeek]);
  useEffect(() => {
    const sync = () => setFullscreen(document.fullscreenElement === frame.current);
    const back = (event: Event) => {
      if (event.defaultPrevented) return;
      if (document.fullscreenElement === frame.current) { event.preventDefault(); event.stopImmediatePropagation(); void document.exitFullscreen(); }
      else if (subtitleSettings) { event.preventDefault(); event.stopImmediatePropagation(); setSubtitleSettings(false); }
    };
    document.addEventListener("fullscreenchange", sync);
    window.addEventListener("classcue-back", back);
    return () => { document.removeEventListener("fullscreenchange", sync); window.removeEventListener("classcue-back", back); };
  }, [subtitleSettings]);
  useEffect(() => {
    if (!subtitleSettings) return;
    const outside = (event: PointerEvent) => {
      if (!settingsPanel.current?.contains(event.target as Node) && !settingsButton.current?.contains(event.target as Node)) setSubtitleSettings(false);
    };
    const escape = (event: KeyboardEvent) => { if (event.key === "Escape") { setSubtitleSettings(false); settingsButton.current?.focus(); } };
    document.addEventListener("pointerdown", outside);
    document.addEventListener("keydown", escape);
    return () => { document.removeEventListener("pointerdown", outside); document.removeEventListener("keydown", escape); };
  }, [subtitleSettings]);
  const togglePlay = async () => {
    const element = videoRef.current;
    if (!element || preview) return;
    if (!element.paused) { element.pause(); return; }
    try { await element.play(); }
    catch { onError("视频无法播放，请检查文件授权或设备支持的视频编码。"); }
  };
  const seek = (value: number) => {
    const next = Math.max(0, Math.min(durationMs, value));
    if (videoRef.current && videoRef.current.readyState >= 1) videoRef.current.currentTime = next / 1000;
    onTime(next);
  };
  const toggleFullscreen = async () => {
    try {
      if (document.fullscreenElement) await document.exitFullscreen();
      else await frame.current?.requestFullscreen();
    } catch { onError("当前窗口无法进入全屏，请重试。"); }
  };
  return <div className="video-frame" ref={frame}>
    <div className="video-canvas">
      {preview ? <div className="preview-player"><Play size={52} /><span>合成预览 · 无视频媒体</span></div> : <video ref={videoRef} src={source} playsInline preload="metadata"
      onLoadedMetadata={event => {
        const element = event.currentTarget;
        if (!Number.isFinite(element.duration) || element.duration <= 0) return;
        onError("");
        onDuration(element.duration * 1000);
        if (applySeek(element) || restored.current) return;
        const next = Math.max(0, Math.min(latest.current.initialPositionMs / 1000, element.duration));
        element.currentTime = next; onTime(next * 1000); restored.current = true;
      }}
      onDurationChange={event => {
        const value = event.currentTarget.duration;
        if (Number.isFinite(value) && value > 0) onDuration(value * 1000);
        applySeek(event.currentTarget);
      }}
      onTimeUpdate={event => onTime(event.currentTarget.currentTime * 1000)}
      onPlay={() => setPlaying(true)} onPause={() => { setPlaying(false); onSave(); }} onEnded={() => { setPlaying(false); onSave(); }}
      onRateChange={event => setSpeed(event.currentTarget.playbackRate)}
      onVolumeChange={event => setMuted(event.currentTarget.muted)}
      onError={event => {
        const code = event.currentTarget.error?.code;
        onError(code === 3 ? "视频解码失败，设备可能不支持该编码。字幕与考点仍已保留。"
          : "视频无法读取或格式不受支持，请重新关联文件。字幕与考点仍已保留。");
      }} onClick={() => void togglePlay()} />}
      {captions && subtitle && <div className="video-subtitle" style={{ fontSize: `${subtitleSize}px` }} aria-live="off">{subtitle}</div>}
    </div>
    {subtitleSettings && <div className="subtitle-settings" ref={settingsPanel}><label>字幕大小 <output>{subtitleSize}</output><input aria-label="字幕大小" type="range" min={16} max={40} step={2} value={subtitleSize} onChange={event => onSubtitleSize(Number(event.target.value))} /></label>
      <button onClick={() => { onSubtitleSize(24); setSubtitleSettings(false); }}><RotateCcw size={20} />恢复默认</button></div>}
    <div className="player-controls">
      <div className="player-timeline">
        <span className="player-time">{formatTime(currentTimeMs)} / {formatTime(durationMs)}</span>
        <input aria-label="播放进度" aria-valuetext={`${formatTime(currentTimeMs)} / ${formatTime(durationMs)}`} type="range" min={0} max={durationMs || 1} step={100} value={Math.min(currentTimeMs, durationMs)} disabled={durationMs <= 0} onChange={event => seek(Number(event.target.value))} onPointerUp={onSave} onKeyUp={onSave} />
      </div>
      <div className="player-toolbar">
        <button aria-label={playing ? "暂停" : "播放"} title={playing ? "暂停" : "播放"} disabled={preview} onClick={() => void togglePlay()}>{playing ? <Pause /> : <Play />}</button>
        <div className="player-tool-spacer" />
        <button aria-label={muted ? "取消静音" : "静音"} title={muted ? "取消静音" : "静音"} aria-pressed={muted} disabled={preview} onClick={() => { const element = videoRef.current; if (element) { element.muted = !element.muted; setMuted(element.muted); } }}>{muted ? <VolumeX /> : <Volume2 />}</button>
        <button aria-label="字幕" title="字幕" aria-pressed={captions} className={captions ? "caption-enabled" : ""} onClick={() => setCaptions(value => !value)}><Captions /></button>
        <button className="player-font-size-button" ref={settingsButton} aria-label="字幕设置" title="字幕设置" aria-expanded={subtitleSettings} onClick={() => setSubtitleSettings(value => !value)}><Type /></button>
        <select aria-label="播放速度" title="播放速度" value={speed} disabled={preview} onChange={event => { const value = Number(event.target.value); if (videoRef.current) videoRef.current.playbackRate = value; setSpeed(value); }}>
          {[0.5, 0.75, 1, 1.25, 1.5, 2].map(value => <option value={value} key={value}>{value}x</option>)}
        </select>
        <button title={fullscreen ? "退出全屏" : "全屏"} aria-label={fullscreen ? "退出全屏" : "全屏"} onClick={() => void toggleFullscreen()}>{fullscreen ? <Minimize /> : <Maximize />}</button>
      </div>
    </div>
  </div>;
}
