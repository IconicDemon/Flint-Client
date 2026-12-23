// Flint's seasonal sprites (the snowman, the sleigh and its reindeer), rendered from box models defined below: boxes at
// 16 texels a block with per-texel colours, a directional light, soft ambient and cast shadows, rendered orthographically and
// supersampled into transparent sprite sheets at @1x, @2x and @3x. Run at build or QA time only (no runtime cost):
//   node app/scripts/season-art/render.mjs [outDir]
// Output: snowman@{1,2,3}x.png and sleigh@{1,2,3}x.png (frames side by side) and art.json (frame sizes) in outDir
// (default app/src/assets/season/art).
import { deflateSync } from "node:zlib";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const OUT = process.argv[2] ?? join(dirname(fileURLToPath(import.meta.url)), "../../src/assets/season/art");
const ONLY = process.env.ONLY ?? "";

// ---------- maths ----------
const rad = (d) => (d * Math.PI) / 180;
// Affine 3x4, row-major [r00 r01 r02 tx; r10 r11 r12 ty; r20 r21 r22 tz].
const I = () => [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0];
const mul = (a, b) => {
  const o = new Array(12);
  for (let r = 0; r < 3; r++) {
    for (let c = 0; c < 4; c++) {
      o[r * 4 + c] = a[r * 4] * b[c] + a[r * 4 + 1] * b[4 + c] + a[r * 4 + 2] * b[8 + c] + (c === 3 ? a[r * 4 + 3] : 0);
    }
  }
  return o;
};
const T = (x, y, z) => [1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z];
const RX = (d) => { const c = Math.cos(rad(d)), s = Math.sin(rad(d)); return [1, 0, 0, 0, 0, c, -s, 0, 0, s, c, 0]; };
const RY = (d) => { const c = Math.cos(rad(d)), s = Math.sin(rad(d)); return [c, 0, s, 0, 0, 1, 0, 0, -s, 0, c, 0]; };
const RZ = (d) => { const c = Math.cos(rad(d)), s = Math.sin(rad(d)); return [c, -s, 0, 0, s, c, 0, 0, 0, 0, 1, 0]; };
const apply = (m, p) => [m[0] * p[0] + m[1] * p[1] + m[2] * p[2] + m[3], m[4] * p[0] + m[5] * p[1] + m[6] * p[2] + m[7], m[8] * p[0] + m[9] * p[1] + m[10] * p[2] + m[11]];
const norm = (v) => { const l = Math.hypot(...v); return [v[0] / l, v[1] / l, v[2] / l]; };
const cross = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];

// ---------- texture helpers ----------
const hash = (...n) => {
  let h = 2166136261;
  for (const v of n) { h ^= Math.floor(v * 7919) & 0xffff; h = Math.imul(h, 16777619); h ^= h >>> 13; }
  return ((h >>> 0) % 100000) / 100000;
};
const mix = (a, b, t) => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t];
/** A base colour with per-texel variation picked from a few close tones (as block textures are painted). */
const grain = (tones) => (s, u, v) => { const n = hash(s, u, v); let acc = 0; for (const [c, p] of tones) { acc += p; if (n < acc) return c; } return tones[tones.length - 1][0]; };

// ---------- the scene builder ----------
/** A model is a list of parts: an axis-aligned box in its own frame, a world matrix, a texture and a shadow group. */
function scene() {
  const parts = [];
  let m = I();
  const stack = [];
  let group = 0;
  return {
    parts,
    push(...ms) { stack.push(m); for (const x of ms) m = mul(m, x); },
    pop() { m = stack.pop(); },
    group(g) { group = g; },
    box(from, to, tex, seed = parts.length) { parts.push({ from, to, m, inv: invert(m), tex, seed, group }); },
  };
}
function invert(m) {
  // Rigid: R^T and -R^T t.
  const r = [m[0], m[4], m[8], 0, m[1], m[5], m[9], 0, m[2], m[6], m[10], 0];
  const t = apply(r, [m[3], m[7], m[11]]);
  r[3] = -t[0]; r[7] = -t[1]; r[11] = -t[2];
  return r;
}
const rot3 = (m, v) => [m[0] * v[0] + m[1] * v[1] + m[2] * v[2], m[4] * v[0] + m[5] * v[1] + m[6] * v[2], m[8] * v[0] + m[9] * v[1] + m[10] * v[2]];

