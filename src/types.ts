export interface Video {
  id: string;
  name: string;
  durationMs: number;
  size: number;
  hash: string;
  folderId: string | null;
  addedAt: number;
  subtitleCount: number;
  markerCount: number;
  positionMs: number;
  available: boolean;
  copied: boolean;
  thumbnailUrl: string | null;
}
export interface Folder { id: string; name: string; parentId: string | null }
export interface Library { videos: Video[]; folders: Folder[]; breadcrumbs: Folder[] }
export interface Subtitle { id: number; start_ms: number; end_ms: number; text: string }
export type Importance = "standard" | "important" | "critical";
export interface Marker {
  id: string;
  start_ms: number;
  end_ms: number;
  title: string;
  note: string;
  source_quote: string;
  trigger_phrase: string;
  confidence: number;
  analysis_mode: string;
  user_start_ms: number | null;
  importance: Importance;
  excluded: boolean;
  origin?: "analysis" | "manual";
}
export interface AnalysisRun { mode: string; name: string; count: number }
export interface Study { video: Video; markers: Marker[]; runs: AnalysisRun[] }
export interface SharePreview {
  token: string;
  videoId: string;
  name: string;
  durationMs: number;
  subtitleCount: number;
  markerCount: number;
  runs: AnalysisRun[];
  alreadyImported: boolean;
  canImport: boolean;
  blockReason: string | null;
  durationWarning?: string | null;
}
export interface Operation { phase: string; name?: string; progress: number }
export interface SearchHit { videoId: string; videoName: string; kind: string; text: string; timeMs: number }
export interface Preferences { onboardingDone: boolean; copyVideos: boolean; subtitleSize: number }
