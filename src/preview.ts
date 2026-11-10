import type { Folder, Marker, Preferences, SharePreview, Subtitle, Video } from "./types";
import { sortVideos } from "./utils";

// Deliberately synthetic and reachable only through the explicit browser preview.
const videos: Video[] = [
  { id: "preview-1", name: "合成示例 · 课堂复习", durationMs: 720000, size: 48 * 1024 ** 2, hash: "synthetic-preview-only", folderId: null, addedAt: 2, subtitleCount: 120, markerCount: 5, positionMs: 70000, available: true, copied: false, thumbnailUrl: null },
  { id: "preview-2", name: "合成示例 · 尚未导入学习包", durationMs: 360000, size: 24 * 1024 ** 2, hash: "synthetic-preview-only-2", folderId: "folder-1", addedAt: 1, subtitleCount: 0, markerCount: 0, positionMs: 0, available: false, copied: false, thumbnailUrl: null },
];
let folders: Folder[] = [{ id: "folder-1", name: "示例分组", parentId: null }, { id: "folder-2", name: "第二章", parentId: "folder-1" }];
const subtitles: Subtitle[] = Array.from({ length: 120 }, (_, id) => ({
  id, start_ms: id * 6000, end_ms: id * 6000 + 5000,
  text: id % 4 === 0 ? `合成字幕 ${id + 1}：比较条件与结论，留意适用范围。这是一段较长的合成文本，用于检查字幕换行、字体放大与动态列表行高。` : `合成字幕 ${id + 1}：回顾定义，并结合例子理解。`,
}));
const markers: Marker[] = Array.from({ length: 5 }, (_, index) => ({
  id: `marker-${index}`, start_ms: 60000 + index * 90000, end_ms: 90000 + index * 90000,
  title: ["定义与适用条件", "比较两种情形", "推导的关键步骤", "容易混淆的边界", "本节结论"][index],
  note: "合成复习资料，用于检查界面交互。", source_quote: "首先明确条件，再判断结论是否成立。", trigger_phrase: "重点",
  confidence: 0.9, analysis_mode: "medium_recall", user_start_ms: null, importance: index === 1 ? "important" : "standard", excluded: false,
}));
let preferences: Preferences = { onboardingDone: false, copyVideos: false, subtitleSize: 24 };
const runs = [{ mode: "medium_recall", name: "平衡重点", count: 5 }, { mode: "custom_empty", name: "合成零考点方案", count: 0 }];
const find = (id: unknown) => { const item = videos.find(video => video.id === id); if (!item) throw new Error("示例视频不存在"); return item; };
const id = () => `preview-${Date.now()}-${Math.random().toString(36).slice(2)}`;
let pending: SharePreview | null = null;