/** Ray against one part: the nearest t, local hit point and face (axis 0-2, sign). */
function hit(p, o, d, tmax) {
  const lo = apply(p.inv, o);
  const ld = rot3(p.inv, d);
  let t0 = -Infinity, t1 = tmax, axis = -1;
  for (let a = 0; a < 3; a++) {
    if (Math.abs(ld[a]) < 1e-9) { if (lo[a] < p.from[a] || lo[a] > p.to[a]) return null; continue; }
    let ta = (p.from[a] - lo[a]) / ld[a], tb = (p.to[a] - lo[a]) / ld[a];
    if (ta > tb) [ta, tb] = [tb, ta];
    if (ta > t0) { t0 = ta; axis = a; }
    if (tb < t1) t1 = tb;
    if (t0 > t1) return null;
  }
  if (t0 < 1e-4 || axis < 0) return null;
  const lp = [lo[0] + ld[0] * t0, lo[1] + ld[1] * t0, lo[2] + ld[2] * t0];
  return { t: t0, lp, axis, sign: ld[axis] > 0 ? -1 : 1 };
}

/** Face texel coordinates (u across, v down from the top edge) and the face's size, as seen from outside. */
function faceUV(p, h) {
  const [x, y, z] = h.lp, [fx, fy, fz] = p.from, [tx, ty, tz] = p.to;
  const e = 1e-6;
  if (h.axis === 0) return { face: h.sign > 0 ? "px" : "nx", u: Math.floor((h.sign > 0 ? tz - z : z - fz) - e), v: Math.floor(ty - y - e), w: tz - fz, h: ty - fy };
  if (h.axis === 2) return { face: h.sign > 0 ? "pz" : "nz", u: Math.floor((h.sign > 0 ? x - fx : tx - x) - e), v: Math.floor(ty - y - e), w: tx - fx, h: ty - fy };
  return { face: h.sign > 0 ? "py" : "ny", u: Math.floor(x - fx - e), v: Math.floor(z - fz - e), w: tx - fx, h: tz - fz };
}

// The sun: high, and over the camera's shoulder (from its side), so the faces toward the viewer read as lit and the far
// sides fall into soft shade.
let LIGHT = norm([-0.45, 0.8, 0.55]);
const AMBIENT = 0.56;
const DIFFUSE = 0.5;

/**
 * Render frames of a posed model into one sheet: orthographic, the camera at yaw/pitch, `scale` px per texel,
 * `ss` x `ss` samples a pixel. All frames share one frame box so they line up.
 */
function render(frames, { yaw, pitch, unit, k, ss, pad = 2, lightYaw, ground = null }) {
  LIGHT = norm([Math.sin(rad(lightYaw)) * 0.62, 0.78, Math.cos(rad(lightYaw)) * 0.62]);
  const c = [Math.sin(rad(yaw)) * Math.cos(rad(pitch)), Math.sin(rad(pitch)), Math.cos(rad(yaw)) * Math.cos(rad(pitch))];
  const f = [-c[0], -c[1], -c[2]];
  const right = norm(cross(f, [0, 1, 0]));
  const up = cross(right, f);
  // Frame box in screen units (texels).
  let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity;
  for (const parts of frames) {
    for (const p of parts) {
      p.screen = [Infinity, -Infinity, Infinity, -Infinity];
      for (let i = 0; i < 8; i++) {
        const q = apply(p.m, [i & 1 ? p.to[0] : p.from[0], i & 2 ? p.to[1] : p.from[1], i & 4 ? p.to[2] : p.from[2]]);
        const sx = dot(q, right), sy = dot(q, up);
        p.screen = [Math.min(p.screen[0], sx), Math.max(p.screen[1], sx), Math.min(p.screen[2], sy), Math.max(p.screen[3], sy)];
      }
      minX = Math.min(minX, p.screen[0]); maxX = Math.max(maxX, p.screen[1]); minY = Math.min(minY, p.screen[2]); maxY = Math.max(maxY, p.screen[3]);
    }
  }
  minX -= pad; maxX += pad; minY -= pad; maxY += pad;
  // Whole @1x pixels, so each density is exactly k times the @1x frame (the CSS sizes the sheet by the @1x frame).
  const W = Math.ceil((maxX - minX) * unit) * k, H = Math.ceil((maxY - minY) * unit) * k;
  const scale = unit * k;
  const sheet = new Uint8Array(W * frames.length * H * 4);
  const far = 1e4;
  frames.forEach((parts, fi) => {
    const groups = new Map();
    for (const p of parts) { if (!groups.has(p.group)) groups.set(p.group, []); groups.get(p.group).push(p); }
    for (let py = 0; py < H; py++) {
      for (let px = 0; px < W; px++) {
        let r = 0, g = 0, b = 0, a = 0;
        for (let sy = 0; sy < ss; sy++) {
          for (let sx = 0; sx < ss; sx++) {
            const X = minX + (px + (sx + 0.5) / ss) / scale;
            const Y = maxY - (py + (sy + 0.5) / ss) / scale;
            const o = [right[0] * X + up[0] * Y - f[0] * far, right[1] * X + up[1] * Y - f[1] * far, right[2] * X + up[2] * Y - f[2] * far];
            let best = null, bp = null;
            for (const p of parts) {
              if (X < p.screen[0] || X > p.screen[1] || Y < p.screen[2] || Y > p.screen[3]) continue;
              const h = hit(p, o, f, best ? best.t : Infinity);
              if (h && (!best || h.t < best.t)) { best = h; bp = p; }
            }
            if (!best) {
              // A soft contact shadow on the ground (y 0) under the model: flat and dark, fading out to its rim.
              if (ground && f[1] < 0) {
                const t = -o[1] / f[1];
                const gx = o[0] + f[0] * t, gz = o[2] + f[2] * t;
                const d = (gx / ground.rx) ** 2 + (gz / ground.rz) ** 2;
                if (d < 1) a += ground.alpha * Math.pow(1 - d, 1.6);
              }
              continue;
            }
            const uv = faceUV(bp, best);
            const col = bp.tex(uv, bp.seed);
            const ln = [0, 0, 0];
            ln[best.axis] = best.sign;
            const n = rot3(bp.m, ln);
            let lit = Math.max(0, dot(n, LIGHT));
            if (lit > 0) {
              const wp = apply(bp.m, best.lp);
              const so = [wp[0] + n[0] * 0.02, wp[1] + n[1] * 0.02, wp[2] + n[2] * 0.02];
              for (const q of groups.get(bp.group)) {
                if (q === bp) continue;
                if (hit(q, so, LIGHT, 60)) { lit *= 0.25; break; }
              }
            }
            const k = AMBIENT + DIFFUSE * lit;
            r += Math.min(255, col[0] * k); g += Math.min(255, col[1] * k); b += Math.min(255, col[2] * k); a += 1;
          }
        }
        if (!a) continue;
        const i = (py * W * frames.length + fi * W + px) * 4;
        sheet[i] = Math.round(r / a); sheet[i + 1] = Math.round(g / a); sheet[i + 2] = Math.round(b / a); sheet[i + 3] = Math.round((255 * a) / (ss * ss));
      }
    }
  });
  return { W, H, sheet, count: frames.length };
}

