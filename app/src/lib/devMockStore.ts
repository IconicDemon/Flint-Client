// Browser-only development stand-in for the Flint Store (src-tauri/src/store), used by devMock.ts. Never bundled into
// production builds. Nothing here is a real product. `?store=` takes comma-separated flags:
// - in: every account starts signed in (otherwise "Sign in to the Store" signs in).
// - empty: owns nothing. many: owns 300 items (capes, back, head, aura; long names, gifts, test items).
// - anim: also owns animated capes, and wears one. (By default it owns devMockCapes.ts's test capes: static, HD, animated.)
// - orders: 500 orders and 60 Merit movements (the real Store sends at most 50 orders; the page pages them itself).
// - dailyN (dailyNt): the daily check-ins of an N-day streak up to yesterday (up to today with t), at the game's rewards;
//   with orders too, the 60 mixed Merit movements follow, older than the streak.
// - dailyboundary: two daily rewards on one local date two days ago, at 3:59 PM and 4:01 PM (either side of 4:00 PM Pacific,
//   the Store's reset): two reward days, so Merit history shows two dates.
// - offline: the Store can't be reached; the last copy shows, read only. unreachable: the same with no copy.
// - error: the Store page can't be loaded at all. locked: the system refuses to read the saved sign-in.
// - slow: every Store call takes 2.5 s. wearfail: wearing is refused. ordersfail: orders can't be loaded.
// - staging: connected to a test Store. badcode: a browser code isn't waiting at the Store.
// - scale: 500 more v2 items (300 capes, 120 pets, 80 wings), to measure the wardrobe at size.
// - badges: the Store sends role badges (GET /me/ badges/badge): every account owns the Flint mark and Staff, and wears
//   Staff; badgesall: every mark. badgefail: choosing one is refused. Without these, today's Store (the Flint mark only).
// - v2: cosmetics v2 too (devMockWardrobe.ts: placeholder wings, hats, an aura, a pet, a shield, gloves and
//   emotes, with Bedrock geometry and thumbnails) and the emote wheel. future: also a kind Flint doesn't know yet.
// `&cape=static|frost|hd|animated|animatedhd` starts the active account signed in wearing that test cape; `&mccape`
// (devMock.ts) gives it a Minecraft cape.
import type { CapeAnimation } from "./capeAnimation";
import { CAPE_IDS, CAPE_ITEMS, CAPE_PARAM, capeAnimation, capeAsset, capeStrip } from "./devMockCapes";
import { EMOTE_ANIMATION, MODELS, V2_ITEMS, modelTexture, thumbnail } from "./devMockWardrobe";
import { catalog105, creatorsFor } from "./devMockStore105";
import { loadProd, prodBytes, prodDataUrl, prodText, type ProdArt } from "./devMockProd";
import type { ShopExtras } from "./storeSync";
// eslint-disable-next-line @typescript-eslint/no-explicit-any -- the Store's public JSON, read defensively below
type Json = Record<string, any>;

const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));
const LAG: Record<string, number> = { store_inventory: 250, store_wallet: 650, store_orders: 700, store_shop: 450, store_home: 900, store_creators: 1200, store_shop_asset: 120, store_asset: 120 };
const DAY = 86_400_000;

export type Item = {
  cosmeticId: string;
  slug: string;
  /** Today's kinds (back and head are v1's names), the v2 kinds, or one Flint doesn't know (`?store=v2,future`). */
  kind: string;
  name: string;
  test: boolean;
  gift: boolean;
  giftFrom?: string | null;
  giftMessage?: string | null;
  grantedAt: string | null;
  asset: { id: string; version: number; width: number; height: number; animation?: unknown; model?: unknown; hasTexture?: boolean } | null;
  /** Mock only: how the texture is drawn (`testCape`: by devMockCapes.ts). */
  art: { hue: number; animated?: { frames: number; scale: number; durations: number[]; previewScale?: number }; testCape?: boolean; prod?: ProdArt };
  /** The catalog's prices (a listed item in the Store's shop). */
  priceCoins?: number | null;
  directPriceMinor?: number | null;
  directCurrency?: string | null;
  /** A newer Store's fields (devMockCommunity.ts). */
  source?: string;
  obtainedVia?: string;
  permanence?: "permanent" | "conditional";
  state?: "owned" | "eligible" | "unavailable";
} & ShopExtras;

/**
 * What devMockCommunity.ts adds to the Store mock: items an account has from community rewards right now (and gifts), and
 * the fields a newer Store sends on every item. Without it the mock is today's Store.
 */
export type StoreExtension = {
  extra(uuid: string): Item[];
  decorate(uuid: string, item: Item): Partial<Item>;
};

const id = (n: number) => `00000000-0000-4000-8000-${n.toString(16).padStart(12, "0")}`;

const ADJECTIVES = ["Ember", "Frost", "Aurora", "Midnight", "Copper", "Verdant", "Obsidian", "Solar", "Lunar", "Tidal", "Crimson", "Amber", "Glacier", "Thunder", "Velvet", "Ashen", "Golden", "Prism"];
const NOUNS: Record<string, string[]> = {
  cape: ["Cape", "Mantle", "Banner Cape", "Cloak", "Drape"],
  back: ["Wings", "Pack", "Quiver", "Sheath"],
  head: ["Crown", "Halo", "Circlet", "Horns"],
  aura: ["Aura", "Sparkle", "Embers", "Mist"],
};
const LONG = "The Extraordinarily Long Name of the Midnight Aurora Borealis Cape of the Northern Reaches";

export function animatedArt(frames: number, scale: number) {
  return { frames, scale, durations: Array.from({ length: frames }, (_, f) => [90, 60, 60, 90, 140, 60][f % 6]) };
}

