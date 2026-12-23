// Development only: the REAL production Flint Store catalog and cosmetic art for the browser dev mock (`?demo&store=prod`,
// lib/devMockProd.ts), so previews can be checked against every real animated cape. Read-only public GETs, nothing else:
// - /catalog/cosmetics, /catalog/community: https://store.flintclient.com/api/v1/catalog/{cosmetics,community}/ (public);
// - /creators: https://store.flintclient.com/api/v1/creators/ (public: the partner creators, their logos and banners);
// - /art?u=<url>: a file the catalog lists, only from Flint's public art hosts (kept on disk, by URL, for the next run).
// No sign-in, no session, no cookies, no purchases. CORS open to the local dev server.
//
//   node scripts/prod-art-proxy.mjs [port=5899] [cache dir=<tmp>/flint-prod-art]
import http from "node:http";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import crypto from "node:crypto";

const port = Number(process.argv[2] || 5899);
const cacheDir = path.resolve(process.argv[3] || path.join(os.tmpdir(), "flint-prod-art"));
fs.mkdirSync(cacheDir, { recursive: true });
const STORE = "https://store.flintclient.com";
const CATALOGS = { "/catalog/cosmetics": "/api/v1/catalog/cosmetics/", "/catalog/community": "/api/v1/catalog/community/", "/creators": "/api/v1/creators/" };
const ART = [/^https:\/\/vkqzlqjbpvxrskwpvijt\.supabase\.co\/storage\/v1\/object\/public\/cosmetic-assets\//, /^https:\/\/assets\.flintclient\.com\//, /^https:\/\/store\.flintclient\.com\/media\/creator\//];
const headers = { "access-control-allow-origin": "*", "cache-control": "no-store" };

async function get(url) {
  for (let attempt = 1; ; attempt++) {
    try {
      const r = await fetch(url, { headers: { "user-agent": "flint-dev-mock" } });
      if (!r.ok) throw new Error(`HTTP ${r.status}`);
      return Buffer.from(await r.arrayBuffer());
    } catch (e) {
      if (attempt >= 4) throw e;
      await new Promise((r) => setTimeout(r, 400 * attempt));
    }
  }
}

http
  .createServer(async (req, res) => {
    try {
      const url = new URL(req.url, "http://x");
      if (req.method !== "GET") throw Object.assign(new Error("GET only"), { code: 405 });
      if (CATALOGS[url.pathname]) {
        // The last copy when the Store can't be reached a moment.
        const copy = path.join(cacheDir, url.pathname.slice(1).replaceAll("/", "-") + ".json");
        let body;
        try {
          body = await get(STORE + CATALOGS[url.pathname]);
          fs.writeFileSync(copy, body);
        } catch (e) {
          if (!fs.existsSync(copy)) throw e;
          body = fs.readFileSync(copy);
        }
        res.writeHead(200, { ...headers, "content-type": "application/json" });
        return res.end(body);
      }
      if (url.pathname === "/art") {
        const u = url.searchParams.get("u") ?? "";
        if (!ART.some((re) => re.test(u))) throw Object.assign(new Error("not a Flint art address"), { code: 403 });
        const file = path.join(cacheDir, crypto.createHash("sha256").update(u).digest("hex"));
        let body;
        try {
          body = fs.readFileSync(file);
        } catch {
          body = await get(u);
          fs.writeFileSync(file, body);
        }
        res.writeHead(200, { ...headers, "content-type": u.endsWith(".json") ? "application/json" : "application/octet-stream" });
        return res.end(body);
      }
      throw Object.assign(new Error("not found"), { code: 404 });
    } catch (e) {
      res.writeHead(e.code || 502, headers);
      res.end(String(e.message));
    }
  })
  .listen(port, () => console.log(`prod art proxy on http://localhost:${port} (cache ${cacheDir})`));