// ---------- PNG ----------
const CRC = new Int32Array(256).map((_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; return c; });
const crc32 = (buf) => { let c = -1; for (const b of buf) c = CRC[(c ^ b) & 0xff] ^ (c >>> 8); return (c ^ -1) >>> 0; };
function png(w, h, rgba) {
  const chunk = (type, data) => {
    const out = Buffer.alloc(12 + data.length);
    out.writeUInt32BE(data.length, 0);
    out.write(type, 4, "ascii");
    data.copy(out, 8);
    out.writeUInt32BE(crc32(Buffer.concat([Buffer.from(type, "ascii"), data])), 8 + data.length);
    return out;
  };
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4); ihdr[8] = 8; ihdr[9] = 6;
  const raw = Buffer.alloc((w * 4 + 1) * h);
  for (let y = 0; y < h; y++) { raw[y * (w * 4 + 1)] = 0; Buffer.from(rgba.buffer, y * w * 4, w * 4).copy(raw, y * (w * 4 + 1) + 1); }
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk("IHDR", ihdr), chunk("IDAT", deflateSync(raw, { level: 9 })), chunk("IEND", Buffer.alloc(0))]);
}

// ---------- palettes ----------
const SNOW = grain([[[243, 246, 251], 0.62], [[233, 239, 247], 0.22], [[222, 230, 241], 0.1], [[252, 253, 255], 0.06]]);
const snowTex = (packed) => (uv, s) => {
  const c = SNOW(s, uv.u, uv.v);
  // Packed, greyer snow low on a ball (where it was rolled over the ground), and a cool underside.
  if (uv.face === "ny") return mix(c, [196, 207, 222], 0.5);
  if (packed && uv.face !== "py" && uv.v >= uv.h - 2) return mix(c, [204, 213, 226], uv.v >= uv.h - 1 ? 0.55 : 0.3);
  return c;
};
const COAL = grain([[[34, 33, 36], 0.6], [[48, 47, 51], 0.3], [[22, 22, 24], 0.1]]);
const coalTex = (uv, s) => COAL(s, uv.u, uv.v);
const carrotTex = (uv) => (uv.u + uv.v) % 2 ? [224, 112, 34] : [238, 132, 46];
const STICK = grain([[[96, 66, 40], 0.5], [[80, 54, 32], 0.35], [[112, 80, 50], 0.15]]);
const stickTex = (uv, s) => STICK(s, uv.u, uv.v);
const scarfTex = (uv, s) => {
  const stripe = uv.face === "py" || uv.face === "ny" ? false : uv.u % 4 === 0;
  if (stripe) return hash(s, uv.u, uv.v) < 0.3 ? [214, 200, 176] : [228, 216, 192];
  return hash(s, uv.u, uv.v) < 0.35 ? [150, 32, 34] : [172, 40, 40];
};
const scarfTailTex = (uv, s) => (uv.v >= uv.h - 1 ? [228, 216, 192] : uv.v % 3 === 0 ? [228, 216, 192] : hash(s, uv.u, uv.v) < 0.35 ? [150, 32, 34] : [172, 40, 40]);
const HAT = grain([[[30, 30, 34], 0.6], [[40, 40, 45], 0.3], [[22, 22, 26], 0.1]]);
const hatTex = (uv, s) => HAT(s, uv.u, uv.v);
const crownTex = (uv, s) => (uv.face !== "py" && uv.face !== "ny" && uv.v === uv.h - 1 ? [150, 36, 38] : HAT(s, uv.u, uv.v));

