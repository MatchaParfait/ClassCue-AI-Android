/* Explicit synthetic preview acceptance; never attach to an Android/private-data session. */
const path = require("node:path");
const fs = require("node:fs");
const assert = require("node:assert/strict");
const { chromium } = require(process.argv[2] || process.env.CLASSCUE_PLAYWRIGHT_MODULE || "playwright");

(async () => {
  const output = path.resolve(".runtime/qa");
  fs.mkdirSync(output, { recursive: true });
  const browser = await chromium.launch({ channel: "msedge", headless: true });
  const reports = [];
  try {
    for (const [width, height] of [[1280, 800], [900, 1200], [600, 900], [390, 844]]) {
      const context = await browser.newContext({ viewport: { width, height }, reducedMotion: "reduce" });
      const page = await context.newPage();
      const errors = [];
      page.on("pageerror", error => errors.push(error.message));
      const responses = [];
      page.on("response", response => { if (response.status() >= 400) responses.push(`${response.status()} ${response.url()}`); });
      await page.goto("http://127.0.0.1:5191/?preview=1");
      await page.getByRole("button", { name: "进入视频库" }).click();
      await page.getByRole("heading", { name: "视频库", exact: true }).waitFor();
      await page.evaluate(() => document.fonts.ready);
      const libraryOverflow = await page.evaluate(() => document.documentElement.scrollWidth > innerWidth);
      assert.equal(libraryOverflow, false, `${width}: library horizontal overflow`);
      await page.screenshot({ path: path.join(output, `library-${width}.png`), fullPage: true });
      await page.getByRole("button", { name: "新建分组", exact: true }).click();
      const name = page.getByLabel("名称", { exact: true });
      await name.fill("合成测试分组");
      await page.getByRole("button", { name: "确认", exact: true }).click();
      await page.getByRole("button", { name: "合成测试分组", exact: true }).waitFor();
      await page.getByRole("button", { name: "导入学习包", exact: true }).click();
      await page.getByRole("dialog", { name: "导入学习包" }).waitFor();
      await page.getByText("合成诊断：存在可接受的时长尾差。", { exact: true }).waitFor();
      assert.equal(await page.getByRole("button", { name: "打开复习", exact: true }).isEnabled(), true, "duration warning must not block an otherwise valid preview");
      await page.screenshot({ path: path.join(output, `import-${width}.png`), fullPage: true });
      await page.getByRole("button", { name: "打开复习", exact: true }).click();
      await page.getByRole("heading", { name: "合成示例 · 课堂复习", exact: true }).waitFor();
      assert.equal(await page.getByRole("button", { name: "播放", exact: true }).isDisabled(), true, "preview must not claim real media playback");
      await page.locator(".marker-main").first().click();
      await page.getByRole("combobox", { name: "考点方案" }).selectOption("custom_empty");
      await page.getByRole("heading", { name: "此方案没有考点" }).waitFor();
      await page.getByRole("combobox", { name: "考点方案" }).selectOption("medium_recall");
      await page.locator(".marker-item").first().getByRole("button", { name: "很重要", exact: true }).click();
      await page.waitForFunction(() => document.querySelector('.marker-item button[aria-label="很重要"]')?.getAttribute("aria-pressed") === "true");
      assert.equal(await page.locator(".marker-item").first().getByRole("button", { name: "很重要", exact: true }).getAttribute("aria-pressed"), "true");
      await page.getByRole("button", { name: /调整跳转时间：/ }).first().click();
      await page.getByRole("button", { name: "保存当前播放位置", exact: true }).click();
      await page.locator(".marker-item").first().getByText("已调整", { exact: true }).waitFor();
      await page.getByRole("button", { name: /移除考点：/ }).first().click();
      await page.getByRole("button", { name: "撤销", exact: true }).click();
      await page.getByRole("tab", { name: "已看", exact: true }).click();
      assert.equal(await page.locator(".marker-main").count(), 1);
      await page.getByRole("tab", { name: "全部", exact: true }).click();
      await page.getByRole("button", { name: "字幕设置", exact: true }).click();
      await page.getByRole("slider", { name: "字幕大小", exact: true }).focus();
      await page.getByRole("slider", { name: "字幕大小", exact: true }).press("End");
      await page.getByRole("button", { name: "字幕设置", exact: true }).click();
      if (width <= 680) {
        await page.getByRole("tab", { name: "字幕", exact: true }).click();
        await page.locator(".compact-subtitle-data .subtitle-row").first().waitFor();
        await page.screenshot({ path: path.join(output, `subtitles-${width}.png`), fullPage: true });
        await page.getByRole("tab", { name: "考点", exact: true }).click();
      } else await page.locator(".review-main .subtitle-row").first().waitFor();
      await page.getByRole("button", { name: "搜索视频、字幕和考点" }).click();
      await page.getByRole("searchbox", { name: "搜索内容" }).fill("定义");
      await page.locator(".search-result").first().click();
      const reviewOverflow = await page.evaluate(() => document.documentElement.scrollWidth > innerWidth);
      assert.equal(reviewOverflow, false, `${width}: review horizontal overflow`);
      const bounds = await page.evaluate(() => {
        const media = document.querySelector(".video-frame").getBoundingClientRect();
        const markers = document.querySelector(".review-sidebar").getBoundingClientRect();
        return { mediaBottom: media.bottom, markerTop: markers.top, markerBottom: markers.bottom, height: innerHeight };
      });
      assert.ok(bounds.mediaBottom <= height + 1 && bounds.markerBottom <= height + 1, `${width}: review is outside viewport`);
      await page.screenshot({ path: path.join(output, `review-${width}.png`), fullPage: true });
      await page.reload();
      await page.getByRole("button", { name: "进入视频库", exact: true }).click();
      await page.locator(".marker-item.viewed").first().waitFor();
      await page.getByRole("button", { name: "返回视频库", exact: true }).click();
      assert.equal(await page.evaluate(() => localStorage.getItem("classcue-viewed:preview-1")), null, "explicit leave clears only viewed UI session");
      assert.deepEqual(errors, [], `${width}: page errors`);
      assert.deepEqual(responses, [], `${width}: failed assets`);
      reports.push({ width, height, libraryOverflow, reviewOverflow, bounds, errors, failedResponses: responses });
      await context.close();
    }
  } finally { await browser.close(); }
  console.log(JSON.stringify(reports, null, 2));
})().catch(error => { console.error(error); process.exitCode = 1; });
