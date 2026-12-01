// Cape sharpness on the wardrobe's YOUR PLAYER stage against the REAL production art (browser dev mock, `store=prod`):
// for each cape, the stage turned to show the cape square on, one frame held, the cape cropped from the render and compared
// with the reference (the source frame area-downsampled to the same on-screen size): mean absolute error, and detail
// (gradient energy) as a share of the reference's (1 = as crisp as the source allows; below = blur; above = aliasing).
// Writes a side-by-side crop per cape (render | reference, 3× nearest) and stage.json.
//
//   node scripts/prod-art-proxy.mjs 5899 &   npx vite --port 5831 --strictPort &
//   node scripts/cosmetics-preview-qa.cjs <out dir> [base url] [dpr] [cape names…]
// Needs playwright-core (FLINT_PLAYWRIGHT) and Microsoft Edge; headless, no window.
const path = require("node:path");
const fs = require("node:fs");
const { chromium } = require(process.env.FLINT_PLAYWRIGHT || "playwright-core");

const out = path.resolve(process.argv[2] || "cosmetics-preview-qa");
const base = process.argv[3] || "http://localhost:5831";
const dpr = Number(process.argv[4] || 1.25);
const only = process.argv.slice(5);
fs.mkdirSync(out, { recursive: true });

async function measure(page, name) {
  return page.evaluate(async (name) => {
    const { api } = await import("/src/lib/api.ts");
    const { frameAt, framePlace } = await import("/src/lib/capeAnimation.ts");
    const host = document.querySelector(".store-stage-canvas");
    const { viewer, driver } = host.__stage;
    const { active } = await api.accounts();
    const view = await api.storeInventory(active, false);
    const item = view.inventory.owned.find((o) => o.name === name);
    const manifest = item.asset.animation;
    // Hold one frame: the wall clock stops for the measurement.
    const T = Date.now();
    const realNow = Date.now;
    Date.now = () => T;
    try {
      driver.prepare();
      const map = viewer.playerObject.cape.material.map;
      const texture = { renderScale: +(viewer.canvas.width / viewer.canvas.clientWidth).toFixed(2), fxaa: viewer.fxaaPass.enabled, width: map.image.width, height: map.image.height, strip: map !== viewer.capeTexture, minFilter: map.minFilter, mipmaps: map.generateMipmaps, aniso: map.anisotropy };
      viewer.playerWrapper.rotation.y = Math.PI;
      viewer.playerObject.cape.rotation.x = 0;
      viewer.playerObject.position.x = 0;
      viewer.render();
      const canvas = viewer.canvas;
      // As the screen shows it: the drawing buffer brought to the element's device pixels (the browser's bilinear scale).
      const dw = Math.round(canvas.clientWidth * devicePixelRatio), dh = Math.round(canvas.clientHeight * devicePixelRatio);
      const shot = dw === canvas.width ? await createImageBitmap(canvas) : await createImageBitmap(canvas, { resizeWidth: dw, resizeHeight: dh, resizeQuality: "medium" });
      // The cape's bounding box on the canvas.
      const V3 = viewer.camera.position.constructor;
      viewer.scene.updateMatrixWorld(true);
      const mesh = viewer.playerObject.cape.cape;
      mesh.geometry.computeBoundingBox();
      const box = mesh.geometry.boundingBox;
      let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity;
      for (const cx of [box.min.x, box.max.x]) for (const cy of [box.min.y, box.max.y]) for (const cz of [box.min.z, box.max.z]) {
        const v = new V3(cx, cy, cz).applyMatrix4(mesh.matrixWorld).project(viewer.camera);
        const px = ((v.x + 1) / 2) * dw, py = ((1 - v.y) / 2) * dh;
        x0 = Math.min(x0, px); x1 = Math.max(x1, px); y0 = Math.min(y0, py); y1 = Math.max(y1, py);
      }
      const inset = 0.04;
      const rx = x0 + (x1 - x0) * inset, ry = y0 + (y1 - y0) * inset, rw = (x1 - x0) * (1 - 2 * inset), rh = (y1 - y0) * (1 - 2 * inset);
      const W = Math.round(rw), H = Math.round(rh);
      // The reference: frame f's front (1,1)-(11,17) units at the source's own scale, area-downsampled to W×H.
      const f = frameAt(manifest, T);
      const { strip, y } = framePlace(manifest, f);
      const bytes = await api.storeCapeStrip(active, item.cosmeticId, strip, false);
      const full = await createImageBitmap(new Blob([bytes], { type: "image/png" }), { premultiplyAlpha: "none", colorSpaceConversion: "none" });
      const s = manifest.scale;
      const fw = 10 * s, fh = 16 * s;
      // A true area average (each output pixel the mean of the source pixels under it, by coverage).
      const sx0 = s * 1 + fw * inset, sy0 = y + s * 1 + fh * inset, sw = fw * (1 - 2 * inset), sh = fh * (1 - 2 * inset);
      const src = document.createElement("canvas");
      src.width = Math.ceil(sw); src.height = Math.ceil(sh);
      const sg = src.getContext("2d");
      sg.drawImage(full, Math.floor(sx0), Math.floor(sy0), src.width, src.height, 0, 0, src.width, src.height);
      const sd = sg.getImageData(0, 0, src.width, src.height).data;
      const refCanvas = document.createElement("canvas");
      refCanvas.width = W; refCanvas.height = H;
      const rg = refCanvas.getContext("2d");
      const img = rg.createImageData(W, H);
      const kx = src.width / W, ky = src.height / H;
      for (let oy = 0; oy < H; oy++) for (let ox = 0; ox < W; ox++) {
        const acc = [0, 0, 0, 0]; let wsum = 0;
        for (let iy = Math.floor(oy * ky); iy < Math.min(src.height, Math.ceil((oy + 1) * ky)); iy++) {
          const wy = Math.min(iy + 1, (oy + 1) * ky) - Math.max(iy, oy * ky);
          for (let ix = Math.floor(ox * kx); ix < Math.min(src.width, Math.ceil((ox + 1) * kx)); ix++) {
            const w = wy * (Math.min(ix + 1, (ox + 1) * kx) - Math.max(ix, ox * kx));
            const j = (iy * src.width + ix) * 4;
            for (let c = 0; c < 4; c++) acc[c] += sd[j + c] * w;
            wsum += w;
          }
        }
        const o = (oy * W + ox) * 4;
        for (let c = 0; c < 4; c++) img.data[o + c] = acc[c] / wsum;
      }
      rg.putImageData(img, 0, 0);
      const ref = refCanvas;
      const grab = (src, sx, sy, sw, sh) => {
        const c = document.createElement("canvas");
        c.width = W; c.height = H;
        const g = c.getContext("2d");
        g.imageSmoothingEnabled = false;
        g.drawImage(src, sx, sy, sw, sh, 0, 0, W, H);
        return { c, d: g.getImageData(0, 0, W, H).data };
      };
      const r = grab(shot, Math.round(rx), Math.round(ry), W, H);
      const q = grab(ref, 0, 0, W, H);
      const lum = (d, i) => 0.299 * d[i] + 0.587 * d[i + 1] + 0.114 * d[i + 2];
      let mae = 0, gr = 0, gq = 0, lr = 0, lq = 0;
      for (let yy = 0; yy < H - 1; yy++) for (let xx = 0; xx < W - 1; xx++) {
        const i = (yy * W + xx) * 4;
        lr += lum(r.d, i); lq += lum(q.d, i);
        mae += Math.abs(r.d[i] - q.d[i]) + Math.abs(r.d[i + 1] - q.d[i + 1]) + Math.abs(r.d[i + 2] - q.d[i + 2]);
        gr += Math.abs(lum(r.d, i) - lum(r.d, i + 4)) + Math.abs(lum(r.d, i) - lum(r.d, i + W * 4));
        gq += Math.abs(lum(q.d, i) - lum(q.d, i + 4)) + Math.abs(lum(q.d, i) - lum(q.d, i + W * 4));
      }
      mae /= 3 * (W - 1) * (H - 1);
      // Side by side, 3× nearest: render | reference.
      const k = 3;
      const pair = document.createElement("canvas");
      pair.width = W * k * 2 + 12; pair.height = H * k;
      const g = pair.getContext("2d");
      g.imageSmoothingEnabled = false;
      g.fillStyle = "#fff"; g.fillRect(0, 0, pair.width, pair.height);
      g.drawImage(r.c, 0, 0, W * k, H * k);
      g.drawImage(q.c, W * k + 12, 0, W * k, H * k);
      return { name, frame: f, texture, pxPerUnit: +(rh / (16 * (1 - 2 * inset))).toFixed(1), size: `${W}x${H}`, mae: +mae.toFixed(1), detail: +(gr / gq).toFixed(2), brightness: +(lr / lq).toFixed(2), detailAtSameBrightness: +((gr / gq) / (lr / lq)).toFixed(2), png: pair.toDataURL("image/png") };
    } finally {
      Date.now = realNow;
    }
  }, name);
}