const FUR = grain([[[120, 88, 58], 0.45], [[106, 76, 48], 0.3], [[132, 98, 66], 0.18], [[96, 68, 42], 0.07]]);
const CREAM = grain([[[214, 196, 164], 0.55], [[200, 180, 148], 0.3], [[226, 212, 184], 0.15]]);
const bodyTex = (uv, s) => {
  if (uv.face === "ny") return CREAM(s, uv.u, uv.v);
  // The paler belly line on the sides, and a darker back line on top.
  if ((uv.face === "pz" || uv.face === "nz") && uv.v >= uv.h - 2) return CREAM(s, uv.u, uv.v);
  if (uv.face === "py" && Math.abs(uv.v - uv.h / 2 + 0.5) < 1.5) return mix(FUR(s, uv.u, uv.v), [70, 50, 32], 0.4);
  // The rump patch (pale), at the back end.
  if (uv.face === "px") return uv.v > 2 ? CREAM(s, uv.u, uv.v) : FUR(s, uv.u, uv.v);
  return FUR(s, uv.u, uv.v);
};
const neckTex = (uv, s) => (uv.face === "nx" || ((uv.face === "pz" || uv.face === "nz") && uv.u <= 1) ? CREAM(s, uv.u, uv.v) : FUR(s, uv.u, uv.v));
const legTex = (uv, s) => mix(FUR(s, uv.u, uv.v), [64, 46, 30], 0.45);
const lowerLegTex = (uv, s) => (uv.face === "ny" || uv.v >= uv.h - 1.5 ? (hash(s, uv.u, uv.v) < 0.4 ? [40, 36, 34] : [52, 46, 42]) : mix(FUR(s, uv.u, uv.v), [58, 42, 28], 0.6));
const skullTex = (uv, s) => {
  const c = FUR(s, uv.u, uv.v);
  // Eyes: one dark texel each side, near the front.
  if ((uv.face === "pz" && uv.u === 1 && uv.v === 2) || (uv.face === "nz" && uv.u === uv.w - 2 && uv.v === 2)) return [18, 16, 16];
  return uv.face === "ny" ? CREAM(s, uv.u, uv.v) : c;
};
const snoutTex = (uv, s) => {
  if (uv.face === "nx") return uv.v <= 1 ? [34, 30, 30] : mix(FUR(s, uv.u, uv.v), [80, 58, 38], 0.5);
  if (uv.face === "ny") return CREAM(s, uv.u, uv.v);
  return mix(FUR(s, uv.u, uv.v), [86, 62, 40], 0.4);
};
const ANTLER = grain([[[198, 174, 132], 0.5], [[180, 156, 116], 0.3], [[214, 194, 156], 0.2]]);
const antlerTex = (uv, s) => ANTLER(s, uv.u, uv.v);
const strapTex = (uv) => (uv.face !== "py" && uv.face !== "ny" && uv.v === uv.h - 1 && uv.u % 3 === 1 ? [214, 172, 64] : [140, 28, 30]);
const tailTex = (uv, s) => (uv.face === "px" || uv.face === "ny" ? [234, 226, 208] : FUR(s, uv.u, uv.v));
const earTex = (uv, s) => (uv.face === "nx" ? CREAM(s, uv.u, uv.v) : FUR(s, uv.u, uv.v));