export async function previewExecute(action: string, args: Record<string, unknown> = {}): Promise<any> {
  switch (action) {
    case "listLibrary": {
      const breadcrumbs: Folder[] = [];
      let current = folders.find(folder => folder.id === args.folderId);
      const visited = new Set<string>();
      while (current && !visited.has(current.id)) {
        visited.add(current.id); breadcrumbs.unshift(current);
        current = folders.find(folder => folder.id === current?.parentId);
      }
      return { videos: sortVideos(videos.filter(video => video.folderId === args.folderId), String(args.sort)), folders: folders.filter(folder => folder.parentId === args.folderId), breadcrumbs };
    }
    case "getStudy": return { video: find(args.videoId), markers: args.videoId === "preview-1" ? markers.map(marker => ({ ...marker })) : [], runs: args.videoId === "preview-1" ? runs : [] };
    case "getSubtitles": return { subtitles: args.videoId === "preview-1" ? subtitles.slice(Number(args.offset), Number(args.offset) + Number(args.limit)) : [], total: args.videoId === "preview-1" ? subtitles.length : 0 };
    case "updateMarker": {
      const marker = markers.find(item => item.id === args.id);
      if (!marker) throw new Error("考点不存在");
      if (typeof args.importance === "string") marker.importance = args.importance as Marker["importance"];
      if (typeof args.excluded === "boolean") marker.excluded = args.excluded;
      if (typeof args.title === "string") marker.title = args.title;
      if (typeof args.note === "string") marker.note = args.note;
      if (Object.hasOwn(args, "userStartMs")) marker.user_start_ms = args.userStartMs as number | null;
      return { ...marker };
    }
    case "createMarker": {
      const video = find(args.videoId);
      if (video.id !== "preview-1") throw new Error("此合成预览仅支持示例课程编辑");
      const question = args.kind === "question";
      const mode = question ? "question_extraction" : "custom_manual_points";
      const time = Math.max(0, Math.min(video.durationMs - 1, Number(args.timeMs)));
      const marker: Marker = { id: id(), start_ms: time, end_ms: time + 1, title: String(args.name), note: String(args.note),
        source_quote: "", trigger_phrase: "MANUAL-preview", confidence: 1, analysis_mode: mode, user_start_ms: null,
        importance: "standard", excluded: false, origin: "manual" };
      markers.push(marker);
      if (!runs.some(run => run.mode === mode)) runs.push({ mode, name: question ? "考题" : "手动考点", count: 0 });
      return { ...marker };
    }
    case "saveProgress": find(args.videoId).positionMs = Number(args.positionMs); return {};
    case "getPreferences": return { ...preferences };
    case "savePreferences": preferences = { ...preferences, ...args }; return {};
    case "createFolder": folders.push({ id: id(), name: String(args.name), parentId: args.parentId as string | null }); return {};
    case "renameFolder": { const folder = folders.find(item => item.id === args.id); if (folder) folder.name = String(args.name); return {}; }
    case "deleteFolder": {
      const folder = folders.find(item => item.id === args.id);
      if (folders.some(item => item.parentId === args.id) || videos.some(item => item.folderId === args.id)) throw new Error("请先移走分组中的视频和子分组");
      folders = folders.filter(item => item !== folder); return {};
    }
    case "renameVideo": find(args.id).name = String(args.name); return {};
    case "moveVideo": find(args.id).folderId = args.folderId as string | null; return {};
    case "removeVideo": { const index = videos.findIndex(video => video.id === args.id); if (index >= 0) videos.splice(index, 1); return {}; }
    case "search": {
      const query = String(args.query).toLocaleLowerCase();
      const hits = videos.flatMap(video => [
        ...(video.name.toLocaleLowerCase().includes(query) ? [{ videoId: video.id, videoName: video.name, kind: "video", text: video.name, timeMs: 0 }] : []),
        ...(video.id === "preview-1" ? subtitles.filter(subtitle => subtitle.text.includes(query)).map(subtitle => ({ videoId: video.id, videoName: video.name, kind: "subtitle", text: subtitle.text, timeMs: subtitle.start_ms })) : []),
        ...(video.id === "preview-1" ? markers.filter(marker => `${marker.title}${marker.note}${marker.source_quote}`.includes(query)).map(marker => ({ videoId: video.id, videoName: video.name, kind: "marker", text: marker.title, timeMs: marker.user_start_ms ?? marker.start_ms })) : []),
      ]);
      const offset = Number(args.offset ?? 0);
      return { hits: hits.slice(offset, offset + 50), more: hits.length > offset + 50 };
    }
    case "previewShare":
      pending = { token: id(), videoId: "preview-1", name: videos[0]?.name ?? "合成示例", durationMs: 720000, subtitleCount: 120, markerCount: 5, runs, alreadyImported: true, canImport: true, blockReason: null, durationWarning: "合成诊断：存在可接受的时长尾差。" };
      return pending;
    case "confirmShare": if (!pending || args.token !== pending.token) throw new Error("请重新预览"); return { videoId: pending.videoId };
    case "pickVideos": throw new Error("浏览器预览不读取真实视频，请在安卓应用中选择");
    case "reassociate": throw new Error("浏览器预览不读取真实视频");
    case "cancelOperation": return {};
    default: throw new Error(`预览不支持：${action}`);
  }
}