export function manifest(art: NonNullable<Item["art"]["animated"]>): CapeAnimation {
  const height = 17 * art.scale;
  const per = Math.max(1, Math.floor(2048 / height));
  return {
    // The Store's lighter copy, when the mock gives one (`previewScale`).
    ...(art.previewScale ? { preview: manifest({ ...art, scale: art.previewScale, previewScale: undefined }) } : {}),
    width: 22 * art.scale,
    height,
    scale: art.scale,
    frameCount: art.frames,
    durationsMs: art.durations,
    durationMs: art.durations.reduce((a, b) => a + b, 0),
    framesPerStrip: per,
    strips: Array.from({ length: Math.ceil(art.frames / per) }, (_, i) => ({ frames: Math.min(per, art.frames - i * per) })),
  };
}

function item(n: number, kind: Item["kind"], name: string, over: Partial<Item> = {}): Item {
  const hue = (n * 47) % 360;
  const art = over.art ?? { hue };
  return {
    cosmeticId: id(n),
    slug: name.toLowerCase().replace(/[^a-z0-9]+/g, "-"),
    kind,
    name,
    test: false,
    gift: false,
    grantedAt: new Date(Date.now() - n * 0.37 * DAY).toISOString(),
    asset: { id: id(0xa000 + n), version: 1, width: 64, height: 32, animation: art.animated ? manifest(art.animated) : null },
    ...over,
    art,
  };
}

const testCapes = (): Item[] =>
  CAPE_ITEMS.map((c, i) => {
    const animation = capeAnimation(c.cosmeticId);
    const scale = animation ? Math.min(16, animation.scale) : c.scale;
    return {
      cosmeticId: c.cosmeticId,
      slug: c.slug,
      kind: "cape",
      name: c.name,
      test: true,
      gift: !!c.gift,
      giftFrom: c.gift ?? null,
      grantedAt: new Date(Date.now() - (i + 1) * 0.5 * DAY).toISOString(),
      asset: { id: `a${i + 1}`, version: 1, width: 64 * scale, height: 32 * scale, animation },
      art: { hue: 0, testCape: true },
    };
  });

function inventoryFor(flags: Set<string>): Item[] {
  if (flags.has("empty")) return [];
  const items: Item[] = [];
  if (!flags.has("many")) items.push(...testCapes());
  if (flags.has("anim")) {
    items.push(item(1, "cape", "Aurora Borealis", { art: { hue: 160, animated: animatedArt(16, 8) } }));
    items.push(item(2, "cape", "Ember Storm", { art: { hue: 18, animated: animatedArt(12, 16) }, gift: true, giftFrom: "Kestrel", giftMessage: "Happy launch day!" }));
    items.push(item(3, "cape", "Tidal Shimmer", { art: { hue: 205, animated: animatedArt(10, 4) } }));
  }
  if (flags.has("v2")) items.push(...v2Items(flags.has("future")));
  if (flags.has("scale")) items.push(...scaleItems());
  if (flags.has("many")) {
    const kinds: Item["kind"][] = [...Array(240).fill("cape"), ...Array(30).fill("back"), ...Array(20).fill("head"), ...Array(10).fill("aura")];
    kinds.forEach((kind, i) => {
      const n = 10 + i;
      const name = i === 4 ? LONG : `${ADJECTIVES[i % ADJECTIVES.length]} ${NOUNS[kind][Math.floor(i / ADJECTIVES.length) % NOUNS[kind].length]}${i >= 90 ? ` ${Math.floor(i / 90) + 1}` : ""}`;
      items.push(
        item(n, kind, i % 23 === 0 ? `TEST · ${name}` : name, {
          gift: i % 11 === 3,
          giftFrom: i % 22 === 3 ? "Ashwyn" : null,
          test: i % 23 === 0,
          art: i % 37 === 5 && kind === "cape" ? { hue: (n * 47) % 360, animated: animatedArt(8, 8) } : { hue: (n * 47) % 360 },
        }),
      );
    });
  }
  return items;
}

/** Cosmetics v2's placeholder items: every kind with a model (an emote: its animation and thumbnail). */
function v2Items(future: boolean): Item[] {
  const file = (bytes: number, size?: number) => ({ bytes, width: size ?? null, height: size ?? null });
  const list = V2_ITEMS.map(([kind, name, hue], i): Item => {
    const m = MODELS[kind];
    const model = {
      geometry: m ? file(m.geometry.length) : null,
      texture: m ? file(2000, 32) : null,
      animation: kind === "emote" ? file(EMOTE_ANIMATION.length) : null,
      thumbnail: file(30_000, 512),
      textureFrames: m?.frames ?? null,
      frameMs: m?.frames ? [140] : [],
      attach: m ? { anchor: m.anchor, side: m.side ?? null } : null,
      hidesCape: !!m?.hidesCape && name.startsWith("Ember"),
    };
    return {
      cosmeticId: id(0x5000 + i),
      slug: name.toLowerCase().replace(/\s+/g, "-"),
      kind,
      name,
      test: false,
      gift: i === 4,
      giftFrom: i === 4 ? "Kestrel" : null,
      grantedAt: new Date(Date.now() - (i + 2) * 0.9 * DAY).toISOString(),
      asset: { id: id(0x6000 + i), version: 1, width: 512, height: 512, model, hasTexture: false },
      art: { hue },
      obtainedVia: i === 6 ? "discord_member" : i === 2 ? "event" : "purchase",
    };
  });
  if (future)
    list.push({
      cosmeticId: id(0x5100),
      slug: "jetpack",
      kind: "jetpack",
      name: "Rocket Jetpack",
      test: false,
      gift: false,
      grantedAt: new Date(Date.now() - DAY).toISOString(),
      asset: { id: id(0x6100), version: 1, width: 512, height: 512, model: { thumbnail: file(30_000, 512) }, hasTexture: false },
      art: { hue: 10 },
    });
  return list;
}