const COAT = grain([[[182, 32, 34], 0.55], [[160, 26, 30], 0.3], [[196, 42, 42], 0.15]]);
const FLUFF = grain([[[242, 241, 236], 0.55], [[226, 226, 222], 0.3], [[252, 252, 250], 0.15]]);
const SKIN = [230, 178, 146];
const santaBodyTex = (uv, s) => {
  if (uv.v >= uv.h - 2) return FLUFF(s, uv.u, uv.v); // the coat's fur hem
  if (uv.v === uv.h - 4 || uv.v === uv.h - 5) return uv.face === "nx" && Math.abs(uv.u - uv.w / 2 + 0.5) < 1.5 ? [214, 172, 64] : [26, 24, 24]; // belt, buckle at the front
  if (uv.face === "nx" && Math.abs(uv.u - uv.w / 2 + 0.5) < 1) return FLUFF(s, uv.u, uv.v); // the fur placket down the front
  return COAT(s, uv.u, uv.v);
};
const santaHeadTex = (uv, s) => {
  const front = uv.face === "nx";
  const side = uv.face === "pz" || uv.face === "nz";
  if (uv.face === "py") return COAT(s, uv.u, uv.v);
  if (uv.face === "ny") return FLUFF(s, uv.u, uv.v);
  if (front) {
    if (uv.v <= 1) return FLUFF(s, uv.u, uv.v); // the hat's fur band sits over the brow (drawn by the band box); hair at the top
    if (uv.v === 2 && (uv.u === 1 || uv.u === uv.w - 2)) return [30, 40, 60]; // eyes
    if (uv.v === 3 && (uv.u === 0 || uv.u === uv.w - 1)) return [220, 148, 130];
    if (uv.v >= 4) return FLUFF(s, uv.u, uv.v); // the beard
    if (uv.v === 3 && uv.u >= 2 && uv.u <= uv.w - 3) return [242, 240, 236]; // moustache
    return SKIN;
  }
  if (side) {
    // Seen from the side: the face at the front columns, hair and beard behind.
    const nearFront = uv.face === "nz" ? uv.u >= uv.w - 2 : uv.u <= 1;
    if (uv.v >= 4) return FLUFF(s, uv.u, uv.v);
    if (nearFront && uv.v >= 2) return SKIN;
    return FLUFF(s, uv.u, uv.v);
  }
  return FLUFF(s, uv.u, uv.v);
};
const hatBandTex = (uv, s) => FLUFF(s, uv.u, uv.v);
const hatRedTex = (uv, s) => COAT(s, uv.u, uv.v);
const mittenTex = (uv, s) => (hash(s, uv.u, uv.v) < 0.4 ? [34, 32, 32] : [44, 42, 42]);
const sleeveTex = (uv, s) => (uv.face === "nx" ? FLUFF(s, uv.u, uv.v) : COAT(s, uv.u, uv.v));

const LACQUER = grain([[[158, 26, 30], 0.55], [[138, 22, 26], 0.3], [[172, 34, 36], 0.15]]);
const GOLD = grain([[[214, 170, 62], 0.55], [[190, 148, 50], 0.3], [[232, 196, 96], 0.15]]);
const sleighSideTex = (uv, s) => {
  if (uv.face === "py") return GOLD(s, uv.u, uv.v);
  if (uv.v === 0 || uv.v === uv.h - 1) return GOLD(s, uv.u, uv.v);
  // A simple gold scroll line along the side.
  if (uv.v === 3 && uv.u > 2 && uv.u < uv.w - 3 && uv.u % 6 !== 0) return GOLD(s, uv.u, uv.v);
  return LACQUER(s, uv.u, uv.v);
};
const sleighInsideTex = (uv, s) => mix(LACQUER(s, uv.u, uv.v), [60, 10, 14], 0.4);
const runnerTex = (uv, s) => GOLD(s, uv.u, uv.v);
const SACK = grain([[[150, 112, 70], 0.5], [[132, 96, 58], 0.35], [[166, 128, 84], 0.15]]);
const sackTex = (uv, s) => SACK(s, uv.u, uv.v);
const ropeTex = (uv) => (uv.u % 2 ? [120, 30, 30] : [104, 24, 26]);

// ---------- the snowman ----------
/** A ball of rolled snow as a stepped voxel shape (size s wide, h tall): rounder than a cube, still blocky. */
function ball(S, x, y, z, s, h, packed) {
  const tex = snowTex(packed);
  const half = s / 2;
  const seed = x * 31 + y * 7;
  S.box([x - half, y + 2, z - half + 2], [x + half, y + h - 2, z + half - 2], tex, seed + 1);
  S.box([x - half + 2, y + 2, z - half], [x + half - 2, y + h - 2, z + half], tex, seed + 2);
  S.box([x - half + 1, y + 1, z - half + 1], [x + half - 1, y + h - 1, z + half - 1], tex, seed + 3);
  S.box([x - half + 2, y, z - half + 2], [x + half - 2, y + h, z + half - 2], tex, seed + 4);
}

