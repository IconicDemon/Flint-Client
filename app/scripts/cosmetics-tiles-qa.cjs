// Cosmetics QA against the real production art (browser dev mock, store=prod; scripts/prod-art-proxy.mjs and vite running).
// node scripts/cosmetics-tiles-qa.cjs <out dir>   (FLINT_PLAYWRIGHT: playwright-core; FLINT_QA_BASE: the dev server)
// Hover every animated cape tile in Cosmetics → Capes: time to first moving frame, distinct frames in 1.5 s, canvas vs on-screen size.
const { chromium } = require(process.env.FLINT_PLAYWRIGHT || "playwright-core");
const fs = require("fs");
const out = process.argv[2] || ".";
const query = process.argv[3] || "store=in,prod";
(async () => {
  const browser = await chromium.launch({ channel: "msedge", headless: true });
  const page = await browser.newPage({ viewport: { width: 1580, height: 1016 }, deviceScaleFactor: 1.25 });
  page.on("pageerror", (e) => console.error("page error:", e.message));
  await page.goto(`${process.env.FLINT_QA_BASE || "http://localhost:5831"}/?demo&reset&platform=windows&page=store&${query}`, { waitUntil: "networkidle", timeout: 60000 });
  await page.waitForTimeout(3000);
  const rows = [];
  const done = new Set();
  for (let pass = 0; pass < 40; pass++) {
  const ids = (await page.evaluate(() => [...document.querySelectorAll(".fc-tile[data-id]")].filter((t) => t.querySelector(".fc-chip svg") && !t.textContent.includes("TEST")).map((t) => [t.dataset.id, t.querySelector(".fc-tile-name")?.textContent]))).filter(([id]) => !done.has(id));
  if (!ids.length) { const moved = await page.evaluate(() => { const g = [...document.querySelectorAll(".fc-tile")].at(-1); const sc = g && g.closest(".fc-gridpanel, .wd-main-body") ; const el = document.querySelector(".fc-tile")?.parentElement; let p = el; while (p && p.scrollHeight <= p.clientHeight + 2) p = p.parentElement; if (!p) return false; const before = p.scrollTop; p.scrollTop += 400; return p.scrollTop !== before; }); if (!moved) break; await page.waitForTimeout(400); continue; }
  for (const [id, name] of ids) { done.add(id);
    const tile = page.locator(`.fc-tile[data-id="${id}"]`);
    await tile.scrollIntoViewIfNeeded();
    await page.mouse.move(5, 5);
    await page.waitForTimeout(150);
    const box = await tile.boundingBox();
    const t0 = Date.now();
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 3);
    let ready = null;
    while (Date.now() - t0 < 20000) {
      if (await page.evaluate((id) => !!document.querySelector(`.fc-tile[data-id="${id}"] .store-art-frames.is-ready`), id)) { ready = Date.now() - t0; break; }
      await page.waitForTimeout(25);
    }
    let sharp = null;
    while (ready !== null && Date.now() - t0 < 20000) {
      if (await page.evaluate((id) => !!document.querySelector(`.fc-tile[data-id="${id}"] .store-art-frames[data-sharp]`), id)) { sharp = Date.now() - t0; break; }
      await page.waitForTimeout(25);
    }
    let distinct = 0, size = null;
    if (ready !== null) {
      const seen = new Set();
      for (let i = 0; i < 30; i++) {
        const r = await page.evaluate((id) => { const c = document.querySelector(`.fc-tile[data-id="${id}"] .store-art-frames`); const b = c.getBoundingClientRect(); return { h: c.toDataURL().slice(-200) + c.toDataURL().length, w: c.width, ch: c.height, cssW: b.width, cssH: b.height }; }, id);
        seen.add(r.h); size = `${r.w}x${r.ch} canvas, ${Math.round(r.cssW * 1.25)}x${Math.round(r.cssH * 1.25)} device px`;
        await page.waitForTimeout(50);
      }
      distinct = seen.size;
      await page.locator(`.fc-tile[data-id="${id}"] .fc-tile-art`).screenshot({ path: `${out}/tile-${name.replace(/[^\w]+/g, "_")}.png` });
    }
    rows.push({ name, ready, sharp, distinct, size });
    console.log(JSON.stringify(rows.at(-1)));
  }
  }
  fs.writeFileSync(`${out}/tiles.json`, JSON.stringify(rows, null, 1));
  await browser.close();
})();