/** `scale`: 500 more v2 items (300 capes, 120 pets, 80 wings) to measure the wardrobe with. */
function scaleItems(): Item[] {
  const kinds = [...Array(300).fill("cape"), ...Array(120).fill("pet"), ...Array(80).fill("wings")];
  return kinds.map((kind, i): Item => {
    const name = `${ADJECTIVES[i % ADJECTIVES.length]} ${kind === "cape" ? NOUNS.cape[i % 5] : kind === "pet" ? ["Fox", "Owl", "Cat", "Frog"][i % 4] : "Wings"} ${Math.floor(i / ADJECTIVES.length) + 1}`;
    const base = item(0x7000 + i, kind, name, { art: { hue: (i * 29) % 360 } });
    if (kind === "cape") return base;
    const m = MODELS[kind];
    return {
      ...base,
      asset: {
        id: id(0x8000 + i),
        version: 1,
        width: 512,
        height: 512,
        hasTexture: false,
        model: { geometry: { bytes: m.geometry.length }, texture: { bytes: 2000, width: 32, height: 32 }, thumbnail: { bytes: 30_000, width: 512, height: 512 }, textureFrames: m.frames ?? null, frameMs: m.frames ? [140] : [], attach: { anchor: m.anchor, side: m.side ?? null } },
      },
    };
  });
}

/** A v2 item's file, as `store_model_file` answers it: JSON text, or a picture's data URL. */
function modelFile(found: Item, part: string): string {
  const kind = found.kind === "jetpack" ? "pet" : found.kind;
  const m = MODELS[kind];
  if (part === "thumbnail") return thumbnail(kind, found.art.hue);
  if (part === "animation" && kind === "emote") return EMOTE_ANIMATION;
  if (part === "geometry" && m) return m.geometry;
  if (part === "texture" && m) return modelTexture(kind, found.art.hue, m.frames ?? 1);
  throw "This item doesn't have that file.";
}

// ---------- textures ----------

/** One cape atlas (22 × 17 units) at `scale` px per unit, at (x, y): frame `f` of `frames`. */
function drawAtlas(g: CanvasRenderingContext2D, x: number, y: number, scale: number, hue: number, f: number, frames: number) {
  const u = (n: number) => n * scale;
  const t = frames ? f / frames : 0;
  g.fillStyle = `hsl(${hue} 45% 22%)`;
  g.fillRect(x, y, u(22), u(17));
  // Front (1,1)-(11,17) and back (12,1)-(22,17): bands that drift down as the frames go by.
  for (const face of [1, 12]) {
    for (let row = 0; row < 16; row++) {
      const wave = Math.sin((row / 16) * Math.PI * 2 - t * Math.PI * 2);
      g.fillStyle = `hsl(${(hue + wave * 18 + 360) % 360} ${58 + wave * 12}% ${34 + wave * 14 + row}%)`;
      g.fillRect(x + u(face), y + u(1 + row), u(10), u(1));
    }
    // A glint that sweeps across.
    const glint = Math.floor(((t * 26) % 26) - 8);
    g.fillStyle = "rgba(255,255,255,0.35)";
    for (let k = 0; k < 3; k++) if (glint + k >= 0 && glint + k < 16) g.fillRect(x + u(face), y + u(1 + glint + k), u(10), u(0.5));
    g.fillStyle = `hsl(${hue} 70% 70%)`;
    g.fillRect(x + u(face + 4), y + u(6), u(2), u(2));
  }
}

const textures = new Map<string, string>();
export function texture(art: Item["art"], kind: Item["kind"]): string {
  const key = `${kind}:${art.hue}:${art.animated?.scale ?? 1}`;
  let url = textures.get(key);
  if (!url) {
    const c = document.createElement("canvas");
    const g = c.getContext("2d")!;
    if (kind === "cape") {
      const scale = Math.min(art.animated?.scale ?? 1, 16);
      c.width = 64 * scale;
      c.height = 32 * scale;
      drawAtlas(g, 0, 0, scale, art.hue, 0, art.animated?.frames ?? 0);
    } else {
      // A small emblem for items the page shows whole.
      c.width = c.height = 32;
      g.fillStyle = `hsl(${art.hue} 50% 30%)`;
      g.fillRect(8, 8, 16, 16);
      g.fillStyle = `hsl(${art.hue} 65% 55%)`;
      g.fillRect(10, 10, 12, 12);
      g.fillStyle = `hsl(${art.hue} 80% 78%)`;
      g.fillRect(14, 4, 4, 6);
      g.fillRect(4, 14, 6, 4);
      g.fillRect(22, 14, 6, 4);
    }
    url = c.toDataURL("image/png");
    textures.set(key, url);
  }
  return url;
}

const strips = new Map<string, string>();
function stripUrl(art: Item["art"], index: number): string {
  const anim = art.animated!;
  const m = manifest(anim);
  const key = `${art.hue}:${anim.scale}:${anim.frames}:${index}`;
  let url = strips.get(key);
  if (!url) {
    const frames = m.strips[index].frames;
    const c = document.createElement("canvas");
    c.width = m.width;
    c.height = frames * m.height;
    const g = c.getContext("2d")!;
    for (let k = 0; k < frames; k++) drawAtlas(g, 0, k * m.height, anim.scale, art.hue, index * m.framesPerStrip + k, anim.frames);
    url = c.toDataURL("image/png");
    strips.set(key, url);
  }
  return url;
}

// ---------- orders and Merit ----------

const STATUSES = ["paid", "paid", "paid", "paid", "paid", "refunded", "pending", "canceled", "refund_pending", "charged_back", "disputed", "declined"];