function snowman(headYaw) {
  const S = scene();
  ball(S, 0, 0, 0, 16, 13, true);
  ball(S, 0, 12, 0, 12, 10, false);
  // Coal buttons down the front.
  for (const y of [14.5, 17.5]) S.box([-0.75, y, 5.6], [0.75, y + 1.5, 6.4], coalTex);
  // Scarf at the neck, its tail hanging down the front, a little to one side.
  S.box([-5.5, 21, -5.5], [5.5, 23.5, 5.5], scarfTex);
  S.push(T(2.5, 21.5, 5.2), RZ(-6), RX(8));
  S.box([0, -7, 0], [2.6, 0, 1], scarfTailTex);
  S.pop();
  // Stick arms from the middle ball's sides, one raised, one lower, each with a twig.
  S.push(T(5.5, 18, 0), RZ(28), RY(-12));
  S.box([0, -0.5, -0.5], [11, 0.5, 0.5], stickTex);
  S.push(T(8, 0, 0), RZ(48));
  S.box([0, -0.5, -0.5], [3.5, 0.5, 0.5], stickTex);
  S.pop();
  S.pop();
  S.push(T(-5.5, 17, 0), RZ(14), RY(10));
  S.box([-10, -0.5, -0.5], [0, 0.5, 0.5], stickTex);
  S.push(T(-6.5, 0, 0), RZ(-50));
  S.box([-3, -0.5, -0.5], [0, 0.5, 0.5], stickTex);
  S.pop();
  S.pop();
  // The head turns on the neck.
  S.push(T(0, 23, 0), RY(headYaw));
  ball(S, 0, 0, 0, 9, 8, false);
  // Coal eyes and a coal smile, set into the face; the carrot nose.
  for (const x of [-2.25, 1.25]) S.box([x, 4.5, 4.2], [x + 1, 5.5, 4.8], coalTex);
  for (const [x, y] of [[-2.5, 2.2], [-1.4, 1.5], [-0.2, 1.3], [1, 1.5], [2.1, 2.2]]) S.box([x - 0.4, y, 4.2], [x + 0.4, y + 0.8, 4.7], coalTex);
  S.box([-0.75, 3, 4], [0.75, 4.5, 6], carrotTex);
  S.box([-0.5, 3.25, 6], [0.5, 4.25, 8], carrotTex);
  S.box([-0.25, 3.5, 8], [0.25, 4, 9], carrotTex);
  // A worn top hat, sitting slightly tilted.
  S.push(T(0, 8, 0), RZ(-5), RX(-3));
  S.box([-5, 0, -5], [5, 1, 5], hatTex);
  S.box([-3.5, 1, -3.5], [3.5, 7, 3.5], crownTex);
  S.pop();
  S.pop();
  return S.parts;
}

