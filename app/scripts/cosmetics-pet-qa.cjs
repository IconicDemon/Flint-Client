// Cosmetics QA against the real production art (browser dev mock, store=prod; scripts/prod-art-proxy.mjs and vite running).
// node scripts/cosmetics-pet-qa.cjs <out dir>   (FLINT_PLAYWRIGHT: playwright-core; FLINT_QA_BASE: the dev server)
// YOUR PLAYER with the production red panda (+ Crimson Bloom cape + placeholder Frost Wings): slim and classic, six angles,
// a full view and a shoulder close-up each.
const { chromium } = require(process.env.FLINT_PLAYWRIGHT || "playwright-core");
const fs = require("fs");
const out = process.argv[2];
const tag = process.argv[3] || "";
fs.mkdirSync(out, { recursive: true });
const ANGLES = [["front", 0], ["three-quarter-front", 0.6], ["right-side", -Math.PI / 2], ["back", Math.PI], ["three-quarter-back", Math.PI - 0.55], ["left-side", Math.PI / 2]];
(async () => {
  const browser = await chromium.launch({ channel: "msedge", headless: true });
  for (const slim of [false, true]) {
    const page = await browser.newPage({ viewport: { width: 1580, height: 1016 }, deviceScaleFactor: 1.25 });
    page.on("pageerror", (e) => console.error("page error:", e.message));
    await page.goto(`${process.env.FLINT_QA_BASE || "http://localhost:5831"}/?demo&reset&platform=windows&page=store&store=in,prod,v2&prodpet&prodwings${slim ? "&slim" : ""}`, { waitUntil: "networkidle", timeout: 60000 });
    await page.waitForTimeout(6000);
    for (const [name, yaw] of ANGLES) {
      const clip = await page.evaluate((yaw) => {
        const host = document.querySelector(".store-stage-canvas");
        const { viewer } = host.__stage;
        viewer.playerWrapper.rotation.y = yaw;
        viewer.render();
        const V3 = viewer.camera.position.constructor;
        viewer.scene.updateMatrixWorld(true);
        const p = new V3(-6, 2, 0).applyMatrix4(viewer.playerObject.skin.matrixWorld).project(viewer.camera);
        const r = host.getBoundingClientRect();
        const cx = r.left + ((p.x + 1) / 2) * r.width, cy = r.top + ((1 - p.y) / 2) * r.height;
        return { x: Math.max(r.left, cx - 110), y: Math.max(r.top, cy - 110), width: 220, height: 220 };
      }, yaw);
      await page.waitForTimeout(150);
      await page.evaluate((yaw) => { const { viewer } = document.querySelector(".store-stage-canvas").__stage; viewer.playerWrapper.rotation.y = yaw; viewer.render(); }, yaw);
      const f = `${tag}pet-${slim ? "slim" : "classic"}-${name}`;
      await page.locator(".store-stage-canvas").screenshot({ path: `${out}/${f}.png` });
      await page.screenshot({ path: `${out}/${f}-closeup.png`, clip });
      console.log(f);
    }
    await page.close();
  }
  await browser.close();
})();