function ordersFor(flags: Set<string>) {
  const now = Date.now();
  if (!flags.has("orders"))
    return [
      { id: "o1", kind: "cosmetic", status: "paid", paymentMethod: "tebex", testMode: false, item: "Ember Cape", amountMinor: 499, currency: "USD", createdAt: new Date(now - 2 * DAY).toISOString(), gift: false, reference: "FL-7Q2M-K4R9" },
      { id: "o2", kind: "cosmetic", status: "paid", paymentMethod: "flint_coins", testMode: false, item: "Frost Cape", coins: 750, createdAt: new Date(now - 5 * DAY).toISOString(), gift: true, recipientName: "Alex" },
    ];
  const out: Record<string, unknown>[] = [];
  for (let i = 0, n = 0; out.length < 500; i++) {
    const created = new Date(now - i * 0.61 * DAY).toISOString();
    const lines = i % 9 === 4 ? 3 : i % 5 === 2 ? 2 : 1;
    // Order references shaped like the Store's (FL-XXXX-XXXX), one currency (the account's): no fixture-looking text.
    const code = (x: number) => (x * 2654435761 >>> 0).toString(36).toUpperCase().padStart(4, "0").slice(-4);
    const reference = lines > 1 || i % 3 === 0 ? `FL-${code(i + 11)}-${code(i * 7 + 3)}` : null;
    const merit = i % 7 === 3;
    const pack = i % 13 === 6;
    const gift = i % 10 === 1;
    for (let l = 0; l < lines && out.length < 500; l++, n++) {
      out.push({
        id: `order-${n}`,
        kind: pack ? "coins" : "cosmetic",
        status: STATUSES[(i + l) % STATUSES.length],
        paymentMethod: merit ? "flint_coins" : "tebex",
        testMode: false,
        item: pack ? "1,000 Merit" : `${ADJECTIVES[(i + l) % ADJECTIVES.length]} ${NOUNS.cape[(i + l) % NOUNS.cape.length]}`,
        coins: pack ? 1000 : merit ? 250 + ((i * 50) % 1000) : 500,
        amountMinor: merit ? null : pack ? 999 : 199 + ((i * 100) % 800),
        currency: merit ? null : "USD",
        createdAt: created,
        gift,
        recipientName: gift ? ["Kestrel", "Ashwyn", "Pixelmoss"][i % 3] : null,
        reference,
      });
    }
  }
  return out;
}

const REASONS = ["daily_reward", "spend", "purchase", "daily_reward", "test_grant", "refund_credit", "adjustment", "refund_reversal"];
function walletFor(flags: Set<string>, balance: number) {
  if (flags.has("dailyboundary")) {
    const day = new Date();
    day.setDate(day.getDate() - 2);
    const early = new Date(day);
    early.setHours(15, 59, 0, 0);
    const late = new Date(day);
    late.setHours(16, 1, 0, 0);
    const ledger = [
      { delta: 5, balanceAfter: balance, reason: "daily_reward", createdAt: late.toISOString() },
      { delta: 5, balanceAfter: balance - 5, reason: "daily_reward", createdAt: early.toISOString() },
    ];
    return { balance, ledger };
  }
  const daily = [...flags].map((f) => /^daily([0-9]+)(t?)$/.exec(f)).find(Boolean);
  if (daily) {
    const n = Number(daily[1]);
    const first = daily[2] ? 0 : 1;
    const week = [5, 5, 10, 15, 20, 25, 40];
    let after = balance;
    const ledger = Array.from({ length: n }, (_, i) => {
      const back = first + i;
      const at = new Date();
      at.setDate(at.getDate() - back);
      at.setHours(daily[2] && back === 0 ? Math.max(0, new Date().getHours() - 2) : 12, 0, 0, 0);
      const delta = week[(n - 1 - i) % 7];
      const entry = { delta, balanceAfter: after, reason: "daily_reward", createdAt: at.toISOString() };
      after -= delta;
      return entry;
    });
    // With orders as well: the streak first, then the older mixed movements below it.
    if (flags.has("orders")) return { balance, ledger: [...ledger, ...mixedLedger(60, after, n + 1).ledger] };
    return { balance, ledger };
  }
  return mixedLedger(flags.has("orders") ? 60 : 3, balance, 0);
}

function mixedLedger(count: number, balance: number, daysBack: number) {
  let after = balance;
  const ledger = Array.from({ length: count }, (_, i) => {
    const reason = REASONS[i % REASONS.length];
    const delta = reason === "spend" || reason === "refund_reversal" ? -250 - ((i * 50) % 500) : reason === "daily_reward" ? [5, 10, 15, 20, 25, 40][i % 6] : 500;
    const entry = { delta, balanceAfter: after, reason, createdAt: new Date(Date.now() - (daysBack + i * 0.8) * DAY).toISOString() };
    after -= delta;
    return entry;
  });
  return { balance, ledger };
}

// ---------- the Store ----------

/** Strip `index` as `store_cape_strip` answers it: PNG bytes. */
export const strip = async (art: Item["art"], index: number, preview = false): Promise<ArrayBuffer> =>
  (await fetch(stripUrl(preview && art.animated?.previewScale ? { ...art, animated: { ...art.animated, scale: art.animated.previewScale } } : art, index))).arrayBuffer();

/**
 * The Store's catalog for sale (`store_shop`), with `?store=v2` or `anim`: a few capes (an HD-like animated one with a
 * lighter preview, like the real catalog's Monarch's Cape), wings and a hat, with their prices.
 */
