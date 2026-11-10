import { Capacitor, registerPlugin } from "@capacitor/core";
import type { PluginListenerHandle } from "@capacitor/core";
import type { Library, Marker, Study, Subtitle, SharePreview, Operation, Preferences, SearchHit } from "./types";

interface NativePlugin {
  execute(options: { action: string; [key: string]: unknown }): Promise<any>;
  pickVideos(options: { copy: boolean; folderId: string | null }): Promise<{ cancelled: boolean }>;
  previewShare(options: { videoId?: string }): Promise<SharePreview & { cancelled?: boolean }>;
  reassociate(options: { videoId: string }): Promise<{ cancelled: boolean }>;
  addListener(name: "operation", listener: (event: Operation) => void): Promise<PluginListenerHandle>;
}
const plugin = registerPlugin<NativePlugin>("ClassCue");
export const isAndroid = Capacitor.isNativePlatform();
export const isPreview = !isAndroid && new URLSearchParams(location.search).get("preview") === "1";

async function execute(action: string, args: Record<string, unknown> = {}) {
  if (!isAndroid) {
    if (!isPreview) throw new Error("请在安卓应用中打开；浏览器预览使用 ?preview=1，不会保存真实资料。");
    const { previewExecute } = await import("./preview");
    return previewExecute(action, args);
  }
  return plugin.execute({ action, ...args });
}
export const libraryRepository = {
  list: (folderId: string | null, sort = "time") => execute("listLibrary", { folderId, sort }) as Promise<Library>,
  createFolder: (name: string, parentId: string | null) => execute("createFolder", { name, parentId }),
  renameFolder: (id: string, name: string) => execute("renameFolder", { id, name }),
  deleteFolder: (id: string) => execute("deleteFolder", { id }),
  renameVideo: (id: string, name: string) => execute("renameVideo", { id, name }),
  moveVideo: (id: string, folderId: string | null) => execute("moveVideo", { id, folderId }),
  removeVideo: (id: string) => execute("removeVideo", { id }),
  search: (query: string, offset = 0) => execute("search", { query, offset }) as Promise<{ hits: SearchHit[]; more: boolean }>,
};
export const studyRepository = {
  get: (videoId: string) => execute("getStudy", { videoId }) as Promise<Study>,
  subtitles: (videoId: string, offset = 0, limit = 500) => execute("getSubtitles", { videoId, offset, limit }) as Promise<{ subtitles: Subtitle[]; total: number }>,
  updateMarker: (id: string, change: Record<string, unknown>) => execute("updateMarker", { id, ...change }),
  createMarker: (videoId: string, kind: "point" | "question", timeMs: number, name: string, note: string) =>
    execute("createMarker", { videoId, kind, timeMs, name, note }) as Promise<Marker>,
};
export const progressRepository = {
  save: (videoId: string, positionMs: number) => execute("saveProgress", { videoId, positionMs }),
  preferences: () => execute("getPreferences") as Promise<Preferences>,
  savePreferences: (change: Partial<Preferences>) => execute("savePreferences", change),
};
export const mediaAccess = {
  pick: (copy: boolean, folderId: string | null) => isAndroid ? plugin.pickVideos({ copy, folderId }) : execute("pickVideos"),
  reassociate: (videoId: string) => isAndroid ? plugin.reassociate({ videoId }) : execute("reassociate", { videoId }),
  url: (videoId: string) => `/__classcue_media/${encodeURIComponent(videoId)}`,
  cancel: () => execute("cancelOperation"),
};
export const studyImport = {
  preview: (videoId?: string) => isAndroid ? plugin.previewShare({ videoId }) : execute("previewShare", { videoId }) as Promise<SharePreview & { cancelled?: boolean }>,
  confirm: (token: string) => execute("confirmShare", { token }) as Promise<{ videoId: string }>,
};
export async function onOperation(listener: (event: Operation) => void) {
  if (!isAndroid) return { remove: async () => {} };
  return plugin.addListener("operation", listener);
}
