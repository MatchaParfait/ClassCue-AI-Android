import { useCallback, useEffect, useRef, useState } from "react";
import { App as CapacitorApp } from "@capacitor/app";
import { ArrowLeft, Cable, Check, FileInput, ListVideo, LoaderCircle, MoreVertical, PanelRightClose, PanelRightOpen, Plus, Search, Settings2, X } from "lucide-react";
import { isAndroid, isPreview, libraryRepository, mediaAccess, onOperation, progressRepository, studyImport } from "./native";
import type { Operation, Preferences, SearchHit, SharePreview } from "./types";
import { errorMessage, formatTime } from "./utils";
import { LibraryView } from "./components/LibraryView";
import { Modal } from "./components/Modal";
import { ReviewView } from "./components/ReviewView";
import { TransferView, type TransferSelection } from "./components/TransferView";

type Overlay = "preferences" | "search" | "welcome" | "reviewTools" | null;
const operationLabels: Record<string, string> = { hash: "正在校验视频", copy: "正在复制视频", import: "正在导入学习资料", preview: "正在预览学习包", idle: "正在完成" };
export default function App() {
  const [folderId, setFolderId] = useState<string | null>(null);
  const [link, setLink] = useState<TransferSelection | null>(null);
  const closeLink = useCallback(() => { setLink(null); setRefreshKey(value => value + 1); }, []);
  const parent = useRef<string | null>(null);
  const [review, setReview] = useState<{ id: string; timeMs?: number; token: number } | null>(() => {
    try {
      const id = localStorage.getItem("classcue-review-session");
      return id ? { id, token: Date.now() } : null;
    } catch { return null; }
  });
  const [preferences, setPreferences] = useState<Preferences>({ onboardingDone: true, copyVideos: false, subtitleSize: 24 });
  const [reviewName, setReviewName] = useState("");
  const [reviewPanelOpen, setReviewPanelOpen] = useState(true);
  const [reviewTranscriptOpen, setReviewTranscriptOpen] = useState(false);
  const [overlay, setOverlay] = useState<Overlay>(null);
  const [plan, setPlan] = useState<SharePreview | null>(null);
  const [operation, setOperation] = useState<Operation | null>(null);
  const [busy, setBusy] = useState(false);
  const lock = useRef(false);
  const [error, setError] = useState("");
  const [refreshKey, setRefreshKey] = useState(0);
  const [query, setQuery] = useState("");
  const [hits, setHits] = useState<SearchHit[]>([]);
  const [more, setMore] = useState(false);
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState("");
  const searchSequence = useRef(0);
  const [committing, setCommitting] = useState(false);
  const closeOverlay = useCallback(() => setOverlay(null), []);
  const closePlan = useCallback(() => { if (!committing) setPlan(null); }, [committing]);
  const setParent = useCallback((value: string | null) => { parent.current = value; }, []);
  const refresh = () => setRefreshKey(value => value + 1);
  const openVideo = (id: string, timeMs?: number) => {
    if (review?.id !== id) setReviewName("");
    if (review && review.id !== id) {
      window.dispatchEvent(new Event("classcue-save-progress"));
      try { localStorage.removeItem(`classcue-viewed:${review.id}`); } catch { /* UI-only state can fall back to memory. */ }
    }
    setOverlay(null); setReview({ id, timeMs, token: Date.now() });
  };
  const leaveReview = () => {
    window.dispatchEvent(new Event("classcue-save-progress"));
    if (review) try { localStorage.removeItem(`classcue-viewed:${review.id}`); } catch { /* UI-only state. */ }
    setReview(null); refresh();
  };
  const routeRef = useRef({ review, folderId, overlay, plan, busy, committing, link });
  routeRef.current = { review, folderId, overlay, plan, busy, committing, link };
  useEffect(() => {
    try {
      if (review) localStorage.setItem("classcue-review-session", review.id);
      else localStorage.removeItem("classcue-review-session");
    } catch { /* Room remains authoritative for all study data and progress. */ }
  }, [review?.id]);
  useEffect(() => {
    let active = true;
    void progressRepository.preferences().then(value => {
      if (!active) return;
      setPreferences(value);
      if (!value.onboardingDone) setOverlay("welcome");
    }).catch(failure => { if (active) setError(errorMessage(failure)); });
    const subscription = onOperation(event => { if (active) setOperation(event); });
    return () => { active = false; void subscription.then(listener => listener.remove()); };
  }, []);
  useEffect(() => {
    if (!isAndroid) return;
    const listener = CapacitorApp.addListener("backButton", () => {
      const state = routeRef.current;
      if (state.plan) { if (!state.committing) setPlan(null); return; }
      if (state.overlay) { setOverlay(null); return; }
      if (state.busy) return;
      const handled = !window.dispatchEvent(new CustomEvent("classcue-back", { cancelable: true }));
      if (handled) return;
      if (state.link) { setLink(null); refresh(); return; }
      if (state.review) {
        window.dispatchEvent(new Event("classcue-save-progress"));
        try { localStorage.removeItem(`classcue-viewed:${state.review.id}`); } catch { /* UI-only state. */ }
        setReview(null); refresh(); return;
      }
      if (state.folderId) { setFolderId(parent.current); return; }
      void CapacitorApp.exitApp();
    });
    return () => { void listener.then(value => value.remove()); };
  }, []);
  useEffect(() => {
    if (overlay !== "search") return;
    const sequence = ++searchSequence.current;
    setSearchError("");
    if (!query.trim()) { setHits([]); setMore(false); setSearching(false); return; }
    setSearching(true);
    const timer = setTimeout(() => {
      void libraryRepository.search(query.trim()).then(value => {
        if (searchSequence.current !== sequence) return;
        setHits(value.hits); setMore(value.more);
      }).catch(failure => { if (searchSequence.current === sequence) setSearchError(errorMessage(failure)); })
        .finally(() => { if (searchSequence.current === sequence) setSearching(false); });
    }, 250);
    return () => { clearTimeout(timer); searchSequence.current++; };
  }, [query, overlay]);
  const perform = async (task: () => Promise<unknown>) => {
    if (lock.current) return;
    lock.current = true; setBusy(true); setError(""); setOperation({ phase: "准备中", progress: -1 });
    try { await task(); }
    catch (failure) { setError(errorMessage(failure)); }
    finally { lock.current = false; setBusy(false); setOperation(null); refresh(); }
  };
  const importShare = (videoId?: string) => void perform(async () => {
    const result = await studyImport.preview(videoId);
    if (!result.cancelled) setPlan(result);
  });
  const confirmShare = async () => {
    if (!plan || !plan.canImport || lock.current) return;
    setCommitting(true);
    await perform(async () => {
      try {
        const result = await studyImport.confirm(plan.token);
        setPlan(null); openVideo(result.videoId);
      } catch (failure) { setPlan(null); throw failure; }
    });
    setCommitting(false);
  };
  const updatePreferences = async (change: Partial<Preferences>) => {
    try { await progressRepository.savePreferences(change); setPreferences(value => ({ ...value, ...change })); }
    catch (failure) { setError(errorMessage(failure)); }
  };
  const finishWelcome = () => { void updatePreferences({ onboardingDone: true }); setOverlay(null); };
  const loadMore = async () => {
    if (searching) return;
    const sequence = searchSequence.current;
    setSearching(true);
    try {
      const result = await libraryRepository.search(query.trim(), hits.length);
      if (sequence === searchSequence.current) { setHits(value => [...value, ...result.hits]); setMore(result.more); }
    } catch (failure) { setSearchError(errorMessage(failure)); }
    finally { if (sequence === searchSequence.current) setSearching(false); }
  };
  const reviewTools = [
    { label: "搜索视频、字幕和考点", Icon: Search, action: () => setOverlay("search" as Overlay) },
    { label: "导入学习包", Icon: FileInput, action: () => importShare(review?.id) },
    { label: reviewTranscriptOpen ? "返回考点" : "查看字幕全文", Icon: ListVideo, active: reviewTranscriptOpen,
      action: () => { setReviewTranscriptOpen(value => !value); setReviewPanelOpen(true); } },
    { label: reviewPanelOpen ? "收起侧栏" : "显示侧栏", Icon: reviewPanelOpen ? PanelRightClose : PanelRightOpen, active: !reviewPanelOpen,
      action: () => setReviewPanelOpen(value => !value) },
    { label: "设置", Icon: Settings2, action: () => setOverlay("preferences" as Overlay) },
  ];
  return <div className={`app-shell${review && !link ? " reviewing" : ""}`}>
    <header className="app-header">
      {(review || link) && <button className="icon-button" title="返回视频库" aria-label="返回视频库" onClick={link ? closeLink : leaveReview}><ArrowLeft /></button>}
      <a className="brand" href="#" onClick={event => { event.preventDefault(); if (link) closeLink(); else if (review) leaveReview(); else setFolderId(null); }}><img src="/brand/app-icon.png" alt="" /><strong>ClassCue</strong><span>课堂复习</span></a>
      {link ? <h1 className="review-header-title">设备传输</h1> : review ? <>
        <h1 className="review-header-title" title={reviewName}>{reviewName || "复习"}</h1>
        <nav className="review-toolbar-actions" aria-label="复习工具">{reviewTools.map(({ label, Icon, action, active }) =>
          <button key={label} className={`icon-button${active ? " selected" : ""}`} title={label} aria-label={label} disabled={busy} onClick={action}><Icon /></button>)}</nav>
        <button className="icon-button review-menu-button" title="更多操作" aria-label="更多操作" disabled={busy} onClick={() => setOverlay("reviewTools")}><MoreVertical /></button>
      </> : <div className="header-actions"><button className="icon-button" title="搜索" aria-label="搜索视频、字幕和考点" disabled={busy} onClick={() => setOverlay("search")}><Search /></button>
        <button className="icon-button" title="连接电脑" aria-label="连接电脑" disabled={busy} onClick={() => setLink({ folder_id: folderId })}><Cable /></button>
        <button title="导入学习包" aria-label="导入学习包" disabled={busy} onClick={() => importShare()}><FileInput /><span>学习包</span></button>
        <button className="primary" title="添加视频" aria-label="添加视频" disabled={busy} onClick={() => void perform(() => mediaAccess.pick(preferences.copyVideos, folderId))}><Plus /><span>添加视频</span></button>
        <button className="icon-button" title="设置" aria-label="设置" onClick={() => setOverlay("preferences")}><Settings2 /></button></div>}
    </header>
    {isPreview && <div className="preview-banner">浏览器预览 · 全部资料为合成示例，不读取真实文件，不验证视频播放</div>}
    {error && <div className="error-line" role="alert"><span>{error}</span><button className="icon-button" title="关闭错误" aria-label="关闭错误" onClick={() => setError("")}><X /></button></div>}
    {link ? <TransferView selection={link} onClose={closeLink} /> : review ? <ReviewView key={review.id} videoId={review.id} navigationTimeMs={review.timeMs} navigationToken={review.token} subtitleSize={preferences.subtitleSize}
      panelOpen={reviewPanelOpen} transcriptOpen={reviewTranscriptOpen} onName={setReviewName}
      onSubtitleSize={value => void updatePreferences({ subtitleSize: value })}
      onReassociate={async () => {
        let linked = false;
        await perform(async () => { const result = await mediaAccess.reassociate(review.id); linked = !result.cancelled; });
        return linked;
      }} onError={setError} />
      : <LibraryView folderId={folderId} onFolder={setFolderId} onParent={setParent} onOpen={openVideo} onImport={importShare} onSend={setLink} refreshKey={refreshKey} />}
    {overlay === "reviewTools" && <Modal title="复习工具" onClose={closeOverlay}>
      <div className="review-tools-menu">{reviewTools.map(({ label, Icon, action }) => <button key={label} onClick={() => { setOverlay(null); action(); }}><Icon />{label}</button>)}</div>
    </Modal>}
    {busy && <div className="operation-backdrop"><section className="operation" role="status" aria-live="polite"><LoaderCircle className="spin" /><h2>{operationLabels[operation?.phase ?? ""] ?? operation?.phase ?? "正在处理"}</h2>
      {operation?.name && <p>{operation.name}</p>}<progress max={1} value={operation && operation.progress >= 0 ? Math.min(1, operation.progress) : undefined} />
      {!committing && <button onClick={() => void mediaAccess.cancel().catch(failure => setError(errorMessage(failure)))}>取消</button>}</section></div>}
    {plan && !busy && <Modal title="导入学习包" onClose={closePlan} busy={committing}>
      <div className="share-target"><FileInput size={28} /><div><h3>{plan.name}</h3><span>{formatTime(plan.durationMs)}</span></div><Check className="success-icon" /></div>
      <dl className="import-counts"><div><dt>字幕</dt><dd>{plan.subtitleCount}</dd></div><div><dt>考点</dt><dd>{plan.markerCount}</dd></div><div><dt>方案</dt><dd>{plan.runs.length}</dd></div></dl>
      <ul className="run-list">{plan.runs.map(run => <li key={run.mode}>{run.name}<span>{run.count} 个考点</span></li>)}</ul>
      {plan.alreadyImported && <p className="success">此学习包已导入，不会覆盖本机调整。</p>}
      {plan.durationWarning && <p className="warning" role="status">{plan.durationWarning}</p>}
      {plan.blockReason && <p className="error" role="alert">{plan.blockReason}</p>}
      <div className="modal-actions"><button onClick={closePlan}>取消</button><button className="primary" disabled={!plan.canImport || committing} onClick={() => void confirmShare()}>{plan.alreadyImported ? "打开复习" : "确认导入"}</button></div>
    </Modal>}
    {overlay === "preferences" && <Modal title="设置" onClose={closeOverlay}>
      <label className="checkbox-row"><input type="checkbox" checked={preferences.copyVideos} onChange={event => void updatePreferences({ copyVideos: event.target.checked })} /><span>添加视频时复制到应用内</span></label>
      <label className="field">字幕大小 <output>{preferences.subtitleSize}</output><input type="range" min={16} max={40} step={2} value={preferences.subtitleSize} onChange={event => void updatePreferences({ subtitleSize: Number(event.target.value) })} /></label>
      <div className="settings-about"><img src="/brand/app-icon.png" alt="" /><div><strong>ClassCue Android</strong><span>本机视频库与学习包 v1</span></div></div>
    </Modal>}
    {overlay === "welcome" && <Modal title="开始复习" onClose={finishWelcome}>
      <img className="welcome-logo" src="/brand/app-icon.png" alt="ClassCue" /><h3>ClassCue 课堂复习</h3>
      <div className="welcome-steps"><span>1 选择本地视频</span><span>2 导入对应学习包</span><span>3 查看字幕和考点</span></div>
      <p className="muted">学习包不含视频。视频与学习资料仅保存在本机。</p><div className="modal-actions"><button className="primary" onClick={finishWelcome}>进入视频库</button></div>
    </Modal>}
    {overlay === "search" && <Modal title="搜索" onClose={closeOverlay} wide>
      <label className="search-input"><Search /><input autoFocus type="search" placeholder="视频、字幕或考点" aria-label="搜索内容" value={query} onChange={event => setQuery(event.target.value)} /></label>
      {searchError && <p className="error" role="alert">{searchError}</p>}
      <div className="search-results">{hits.map((hit, index) => <button key={`${hit.videoId}:${hit.kind}:${hit.timeMs}:${index}`} className="search-result" onClick={() => openVideo(hit.videoId, hit.kind === "video" ? undefined : hit.timeMs)}>
        <span className="search-result-meta"><strong>{hit.videoName}</strong><span>{hit.kind === "subtitle" ? "字幕" : hit.kind === "marker" ? "考点" : "视频"} {hit.kind !== "video" && formatTime(hit.timeMs)}</span></span><span>{hit.text}</span>
      </button>)}</div>
      {searching && <p className="muted" role="status">正在搜索…</p>}
      {!searching && query.trim() && !hits.length && !searchError && <p className="muted">没有匹配的资料</p>}
      {more && <button disabled={searching} onClick={() => void loadMore()}>加载更多</button>}
    </Modal>}
  </div>;
}