// ---------- the reindeer, the sleigh and Santa ----------
/** One reindeer facing -X, its hooves at y 0, posed at gallop phase `ph` (radians). */
function reindeer(S, ox, oz, ph, lead) {
  const sw = Math.sin(ph);
  S.push(T(ox, 3 + 0.6 * Math.sin(ph * 2 + 1), oz), RZ(2.2 * sw));
  // Body, its harness band and the girth strap.
  S.box([-12, 13, -4.5], [12, 24, 4.5], bodyTex);
  S.box([-7.5, 12.6, -4.9], [-5.5, 24.4, 4.9], strapTex);
  S.box([-12.2, 21, -4.7], [-6, 22, 4.7], strapTex);
  // Tail.
  S.push(T(12, 22.5, 0), RZ(-25));
  S.box([0, -3, -1], [2, 0, 1], tailTex);
  S.pop();
  // Legs: shoulder/hip, then the lower leg folding at the knee or hock.
  const legs = [
    { x: -9, z: -2.4, k: 0, front: true },
    { x: -9, z: 2.4, k: 0.35, front: true },
    { x: 9, z: -2.4, k: 0.25, front: false },
    { x: 9, z: 2.4, k: 0.6, front: false },
  ];
  for (const l of legs) {
    const p = ph + l.k;
    const swing = l.front ? -32 * Math.sin(p) - 6 : 30 * Math.sin(p + Math.PI * 0.9) + 8;
    const fold = l.front ? Math.max(0, Math.sin(p)) * 70 : -Math.max(0, -Math.sin(p + Math.PI * 0.9)) * 55;
    S.push(T(l.x, 14, l.z), RZ(swing));
    S.box([-1.6, -8.4, -1.4], [1.6, 1, 1.4], legTex);
    S.push(T(0, -8.4, 0), RZ(fold));
    S.box([-1, -8.4, -1], [1, 0, 1], lowerLegTex);
    S.pop();
    S.pop();
  }
  // Neck, leaning forward, then the head.
  const nod = -5 * Math.sin(ph + 0.6);
  S.push(T(-10, 19, 0), RZ(42 + nod * 0.4));
  S.box([-2.6, 0, -2.3], [2.6, 12, 2.3], neckTex);
  S.box([-2.9, 1, -2.6], [2.9, 2.6, 2.6], strapTex);
  S.push(T(-0.5, 12, 0), RZ(-36 + nod));
  S.box([-4, -2.5, -3], [2, 3, 3], skullTex);
  S.box([-9, -2.5, -2], [-4, 1.5, 2], snoutTex);
  // Ears.
  for (const z of [-3.6, 2.6]) {
    S.push(T(1, 2, z + 0.5), RX(z < 0 ? -35 : 35), RZ(-30));
    S.box([-0.8, 0, -0.5], [0.8, 3, 0.5], earTex);
    S.pop();
  }
  // Antlers: a beam sweeping up and back from each side, with tines forward.
  for (const side of [-1, 1]) {
    S.push(T(0, 3, side * 1.6), RX(side * -22), RZ(-28));
    S.box([-0.5, 0, -0.5], [0.5, 7, 0.5], antlerTex);
    S.push(T(0, 2, 0), RZ(70));
    S.box([-0.5, 0, -0.5], [0.5, 3.5, 0.5], antlerTex); // brow tine
    S.pop();
    S.push(T(0, 7, 0), RZ(-30));
    S.box([-0.5, 0, -0.5], [0.5, 5, 0.5], antlerTex);
    S.push(T(0, 2.5, 0), RZ(65));
    S.box([-0.5, 0, -0.5], [0.5, 3, 0.5], antlerTex);
    S.pop();
    S.push(T(0, 5, 0), RZ(35));
    S.box([-0.5, 0, -0.5], [0.5, 2.5, 0.5], antlerTex);
    S.pop();
    S.pop();
    S.pop();
  }
  S.pop();
  S.pop();
  S.pop();
  void lead;
}

function sleighTeam(frame, frames) {
  const S = scene();
  const ph = (frame / frames) * Math.PI * 2;
  // Two pairs, the far one of each pair a little out of step, as real teams run.
  const pairs = [0, 34];
  pairs.forEach((x, i) => {
    S.group(i * 2);
    reindeer(S, x, -9, ph + i * 0.9, i === 0);
    S.group(i * 2 + 1);
    reindeer(S, x, 9, ph + i * 0.9 + 1.9, i === 0);
  });
  // Traces: from each reindeer's harness back to the next pair, then to the sleigh.
  S.group(9);
  for (const z of [-9, 9]) {
    S.box([-6, 24.2, z - 0.3], [27, 24.8, z + 0.3], ropeTex);
    S.box([28, 24.2, z - 0.3], [68, 24.8, z + 0.3], ropeTex);
  }
  // The sleigh, a little bob against the team.
  const bob = 0.5 * Math.sin(ph + 2);
  S.group(10);
  S.push(T(68, 6 + bob, 0));
  const L = 38;
  // Runners with their struts and the curl at the front.
  for (const z of [-6.5, 5.5]) {
    S.box([-2, 0, z], [L + 2, 1, z + 1], runnerTex);
    for (const x of [5, 18, 31]) S.box([x, 1, z], [x + 1, 5, z + 1], runnerTex);
    S.push(T(-2, 0.5, z + 0.5), RZ(-55));
    S.box([-0.5, 0, -0.5], [0.5, 7, 0.5], runnerTex);
    S.pop();
  }
  // The body: floor, two sides, the front dash curling up, the high back.
  S.box([0, 5, -8], [L, 7, 8], sleighInsideTex);
  S.box([2, 7, -8], [L, 15, -7], sleighSideTex);
  S.box([2, 7, 7], [L, 15, 8], sleighSideTex);
  S.push(T(2, 7, 0), RZ(18));
  S.box([-2, 0, -8], [0, 13, 8], sleighSideTex);
  S.pop();
  S.box([L - 3, 7, -8], [L, 22, 8], sleighSideTex);
  // The seat.
  S.box([20, 7, -7], [L - 3, 11, 7], sleighInsideTex);
  // The sack of presents behind the seat, tied at the top.
  S.push(T(L - 8, 11, -2), RY(12), RZ(8));
  S.box([-4, 0, -4], [4, 9, 4], sackTex);
  S.box([-1.5, 9, -1.5], [1.5, 10.5, 1.5], ropeTex);
  S.pop();
  // Santa on the seat, leaning into the reins.
  S.push(T(25, 11, 3), RY(22), RZ(8));
  S.box([-4.5, 0, -4], [4.5, 11, 4], santaBodyTex);
  // Arms reaching forward to the reins, black mittens.
  for (const z of [-4.8, 3.2]) {
    S.push(T(-1, 9, z + 0.8), RZ(62));
    S.box([-1.4, -7, -0.8], [1.4, 0, 0.8], sleeveTex);
    S.box([-1.5, -9, -0.9], [1.5, -7, 0.9], mittenTex);
    S.pop();
  }
  // Head, beard and hat.
  S.push(T(0, 11, 0), RZ(-8));
  S.box([-3.5, 0, -3.5], [3.5, 7, 3.5], santaHeadTex);
  S.box([-4, -2.5, -3], [-3.2, 3, 3], hatBandTex); // the beard's front fullness
  S.box([-3.9, 6, -3.9], [3.9, 7.8, 3.9], hatBandTex);
  S.push(T(0, 7.8, 0));
  S.box([-3.4, 0, -3.4], [3.4, 3, 3.4], hatRedTex);
  S.push(T(0, 3, 0), RZ(-40));
  S.box([-2.2, 0, -2.2], [2.2, 4, 2.2], hatRedTex);
  S.push(T(0, 4, 0), RZ(-50));
  S.box([-1.2, 0, -1.2], [1.2, 3, 1.2], hatRedTex);
  S.box([-1.6, 3, -1.6], [1.6, 5.4, 1.6], hatBandTex);
  S.pop();
  S.pop();
  S.pop();
  S.pop();
  S.pop();
  // Reins from his hands to the rear pair.
  S.box([-22, 18.6, -2.2], [17, 19.2, -1.6], ropeTex);
  S.box([-22, 18.6, 3.6], [17, 19.2, 4.2], ropeTex);
  S.pop();
  return S.parts;
}