function shopFor(flags: Set<string>): Item[] {
  if (!flags.has("v2") && !flags.has("anim") && !flags.has("shop") && !flags.has("shop105")) return [];
  const priced = (it: Item, coins: number | null, minor: number | null, currency = "USD"): Item => ({ ...it, grantedAt: null, priceCoins: coins, directPriceMinor: minor, directCurrency: minor === null ? null : currency });
  const v2 = v2Items(false);
  const model = (kind: string, n: number, name: string, hue: number): Item => {
    const base = v2.find((i) => i.kind === kind)!;
    return { ...base, cosmeticId: id(0x9100 + n), slug: name.toLowerCase().replace(/[^a-z0-9]+/g, "-"), name, gift: false, giftFrom: null, obtainedVia: undefined, asset: { ...base.asset!, id: id(0x9200 + n) }, art: { hue } };
  };
  const list = [
    priced(item(0x9001, "cape", "Monarch's Cape", { art: { hue: 280, animated: { ...animatedArt(24, 16), previewScale: 8 } } }), 1615, 594),
    priced(item(0x9002, "cape", "Frostveil Cape", { art: { hue: 195 } }), 600, 499),
    priced(item(0x9003, "cape", "Sleepy Cat Cape", { art: { hue: 35, animated: animatedArt(12, 8) } }), 650, null),
    priced(item(0x9004, "cape", "Lightning Core", { art: { hue: 55, animated: { ...animatedArt(18, 16), previewScale: 8 } } }), 2000, 999),
    priced(model("wings", 1, "Glass Wings", 190), 1200, 799),
    priced(model("headwear", 2, "Sun Crown", 45), 450, 299),
  ];
  return flags.has("shop105") ? catalog105(list, (kind, n, name, hue) => model(kind, n, name, hue), priced) : list;
}

/** `?store=prodshop`: the real capes the Store lists (the rest of the real catalog is owned). */
const PROD_SHOP = ["Monarch's Cape", "Silent Night", "Fox Chess", "Sleeping Fox", "Eternal Blade (blue)", "Frostveil Cape", "Sleepy Cat Cape", "Lightning Core", "Draconis Cape", "Axolotl Lagoon Cape", "Panda Sage Cape", "Riftbreaker Cape"];

