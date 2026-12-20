import { useEffect, useRef, useState } from "react";
import { ArrowUpDown, ChevronRight, FileInput, FileVideo, Folder as FolderIcon, FolderInput, FolderPlus, MoreHorizontal, Pencil, Play, RefreshCw, Send, Trash2 } from "lucide-react";
import { libraryRepository } from "../native";
import type { Folder, Library, Video } from "../types";
import { errorMessage, folderLabel, formatSize, formatTime } from "../utils";
import { Modal } from "./Modal";
import type { TransferSelection } from "./TransferView";
import { DraggableVideo, FolderDropTarget, LibraryDragArea, type FolderDestination } from "./LibraryDrag";

type Edit = { kind: "create" } | { kind: "renameFolder"; folder: Folder } | { kind: "removeFolder"; folder: Folder }
  | { kind: "rename"; video: Video } | { kind: "remove"; video: Video } | { kind: "move"; video: Video } | null;

export function LibraryView({ folderId, onFolder, onParent, onOpen, onImport, onSend, refreshKey }: {
  folderId: string | null; onFolder: (id: string | null) => void; onParent: (id: string | null) => void;
  onOpen: (id: string) => void; onImport: (id?: string) => void; refreshKey: number;
  onSend: (selection: TransferSelection) => void;
}) {
  const [library, setLibrary] = useState<Library>({ videos: [], folders: [], breadcrumbs: [] });
  const [sort, setSort] = useState("time");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [edit, setEdit] = useState<Edit>(null);
  const [name, setName] = useState("");
  const [menu, setMenu] = useState<string | null>(null);
  const [allFolders, setAllFolders] = useState<Folder[]>([]);
  const [destination, setDestination] = useState("");
  const [busy, setBusy] = useState(false);
  const [moveMessage, setMoveMessage] = useState("");
  const lock = useRef(false);
  const [reload, setReload] = useState(0);
  useEffect(() => {
    let active = true;
    setLoading(true); setError(""); setMenu(null); setMoveMessage("");
    void libraryRepository.list(folderId, sort).then(result => {
      if (!active) return;
      setLibrary(result);
      const currentIndex = result.breadcrumbs.findIndex(item => item.id === folderId);
      onParent(currentIndex >= 0 ? result.breadcrumbs[currentIndex].parentId : result.breadcrumbs.at(-1)?.parentId ?? null);
    }).catch(failure => { if (active) setError(errorMessage(failure)); }).finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [folderId, sort, refreshKey, reload]);

  useEffect(() => {
    if (edit?.kind !== "move") return;
    let active = true;
    const collect = async () => {
      const result: Folder[] = [], queue: (string | null)[] = [null], visited = new Set<string | null>();
      while (queue.length) {
        const id = queue.shift()!;
        if (visited.has(id)) continue;
        visited.add(id);
        const page = await libraryRepository.list(id);
        result.push(...page.folders);
        queue.push(...page.folders.map(folder => folder.id));
      }
      if (active) setAllFolders(result);
    };
    void collect().catch(failure => { if (active) setError(errorMessage(failure)); });
    return () => { active = false; };
  }, [edit]);
  const close = () => { if (!busy) { setEdit(null); setError(""); } };
  const openEdit = (value: Edit) => {
    setMenu(null); setError(""); setEdit(value);
    setName(value?.kind === "rename" ? value.video.name : value?.kind === "renameFolder" ? value.folder.name : "");
    setDestination(value?.kind === "move" ? value.video.folderId ?? "" : "");
  };
  const apply = async () => {
    if (!edit || lock.current) return;
    lock.current = true; setBusy(true); setError("");
    try {
      switch (edit.kind) {
        case "create": if (!name.trim()) throw new Error("请输入分组名称"); await libraryRepository.createFolder(name.trim(), folderId); break;
        case "renameFolder": if (!name.trim()) throw new Error("请输入分组名称"); await libraryRepository.renameFolder(edit.folder.id, name.trim()); break;
        case "removeFolder": await libraryRepository.deleteFolder(edit.folder.id); break;
        case "rename": if (!name.trim()) throw new Error("请输入显示名称"); await libraryRepository.renameVideo(edit.video.id, name.trim()); break;
        case "remove": await libraryRepository.removeVideo(edit.video.id); break;
        case "move": await libraryRepository.moveVideo(edit.video.id, destination || null); break;
      }
      setEdit(null); setReload(value => value + 1);
    } catch (failure) { setError(errorMessage(failure)); }
    finally { lock.current = false; setBusy(false); }
  };
  const titles = { create: "新建分组", renameFolder: "重命名分组", removeFolder: "移除分组", rename: "修改显示名称", remove: "移除视频", move: "移到分组" };
  const move = async (video: Video, target: FolderDestination) => {
    if (lock.current || video.folderId === target.folderId) return;
    lock.current = true; setBusy(true); setMenu(null); setError(""); setMoveMessage("正在移动视频…");
    try {
      await libraryRepository.moveVideo(video.id, target.folderId);
      setLibrary(current => ({ ...current, videos: current.videos.filter(item => item.id !== video.id) }));
      setMoveMessage(`已移到“${target.name}”`);
    } catch (failure) { setMoveMessage(""); setError(errorMessage(failure)); }
    finally { lock.current = false; setBusy(false); }
  };
  const unavailable = busy || loading || edit !== null;
  return <LibraryDragArea disabled={unavailable} scope={`${folderId}:${sort}:${refreshKey}`} onMove={move}><main className="library" aria-busy={busy}>
    <div className="library-heading"><div><h1>视频库</h1><span className="muted">{library.videos.length} 个视频 · {library.folders.length} 个分组</span></div>
      <button disabled={busy} onClick={() => openEdit({ kind: "create" })}><FolderPlus />新建分组</button></div>
    <div className="library-toolbar">
      <nav className="breadcrumbs" aria-label="分组路径"><FolderDropTarget breadcrumb folderId={null} name="全部视频" disabled={busy} current={folderId === null} onOpen={() => onFolder(null)}>全部视频</FolderDropTarget>
        {library.breadcrumbs.map(folder => <span key={folder.id}><ChevronRight size={16} /><FolderDropTarget breadcrumb folderId={folder.id} name={folder.name} disabled={busy} current={folder.id === folderId} onOpen={() => onFolder(folder.id)}>{folder.name}</FolderDropTarget></span>)}</nav>
      <label className="sort-control"><ArrowUpDown size={20} /><select aria-label="排序" disabled={busy} value={sort} onChange={event => setSort(event.target.value)}><option value="time">最近添加</option><option value="name">名称</option><option value="progress">复习进度</option></select></label>
    </div>
    {moveMessage && <div className="library-move-status" role="status"><FolderInput size={20} /><span>{moveMessage}</span></div>}
    {!edit && error && <div className="error-line" role="alert"><span>{error}</span><button onClick={() => setReload(value => value + 1)}><RefreshCw />重试</button></div>}
    {loading ? <div className="empty-state" role="status">正在读取视频库…</div> : <>
      {library.folders.length > 0 && <section className="folder-list" aria-label="分组">{library.folders.map(folder => <FolderDropTarget folderId={folder.id} name={folder.name} disabled={busy} key={folder.id}>
        <button className="folder-open" disabled={busy} onClick={() => onFolder(folder.id)}><FolderIcon /><strong>{folder.name}</strong><ChevronRight /></button>
        <button className="icon-button" disabled={busy} aria-label={`发送分组 ${folder.name} 到电脑`} title="发送到电脑（开发中）" aria-haspopup="dialog" onClick={() => onSend({ folder_id: folder.id, title: folder.name })}><Send size={20} /></button>
        <button className="icon-button" disabled={busy} aria-label={`重命名分组 ${folder.name}`} title="重命名分组" onClick={() => openEdit({ kind: "renameFolder", folder })}><Pencil size={20} /></button>
        <button className="icon-button" disabled={busy} aria-label={`移除分组 ${folder.name}`} title="移除分组" onClick={() => openEdit({ kind: "removeFolder", folder })}><Trash2 size={20} /></button>
      </FolderDropTarget>)}</section>}
      <section className="video-grid" aria-label="视频">{library.videos.map(video => <DraggableVideo video={video} disabled={unavailable} onOpen={() => onOpen(video.id)} key={video.id}>
        <div className="video-item-body"><button className="video-title" disabled={busy} onClick={() => onOpen(video.id)}>{video.name}</button>
          <div className="video-information"><span>{video.subtitleCount} 条字幕</span><span>{video.markerCount} 个考点</span><span>{formatSize(video.size)}</span></div>
          {!video.available && <span className="file-unavailable">视频不可访问</span>}
          <div className="video-progress-track" aria-label={`复习进度 ${Math.round(video.positionMs / Math.max(1, video.durationMs) * 100)}%`}><span style={{ width: `${Math.min(100, video.positionMs / Math.max(1, video.durationMs) * 100)}%` }} /></div>
        </div>
        <footer className="video-actions"><button className="review-button" disabled={busy} onClick={() => onOpen(video.id)}><Play size={18} />{video.positionMs > 0 ? `继续 ${formatTime(video.positionMs)}` : "开始复习"}</button>
          <div className="item-menu"><button className="icon-button" disabled={busy} aria-label={`${video.name} 的更多操作`} title="更多操作" aria-expanded={menu === video.id} onClick={() => setMenu(menu === video.id ? null : video.id)}><MoreHorizontal /></button>
            {menu === video.id && <><button className="menu-dismiss" aria-label="关闭更多操作" onClick={() => setMenu(null)} /><div className="menu-items">
              <button onClick={() => { setMenu(null); onImport(video.id); }}><FileInput size={20} />导入学习包</button>
              <button title="发送到电脑（开发中）" aria-haspopup="dialog" onClick={event => {
                event.currentTarget.closest(".item-menu")?.querySelector<HTMLButtonElement>("button[aria-expanded]")?.focus();
                setMenu(null); onSend({ video_id: video.id, title: video.name });
              }}><Send size={20} />发送到电脑</button>
              <button onClick={() => openEdit({ kind: "rename", video })}><Pencil size={20} />修改显示名称</button>
              <button onClick={() => openEdit({ kind: "move", video })}><FolderInput size={20} />移到分组</button>
              <button className="danger-text" onClick={() => openEdit({ kind: "remove", video })}><Trash2 size={20} />移除视频</button>
            </div></>}
          </div></footer>
      </DraggableVideo>)}</section>
      {!library.videos.length && <div className="empty-state"><FileVideo size={40} /><h2>还没有视频</h2></div>}
    </>}
    {edit && <Modal title={titles[edit.kind]} onClose={close} busy={busy}>
      {["create", "rename", "renameFolder"].includes(edit.kind) && <label className="field">名称<input autoFocus value={name} maxLength={200} onChange={event => setName(event.target.value)} onKeyDown={event => { if (event.key === "Enter") void apply(); }} /></label>}
      {edit.kind === "remove" && <p>移除“{edit.video.name}”及其字幕、考点和本机复习记录？{edit.video.copied ? "同时删除应用内的视频副本；原始视频文件不受影响。" : "不会删除原始视频文件。"}</p>}
      {edit.kind === "removeFolder" && <p>移除分组“{edit.folder.name}”？其中的视频与子分组会移回根目录，不会删除原始视频或学习资料。</p>}
      {edit.kind === "move" && <label className="field">目标分组<select value={destination} onChange={event => setDestination(event.target.value)}><option value="">全部视频</option>{allFolders.map(folder => <option value={folder.id} key={folder.id}>{folderLabel(folder, allFolders)}</option>)}</select></label>}
      {error && <p className="error" role="alert">{error}</p>}
      <div className="modal-actions"><button disabled={busy} onClick={close}>取消</button><button className={edit.kind.startsWith("remove") ? "danger" : "primary"} disabled={busy || ((edit.kind === "create" || edit.kind.startsWith("rename")) && !name.trim())} onClick={() => void apply()}>{busy ? "正在保存…" : "确认"}</button></div>
    </Modal>}
  </main></LibraryDragArea>;
}
