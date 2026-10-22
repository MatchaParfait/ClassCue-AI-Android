// Adapted from ClassCue-AI 4e1362c frontend/src/utils.ts (MIT).
import type { Folder, Marker, Subtitle, Video } from "./types";

export function formatTime(milliseconds: number): string {
  const seconds = Math.max(0, Math.floor((Number.isFinite(milliseconds) ? milliseconds : 0) / 1000));
  const hours = Math.floor(seconds / 3600);
  return hours > 0
    ? `${hours}:${String(Math.floor(seconds % 3600 / 60)).padStart(2, "0")}:${String(seconds % 60).padStart(2, "0")}`
    : `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
}

export function markerJumpTime(marker: Pick<Marker, "user_start_ms" | "start_ms">): number {
  return marker.user_start_ms ?? marker.start_ms;
}

export function captureJumpTime(milliseconds: number, durationMs: number): number {
  if (!Number.isFinite(milliseconds)) throw new Error("无法读取当前播放位置");
  return Math.floor(Math.max(0, durationMs > 0 ? Math.min(durationMs, milliseconds) : milliseconds) / 1000) * 1000;
}

export function filterMarkers(markers: Marker[], mode: string, filter: string, viewed: ReadonlySet<string>): Marker[] {
  return markers.filter(marker => marker.analysis_mode === mode && !marker.excluded)
    .filter(marker => filter === "all" || viewed.has(marker.id) === (filter === "viewed"))
    .sort((a, b) => a.start_ms - b.start_ms || a.id.localeCompare(b.id));
}

export function activeSubtitleId(subtitles: Subtitle[], timeMs: number): number | null {
  return subtitles.find(subtitle => timeMs >= subtitle.start_ms && timeMs < subtitle.end_ms)?.id ?? null;
}

export function formatSize(bytes: number): string {
  return bytes >= 1024 ** 3 ? `${(bytes / 1024 ** 3).toFixed(1)} GB` : `${Math.max(0, bytes / 1024 ** 2).toFixed(0)} MB`;
}

export function folderLabel(folder: Folder, folders: Folder[]): string {
  const names = [folder.name];
  const visited = new Set([folder.id]);
  let parentId = folder.parentId;
  while (parentId && !visited.has(parentId)) {
    visited.add(parentId);
    const parent = folders.find(item => item.id === parentId);
    if (!parent) break;
    names.unshift(parent.name);
    parentId = parent.parentId;
  }
  return names.join(" / ");
}

export function sortVideos(videos: Video[], sort: string): Video[] {
  return [...videos].sort(sort === "name" ? (a, b) => a.name.localeCompare(b.name, "zh-CN")
    : sort === "progress" ? (a, b) => b.positionMs / Math.max(1, b.durationMs) - a.positionMs / Math.max(1, a.durationMs)
      : (a, b) => b.addedAt - a.addedAt);
}

export function errorMessage(error: unknown): string {
  return error instanceof Error ? error.message : String(error);
}