export function createStoreMock(params: URLSearchParams, accountName: (uuid: string) => string | null, active: () => string | null, extension?: StoreExtension) {
  const flags = new Set((params.get("store") ?? "").split(",").map((f) => f.trim()).filter(Boolean));
  const storeUrl = flags.has("staging") ? "https://flint-store-website-preview.example.workers.dev" : "https://store.flintclient.com";
  const signedIn = new Set<string>();
  const startSignedIn = flags.has("in") || flags.has("v2") || flags.has("offline") || flags.has("unreachable") || flags.has("many") || flags.has("anim") || flags.has("orders") || flags.has("empty") || flags.has("ordersfail") || flags.has("wearfail");
  const owned = inventoryFor(flags);
  // `prod`: the real production capes and pets, owned (devMockProd.ts; scripts/prod-art-proxy.mjs at `&prodart=`).
  const prodBase = params.get("prodart") ?? "http://localhost:5899";
  // `prodshop` (with prod): the real catalog split the way a player sees it: the Store lists real capes at their real
  // prices and art, the account owns the rest; no placeholder or test items anywhere, nothing worn but a real cape.
  const prodShop = flags.has("prodshop");
  if (prodShop) {
    flags.add("prod");
    owned.length = 0;
  }
  const prodReady = flags.has("prod")
    ? loadProd(prodBase).then((items) => {
        const at = Date.now();
        if (prodShop) {
          shop.length = 0;
          for (const name of PROD_SHOP) {
            const p = items.find((x) => x.name === name);
            if (!p) continue;
            const { listing, prod, ...rest } = p;
            shop.push({ ...rest, ...listing, test: false, gift: false, grantedAt: null, art: { hue: 0, prod } } as Item);
          }
          // As the real `store_shop` (shop.rs for_launcher): the Store lists everything, what the account owns too.
          for (const p of items.filter((x) => !PROD_SHOP.includes(x.name))) {
            const { listing, prod, ...rest } = p;
            shop.push({ ...rest, ...listing, test: false, gift: false, grantedAt: null, art: { hue: 0, prod } } as Item);
          }
          items = items.filter((x) => !PROD_SHOP.includes(x.name));
        }
        items.forEach(({ listing: _l, ...p }, i) => owned.push({ ...p, test: false, gift: false, grantedAt: new Date(at - i * 3 * 3_600_000).toISOString(), art: { hue: 0, prod: p.prod } }));
        const wear = params.get("prodcape") ?? "Crimson Bloom";
        const cape = items.find((p) => p.kind === "cape" && p.name === wear);
        if (cape) firstWorn.cape = cape.cosmeticId;
        const pet = items.find((p) => p.kind === "pet");
        if (pet && params.has("prodpet")) firstWorn.pet = pet.cosmeticId;
        // `prodwings` (with v2): the placeholder Frost Wings too, which leave the cape on.
        if (params.has("prodwings")) firstWorn.back = id(0x5001);
      })
    : null;
  const shop = shopFor(flags);
  // The real catalog lists every real item; the preview splits it into a shop and an inventory, so a creator card's
  // items (prodshop) may come from either.
  const listedItem = (cosmeticId: string) => shop.find((s) => s.cosmeticId === cosmeticId) ?? (prodShop ? owned.find((s) => s.cosmeticId === cosmeticId) : undefined);
  const firstWorn: Record<string, string> = {};
  if (flags.has("anim")) firstWorn.cape = CAPE_IDS.flame;
  else if (flags.has("many")) {
    firstWorn.cape = id(13);
    firstWorn.head = id(10 + 240 + 30 + 2);
  }
  if (flags.has("v2") && !prodShop) {
    firstWorn.back = id(0x5000);
    firstWorn.head = id(0x5002);
  }
  const equipped: Record<string, Record<string, string>> = {};
  const worn = (uuid: string) => (equipped[uuid] ??= { ...firstWorn });
  const wheels: Record<string, (string | null)[]> = {};
  const wheel = (uuid: string) => (wheels[uuid] ??= flags.has("empty") ? Array(8).fill(null) : [id(0x5009), id(0x500a), null, null, null, null, null, null]);
  const versions: Record<string, number> = {};
  const version = (uuid: string) => versions[uuid] ?? 3;
  const startCape = CAPE_PARAM[params.get("cape") ?? ""];
  const starter = params.get("cape") ? active() : null;
  if (starter) {
    signedIn.add(starter);
    if (startCape) worn(starter).cape = startCape;
  }
  let balance = flags.has("empty") ? 0 : flags.has("rich") ? 25_000 : 1250;
  const creators = creatorsFor(shop, !flags.has("shop105") || flags.has("nocreators"));
  // `prodshop`: the Store's real partner creators (GET /api/v1/creators/ through the proxy), with their real logos and
  // banners; their items are the real ones the mock Store lists.
  // The launcher only takes https or data:image pictures, so the preview passes each real logo and banner as data.
  const picture = async (u: unknown): Promise<string | null> => {
    if (typeof u !== "string" || !u) return null;
    try {
      const b = new Uint8Array(await prodBytes(prodBase, u));
      const type = b[0] === 0x89 ? "image/png" : b[0] === 0xff ? "image/jpeg" : b[0] === 0x47 ? "image/gif" : "image/webp";
      let bin = "";
      for (let i = 0; i < b.length; i += 0x8000) bin += String.fromCharCode(...b.subarray(i, i + 0x8000));
      return `data:${type};base64,${btoa(bin)}`;
    } catch {
      return null;
    }
  };
  const prodCreators = (prodShop ? fetch(`${prodBase}/creators`).then((r) => r.json()) : Promise.resolve({ creators: [] }))
    .then(async (j: { creators?: Json[] }) => {
      const list = (j.creators ?? []).filter((c) => typeof c.handle === "string");
      const pics = new Map(await Promise.all(list.map(async (c) => [c.handle, { avatar: await picture(c.avatar_url), banner: await picture(c.banner_url) }] as const)));
      return { list, pics };
    })
    .then(
      ({ list, pics }) => {
        const card = (c: Json) => {
          // Like the app (storefront.rs): the listing's preview_items are catalog ids, shown as the catalog's items.
          const pool = [...shop, ...owned];
          const ids = (Array.isArray(c.preview_items) ? (c.preview_items as Json[]) : []).map((p) => String(p.cosmetic_id));
          const picked = ids.map((i) => pool.find((s) => s.cosmeticId === i)).filter((s): s is Item => !!s);
          const items = picked.length ? picked : pool.filter((s) => s.creator?.handle === c.handle);
          return { handle: String(c.handle), displayName: String(c.display_name ?? c.handle), avatarUrl: pics.get(c.handle)?.avatar ?? null, bannerUrl: pics.get(c.handle)?.banner ?? null, accent: c.accent ?? null, bio: c.bio ?? null, links: Array.isArray(c.links) ? c.links : [], itemCount: Number(c.item_count ?? items.length), previewItems: items.slice(0, 10) };
        };
        return {
          list: () => ({ available: list.length > 0, creators: list.map(card) }),
          one: (handle: string) => {
            const c = list.find((x) => x.handle === handle);
            if (!c) throw "That creator's storefront isn't there any more.";
            const items = [...shop, ...owned].filter((s) => s.creator?.handle === handle);
            return { creator: card(c), cosmetics: items, featured: items.slice(0, 2).map((i) => i.cosmeticId), sections: [] };
          },
        };
      },
      () => ({ list: () => ({ available: false, creators: [] }), one: (): never => { throw "Flint couldn't reach the Store."; } }),
    );
  const bought = new Set<string>();
  const creatorLinked = new Set<string>();
  let supported: { code: string; name: string; username: string; savedAt: number } | null = null;
  const itemsOf = (uuid: string): Item[] => [
    ...[...owned, ...shop.filter((s) => bought.has(s.cosmeticId)).map((s) => ({ ...s, grantedAt: new Date().toISOString(), obtainedVia: "purchase" }))].map((o) => ({ ...o, ...extension?.decorate(uuid, o) })),
    ...(extension?.extra(uuid) ?? []),
  ];
  const offline = flags.has("offline") || flags.has("unreachable");
  const badgeOwned = flags.has("badgesall")
    ? ["default", "owner", "co_owner", "developer", "staff", "content_creator", "trial_creator", "vip", "special"]
    : ["default", "staff"];
  const chosenBadge: Record<string, string> = {};
  const badgesOf = (uuid: string) =>
    flags.has("badges") || flags.has("badgesall") ? { known: true, badges: badgeOwned, badge: chosenBadge[uuid] ?? "staff" } : { known: false, badges: ["default"], badge: "default" };

  const view = (uuid: string) => {
    const signed = signedIn.has(uuid) || (startSignedIn && !signedIn.has(`out:${uuid}`));
    const locked = flags.has("locked") && !signed;
    return {
      uuid,
      storeUrl,
      signedIn: signed,
      locked,
      name: accountName(uuid),
      stale: signed && offline,
      fetchedAt: signed && !flags.has("unreachable") ? Date.now() - (offline ? 6 * 60_000 : 0) : null,
      problem: locked
        ? "Flint couldn't read your saved Flint Store sign-in. Try again, and allow Flint if your system asks."
        : signed && offline
          ? "Flint can't reach the Flint Store right now. Check your connection and try again."
          : null,
      inventory:
        signed && !flags.has("unreachable")
          ? {
              version: version(uuid),
              name: accountName(uuid) ?? "Steve",
              balance,
              owned: itemsOf(uuid).map(({ art: _art, ...rest }) => rest),
              equipped: { ...worn(uuid) },
              ...(flags.has("v2") ? { emotes: [...wheel(uuid)] } : {}),
            }
          : null,
    };
  };

  async function storeCall(cmd: string, args: Record<string, any>): Promise<unknown> {
    if (prodReady) await prodReady;
    if (flags.has("slow")) await sleep(2500);
    // `lag`: each answer arrives on its own, as from the real Store (to measure the page staying still while they do).
    if (flags.has("lag")) await sleep(LAG[cmd] ?? 0);
    switch (cmd) {
      case "store_info":
        return { storeUrl, contractVersion: 1, production: !flags.has("staging") };
      case "store_inventory":
        if (flags.has("error")) throw "Flint couldn't open its Store cache: the folder is read only.";
        return view(args.uuid);
      case "store_sign_in":
        await sleep(600);
        signedIn.add(args.uuid);
        signedIn.delete(`out:${args.uuid}`);
        return view(args.uuid);
      case "store_sign_out":
        signedIn.delete(args.uuid);
        signedIn.add(`out:${args.uuid}`);
        return;
      case "store_equip":
        await sleep(450);
        if (flags.has("wearfail")) throw "This account doesn't own that item (any more). The Flint Store decides what you own.";
        if (args.cosmeticId) worn(args.uuid)[args.slot] = args.cosmeticId;
        else delete worn(args.uuid)[args.slot];
        versions[args.uuid] = version(args.uuid) + 1;
        return view(args.uuid);
      case "store_set_emotes": {
        await sleep(350);
        if (!flags.has("v2")) throw "The Flint Store refused that (HTTP 404). Try again later.";
        const slots = (args.slots as (string | null)[]).slice(0, 8);
        const emotes = new Set(itemsOf(args.uuid).filter((o) => o.kind === "emote").map((o) => o.cosmeticId));
        if (slots.length !== 8 || slots.some((s) => s && !emotes.has(s))) throw "That emote can't go on your emote wheel.";
        wheels[args.uuid] = slots;
        versions[args.uuid] = version(args.uuid) + 1;
        return view(args.uuid);
      }
      // "Support a creator", as the Store contract answers (GET /api/v1/referral/?ref=): NOVA10, its handle nova and its
      // old code NOVA9 (an alias) name Nova and answer her current code; RATELIMIT is 429; anything else 404.
      case "store_supported_creator":
        return supported;
      case "store_support_creator": {
        await sleep(400);
        const typed = String(args.code ?? "").trim();
        if (!/^[A-Za-z0-9_]{3,20}$/.test(typed)) return { status: "invalid" };
        if (typed.toUpperCase() === "RATELIMIT") return { status: "limited" };
        if (!["nova10", "nova9", "nova"].includes(typed.toLowerCase())) return { status: "notFound" };
        supported = { code: "NOVA10", name: "Nova", username: "nova", savedAt: Math.floor(Date.now() / 1000) };
        return { status: "supported", ...supported };
      }
      case "store_forget_supported_creator":
        supported = null;
        return null;
      case "store_creator_link": {
        await sleep(500);
        // Mirror the Rust normalize: ignore case, spaces and dashes; a valid code is eight letters/digits.
        const clean = String(args.code ?? "").replace(/[^a-z0-9]/gi, "").toUpperCase();
        if (clean.length !== 8) return { status: "invalidCode" };
        if (clean === "LOCKED00") return { status: "locked" };
        if (clean === "RATE0000") return { status: "limited" };
        if (clean === "USED00000".slice(0, 8)) return { status: "invalidCode" };
        if (creatorLinked.has(args.uuid)) return { status: "alreadyLinked" };
        creatorLinked.add(args.uuid);
        const grants = shop.filter((s) => s.kind === "cape" && !bought.has(s.cosmeticId)).slice(0, 3);
        for (const g of grants) bought.add(g.cosmeticId);
        versions[args.uuid] = version(args.uuid) + 1;
        return { status: "linked", creator: { username: "notzeox", displayName: "NotZeox" }, capesOwned: grants.length, capesGiven: 12, version: version(args.uuid) };
      }
      case "store_shop":
        if (flags.has("shop105")) {
          const items = shop.filter((x) => !bought.has(x.cosmeticId)).map(({ art: _art, grantedAt: _g, test: _t, gift: _gift, giftFrom: _gf, obtainedVia: _o, ...rest }) => rest);
          return { items, collections: creators.home(true).collections };
        }
        return shop.map(({ art: _art, grantedAt: _g, test: _t, gift: _gift, giftFrom: _gf, obtainedVia: _o, ...rest }) => rest);
      case "store_shop_asset": {
        const found = listedItem(args.cosmeticId);
        if (!found) throw "The Flint Store doesn't list that item.";
        if (found.art.prod?.poster && found.asset?.hasTexture !== false) return prodDataUrl(prodBase, found.art.prod.poster);
        if (found.art.prod?.model?.thumbnail && found.asset?.hasTexture === false) return prodDataUrl(prodBase, found.art.prod.model.thumbnail);
        return found.asset?.hasTexture === false ? modelFile(found, "thumbnail") : texture(found.art, found.kind);
      }
      case "store_shop_strip": {
        const found = listedItem(args.cosmeticId);
        const prod = found?.art.prod;
        if (prod) {
          const url = (args.preview ? prod.previewStrips : prod.strips)[args.index];
          if (!url) throw "This animation has no such part.";
          return prodBytes(prodBase, url).then((b) => b.slice(0));
        }
        if (!found?.art.animated) throw "This item isn't animated.";
        await sleep(120);
        return strip(found.art, args.index, !!args.preview);
      }
      case "store_model_file": {
        const found = itemsOf(args.uuid).find((o) => o.cosmeticId === args.cosmeticId) ?? listedItem(args.cosmeticId);
        if (!found) throw "This account doesn't own that item.";
        const pm = found.art.prod?.model;
        if (pm) {
          const url = pm[args.part as keyof typeof pm];
          if (!url) throw "This item doesn't have that file.";
          return args.part === "geometry" || args.part === "animation" ? prodText(prodBase, url) : prodDataUrl(prodBase, url);
        }
        await sleep(80);
        // QA: `&emoteUrl=…` plays a real emote file (animation.json) on every mock emote.
        const emoteUrl = params.get("emoteUrl");
        if (emoteUrl && args.part === "animation" && found.kind === "emote") return (await fetch(emoteUrl)).text();
        return modelFile(found, String(args.part));
      }
      case "store_changes":
        if (offline) return { state: "offline" };
        return view(args.uuid).signedIn ? { state: "ok", changed: args.since !== version(args.uuid), version: version(args.uuid), pollAfterSeconds: 25 } : { state: "signedOut" };
      case "store_asset": {
        const found = itemsOf(args.uuid).find((o) => o.cosmeticId === args.cosmeticId);
        if (!found) throw "Flint has no Store inventory for this account yet.";
        if (found.art.prod?.poster) return prodDataUrl(prodBase, found.art.prod.poster);
        return found.art.testCape ? capeAsset(found.cosmeticId) : texture(found.art, found.kind);
      }
      case "store_cape_strip": {
        const found = itemsOf(args.uuid).find((o) => o.cosmeticId === args.cosmeticId);
        if (found?.art.testCape) return capeStrip(found.cosmeticId, args.index);
        const prod = found?.art.prod;
        if (prod) {
          const url = (args.preview ? prod.previewStrips : prod.strips)[args.index];
          if (!url) throw "This animation has no such part.";
          return prodBytes(prodBase, url).then((b) => b.slice(0));
        }
        if (!found?.art.animated) throw "This item isn't animated.";
        await sleep(120);
        return strip(found.art, args.index, !!args.preview);
      }
      case "badge_list":
        if (offline) throw "Flint can't reach the Flint Store right now. Check your connection and try again.";
        return badgesOf(args.uuid);
      case "badge_set": {
        await sleep(350);
        if (flags.has("badgefail")) throw "You're changing your badge too often. Wait a minute and try again.";
        if (!badgeOwned.includes(args.tag) || !badgesOf(args.uuid).known) throw "That badge isn't yours (any more). Flint decides which badges you have.";
        chosenBadge[args.uuid] = args.tag;
        return badgesOf(args.uuid);
      }
      case "store_creators":
        return prodShop ? (await prodCreators).list() : creators.list();
      case "store_creator":
        await sleep(200);
        return prodShop ? (await prodCreators).one(String(args.handle)) : creators.one(String(args.handle));
      case "store_home": {
        const home = creators.home(!flags.has("nobanners") && !prodShop);
        // QA: `&featureEmotes` features the account's own emotes first, so an owned emote's Store page opens from Home.
        const who = active();
        if (params.has("featureEmotes") && who) home.featured = [...itemsOf(who).filter((o) => o.kind === "emote").map((o) => o.cosmeticId), ...home.featured];
        return home;
      }
      case "store_buy": {
        await sleep(500);
        const found = listedItem(args.cosmeticId);
        if (!signedIn.has(args.uuid) && !(startSignedIn && !signedIn.has(`out:${args.uuid}`))) return { ok: false, error: "signed_out" };
        if (!found || found.priceCoins == null) return { ok: false, error: "not_for_sale" };
        if (bought.has(found.cosmeticId) || owned.some((o) => o.cosmeticId === found.cosmeticId)) return { ok: false, error: "already_owned" };
        if (flags.has("pricechange") && args.expectedPrice === found.priceCoins) {
          found.priceCoins += 50;
          return { ok: false, error: "price_changed", price_coins: found.priceCoins };
        }
        if (balance < found.priceCoins) return { ok: false, error: "insufficient_coins", balance };
        balance -= found.priceCoins;
        bought.add(found.cosmeticId);
        versions[args.uuid] = version(args.uuid) + 1;
        return { ok: true, replay: false, order_id: `ord_${Date.now()}`, balance, price_coins: found.priceCoins };
      }
      case "store_wallet":
        if (offline) throw "Flint can't reach the Flint Store right now. Check your connection and try again.";
        return walletFor(flags, balance);
      case "store_orders":
        if (offline) throw "Flint can't reach the Flint Store right now. Check your connection and try again.";
        if (flags.has("ordersfail")) throw "The Flint Store isn't available right now. Try again in a few minutes.";
        return ordersFor(flags);
      case "store_approve_link":
        if (flags.has("badcode"))
          throw "store.flintclient.com has no sign-in waiting for that code. A code works once, for 10 minutes, and only on the Flint Store that showed it: this Flint approves codes from store.flintclient.com, so a code from a staging or test Store can't be approved here. Check the code, or start the sign-in again on store.flintclient.com.";
        return;
    }
    throw new Error(`devMock: unknown command ${cmd}`);
  }
  return Object.assign(storeCall, {
    /** The account's inventory changed at the Store (the change feed reports it). */
    bump(uuid: string) {
      versions[uuid] = version(uuid) + 1;
    },
    /** The Store took `cosmeticId` off (it stopped counting). */
    takeOff(uuid: string, cosmeticId: string) {
      const wearing = worn(uuid);
      for (const slot of Object.keys(wearing)) if (wearing[slot] === cosmeticId) delete wearing[slot];
    },
    signedIn: (uuid: string) => view(uuid).signedIn,
  });
}
