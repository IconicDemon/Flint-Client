// Cosmetics QA against the real production art (browser dev mock, store=prod; scripts/prod-art-proxy.mjs and vite running).
// node scripts/cosmetics-select-qa.cjs <out dir>   (FLINT_PLAYWRIGHT: playwright-core; FLINT_QA_BASE: the dev server; SHOTS=1; HOVER_MS=500)
// Click each animated cape tile in Cosmetics → Capes: time until YOUR PLAYER plays its full frames, frames shown in 1.5 s,
// worst gap between frame changes (render loop), and the stage's texture.
const { chromium } = require(process.env.FLINT_PLAYWRIGHT || "playwright-core");
const fs = require("fs");
const out = process.argv[2] || ".";
(async () => {
  const browser = await chromium.launch({ channel: "msedge", headless: true });
  const page = await browser.newPage({ viewport: { width: 1580, height: 1016 }, deviceScaleFactor: 1.25 });
  page.on("pageerror", (e) => console.error("page error:", e.message));
  await page.goto(`${process.env.FLINT_QA_BASE || "http://localhost:5831"}/?demo&reset&platform=windows&page=store&store=in,prod`, { waitUntil: "networkidle", timeout: 60000 });
  await page.waitForTimeout(4000);
  const rows = [];
  const done = new Set();
  for (let pass = 0; pass < 40; pass++) {
    const ids = (await page.evaluate(() => [...document.querySelectorAll(".fc-tile[data-id]")].filter((t) => t.querySelector(".fc-chip svg") && !t.textContent.includes("TEST")).map((t) => [t.dataset.id, t.querySelector(".fc-tile-name")?.textContent]))).filter(([id]) => !done.has(id));
    if (!ids.length) {
      const moved = await page.evaluate(() => { let p = document.querySelector(".fc-tile")?.parentElement; while (p && p.scrollHeight <= p.clientHeight + 2) p = p.parentElement; if (!p) return false; const b = p.scrollTop; p.scrollTop += 400; return p.scrollTop !== b; });
      if (!moved) break;
      await page.waitForTimeout(400);
      continue;
    }
    for (const [id, name] of ids) {
      done.add(id);
      await page.locator(`.fc-tile[data-id="${id}"] .fc-tile-hit`).scrollIntoViewIfNeeded();
      // HOVER_MS: the pointer rests on the tile this long before the click (as a person looks before clicking).
      if (process.env.HOVER_MS) {
        await page.locator(`.fc-tile[data-id="${id}"] .fc-tile-hit`).hover();
        await page.waitForTimeout(Number(process.env.HOVER_MS));
      }
      await page.evaluate(() => (window.__t0 = performance.now()));
      await page.locator(`.fc-tile[data-id="${id}"] .fc-tile-hit`).click();
      // Poll inside the page every animation frame: when the stage's cape first shows strip frames, then frame changes.
      const r = await page.evaluate(async (hold) => {
        const s = document.querySelector(".store-stage-canvas").__stage;
        const t0 = window.__t0;
        let first = null, lastMap = null, lastOff = null, changes = 0, lastChange = null, worst = 0;
        const end = t0 + 15000;
        while (performance.now() < end) {
          await new Promise((r) => requestAnimationFrame(r));
          const map = s.viewer.playerObject.cape.material.map;
          const strip = map && map !== s.viewer.capeTexture;
          const now = performance.now();
          if (strip && first === null) first = now - t0;
          if (first !== null) {
            const off = map.offset.y;
            if (map !== lastMap || off !== lastOff) {
              if (lastChange !== null) worst = Math.max(worst, now - lastChange);
              changes++;
              lastChange = now;
            }
            lastMap = map; lastOff = off;
            if (now - t0 - first > hold) break;
          }
        }
        const map = s.viewer.playerObject.cape.material.map;
        return { playsAfterMs: first && Math.round(first), framesIn1500ms: changes, worstGapMs: Math.round(worst), texture: map && map.image ? `${map.image.width}x${map.image.height}` : null };
      }, process.env.SHOTS ? 300 : 1500);
      // The cape on YOUR PLAYER right after it started playing, as the player sees it (three-quarter back).
      if (process.env.SHOTS) await page.locator(".store-stage-canvas").screenshot({ path: `${out}/select-${name.replace(/[^\w]+/g, "_")}.png` });
      rows.push({ name, ...r });
      console.log(JSON.stringify(rows.at(-1)));
    }
  }
  fs.writeFileSync(`${out}/select.json`, JSON.stringify(rows, null, 1));
  await browser.close();
})();