(async () => {
  const browser = await chromium.launch({ channel: "msedge", headless: true });
  const rows = [];
  const names = only.length ? only : null;
  const page = await browser.newPage({ viewport: { width: 1580, height: 1016 }, deviceScaleFactor: dpr });
  page.on("pageerror", (e) => console.error("page error:", e.message));
  const list = names ?? (await (async () => {
    await page.goto(`${base}/?demo&reset&platform=windows&page=store&store=in,prod`, { waitUntil: "networkidle", timeout: 60000 });
    return page.evaluate(async () => {
      const { api } = await import("/src/lib/api.ts");
      const { active } = await api.accounts();
      const view = await api.storeInventory(active, false);
      return view.inventory.owned.filter((o) => o.kind === "cape" && o.asset?.animation && !o.test).map((o) => o.name);
    });
  })());
  for (const name of list) {
    const t0 = Date.now();
    await page.goto(`${base}/?demo&reset&platform=windows&page=store&store=in,prod&prodcape=${encodeURIComponent(name)}`, { waitUntil: "networkidle", timeout: 60000 });
    await page.waitForSelector(".store-stage-canvas", { timeout: 20000 });
    // Until the cape plays from its strips and its texture stops changing (the sharp set replaced the lighter one).
    let last = "", since = Date.now(), moving = null;
    while (Date.now() - t0 < 40000) {
      const now = await page.evaluate(() => {
        const s = document.querySelector(".store-stage-canvas")?.__stage;
        const map = s?.viewer.playerObject.cape.material.map;
        return map && map !== s.viewer.capeTexture ? `${map.image?.width}x${map.image?.height}` : "poster";
      });
      if (now !== "poster" && moving === null) moving = Date.now() - t0;
      if (now !== last) (last = now), (since = Date.now());
      else if (now !== "poster" && Date.now() - since > 4500) break;
      await page.waitForTimeout(100);
    }
    // The stage as the player sees it (three-quarter back), before the measurement turns it.
    await page.locator(".store-stage-canvas").screenshot({ path: path.join(out, `view-${name.replace(/[^w]+/g, "_")}.png`) });
    const m = await measure(page, name);
    fs.writeFileSync(path.join(out, `stage-${name.replace(/[^\w]+/g, "_")}.png`), Buffer.from(m.png.split(",")[1], "base64"));
    delete m.png;
    m.playingAfterMs = moving;
    rows.push(m);
    console.log(JSON.stringify(m));
  }
  fs.writeFileSync(path.join(out, "stage.json"), JSON.stringify(rows, null, 1));
  await browser.close();
})();
