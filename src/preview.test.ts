import { describe, expect, it } from "vitest";
import { previewExecute } from "./preview";

describe("explicit synthetic browser adapter", () => {
  it("has no external media or private data in library records", async () => {
    const result = await previewExecute("listLibrary", { folderId: null, sort: "name" });
    expect(result.videos.length).toBeGreaterThan(0);
    expect(result.videos[0].hash).toContain("synthetic-preview-only");
    expect(result.videos[0].thumbnailUrl).toBeNull();
  });
  it("pages synthetic subtitles and retains a zero-result scheme", async () => {
    const result = await previewExecute("getSubtitles", { videoId: "preview-1", offset: 100, limit: 20 });
    expect(result.subtitles).toHaveLength(20);
    expect(result.total).toBe(120);
    const study = await previewExecute("getStudy", { videoId: "preview-1" });
    expect(study.runs.some((run: { count: number }) => run.count === 0)).toBe(true);
  });
  it("requires its preview token before synthetic confirmation", async () => {
    await expect(previewExecute("confirmShare", { token: "wrong" })).rejects.toThrow();
    const preview = await previewExecute("previewShare");
    expect(preview.alreadyImported).toBe(true);
    const result = await previewExecute("confirmShare", { token: preview.token });
    expect(result.videoId).toBe("preview-1");
  });
  it("never pretends browser file access succeeded", async () => {
    await expect(previewExecute("pickVideos")).rejects.toThrow("浏览器预览不读取真实视频");
    await expect(previewExecute("reassociate")).rejects.toThrow();
  });
});