// ---------- output ----------
mkdirSync(OUT, { recursive: true });
const meta = {};
const jobs = [];
if (!ONLY || ONLY === "snowman") {
  // The head turning toward the player and back: frames from straight ahead to 26 degrees, eased.
  const N = 9;
  const poses = Array.from({ length: N }, (_, i) => snowman(26 * (0.5 - 0.5 * Math.cos((Math.PI * i) / (N - 1)))));
  jobs.push({ name: "snowman", poses, cam: { yaw: 24, pitch: 11, lightYaw: 50, pad: 4, ground: { rx: 12, rz: 11, alpha: 0.42 } }, unit: 3 });
}
if (!ONLY || ONLY === "sleigh") {
  const N = 8;
  const poses = Array.from({ length: N }, (_, i) => sleighTeam(i, N));
  jobs.push({ name: "sleigh", poses, cam: { yaw: -22, pitch: 13, lightYaw: -45 }, unit: 1.75 });
}
for (const job of jobs) {
  for (const k of process.env.K ? [Number(process.env.K)] : [1, 2, 3]) {
    const t0 = Date.now();
    const r = render(job.poses, { ...job.cam, unit: job.unit, k, ss: k === 1 ? 4 : 3 });
    writeFileSync(join(OUT, `${job.name}@${k}x.png`), png(r.W * r.count, r.H, r.sheet));
    if (process.env.PREVIEW) {
      // Frame 0 alone, for looking at it closely.
      const one = new Uint8Array(r.W * r.H * 4);
      for (let y = 0; y < r.H; y++) one.set(r.sheet.subarray(y * r.W * r.count * 4, y * r.W * r.count * 4 + r.W * 4), y * r.W * 4);
      writeFileSync(join(OUT, `${job.name}-f0@${k}x.png`), png(r.W, r.H, one));
    }
    if (k === 1) meta[job.name] = { w: r.W, h: r.H, frames: r.count };
    console.log(`${job.name}@${k}x ${r.W}x${r.H} x${r.count} in ${Date.now() - t0} ms`);
  }
}
// Merged into the existing art.json, so rendering one model (ONLY=...) keeps the other's sizes.
if (Object.keys(meta).length) {
  const file = join(OUT, "art.json");
  const old = existsSync(file) ? JSON.parse(readFileSync(file, "utf8")) : {};
  writeFileSync(file, JSON.stringify({ ...old, ...meta }, null, 2) + "\n");
}
