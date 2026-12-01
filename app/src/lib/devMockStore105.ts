/*
 * Dev mock (`?store=...,shop105`): the Store 1.0.5 data the Cosmetics/Store redesign shows, in full: a catalog across
 * every kind with sales, NEW items, creators and collections; two creators with storefronts; Store Home banners; and an
 * in-app Merit purchase that answers like the real Store (insufficient Merit, a changed price, already owned).
 * Pictures are drawn by the mock (no real art). Never in production builds: devMock.ts is only loaded with `?demo`.
 */
import type { Item } from "./devMockStore";

const DAY = 86_400_000;
const ago = (days: number) => new Date(Date.now() - days * DAY).toISOString();

/** SVG banners drawn here (Flint's own shapes, no outside art), as data URLs the page treats like the Store's https ones. */
function banner(title: string, hue: number, hue2: number): string {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="1280" height="720" viewBox="0 0 1280 720">
<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="hsl(${hue} 70% 22%)"/><stop offset="1" stop-color="hsl(${hue2} 75% 12%)"/></linearGradient>
<radialGradient id="r" cx="0.7" cy="0.45" r="0.6"><stop offset="0" stop-color="hsl(${hue} 90% 60%)" stop-opacity="0.55"/><stop offset="1" stop-color="hsl(${hue} 90% 60%)" stop-opacity="0"/></radialGradient></defs>
<rect width="1280" height="720" fill="url(#g)"/><rect width="1280" height="720" fill="url(#r)"/>
${Array.from({ length: 14 }, (_, i) => `<rect x="${760 + (i % 5) * 92}" y="${120 + Math.floor(i / 5) * 170}" width="64" height="104" rx="6" fill="hsl(${hue + i * 9} 80% ${55 + (i % 3) * 8}%)" opacity="0.85" transform="rotate(${(i % 3) * 6 - 6} ${790 + (i % 5) * 92} ${170 + Math.floor(i / 5) * 170})"/>`).join("")}
<text x="80" y="330" font-family="Segoe UI, sans-serif" font-size="96" font-weight="900" fill="#fff">${title.split(" ")[0]}</text>
<text x="80" y="430" font-family="Segoe UI, sans-serif" font-size="96" font-weight="900" fill="#fff" opacity="0.85">${title.split(" ").slice(1).join(" ")}</text></svg>`;
  return `data:image/svg+xml;utf8,${encodeURIComponent(svg)}`;
}

function avatar(letter: string, hue: number): string {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="96" height="96"><rect width="96" height="96" rx="14" fill="hsl(${hue} 60% 40%)"/><text x="48" y="64" text-anchor="middle" font-family="Segoe UI, sans-serif" font-size="52" font-weight="800" fill="#fff">${letter}</text></svg>`;
  return `data:image/svg+xml;utf8,${encodeURIComponent(svg)}`;
}

const CREATORS = [
  { handle: "kestrel", displayName: "Kestrel", accent: "#ff7a1a", bio: "Pixel artist. Capes, wings and the odd glowing hat. New drops every season.", links: [{ url: "https://youtube.com/@kestrel", label: "YouTube" }, { url: "https://x.com/kestrel", label: "X" }], hue: 24 },
  { handle: "nightloom", displayName: "Nightloom", accent: "#7a5cff", bio: "Neon, glass and late-night colours.", links: [{ url: "https://twitch.tv/nightloom", label: "Twitch" }], hue: 255 },
  { handle: "mossbyte", displayName: "Mossbyte", accent: "#2fbf71", bio: "", links: [], hue: 145 },
];

/** Adds the 1.0.5 fields to the mock catalog and more items across every kind. */
export function catalog105(base: Item[], make: (kind: string, n: number, name: string, hue: number) => Item, priced: (it: Item, coins: number | null, minor: number | null, currency?: string) => Item): Item[] {
  const more: [string, string, number, number | null, number | null][] = [
    ["wings", "Ember Drake Wings", 18, 1350, 899],
    ["wings", "Holo Angel Wings With An Extraordinarily Long Name", 190, 1350, null],
    ["wings", "Cloud Wings", 210, 900, 599],
    ["headwear", "Halo of the Morning Star", 50, 750, 499],
    ["headwear", "Frog Hat", 110, 450, null],
    ["aura", "Rose Aura", 340, 850, 599],
    ["aura", "Spark Field", 60, 1100, 799],
    ["pet", "Busy Bee", 48, 1200, 799],
    ["pet", "Pocket Dragon", 0, 1600, 1099],
    ["shield", "Enchanted Rune Shield", 200, 875, 599],
    ["gloves", "Ember Gauntlets", 20, 650, 399],
    ["emote", "Victory Dance", 280, 400, null],
  ];
  const extra = more.map(([kind, name, hue, coins, minor], i) => priced(make(kind, 40 + i, name, hue), coins, minor));
  const all = [...base, ...extra];
  return all.map((it, i): Item => {
    const creator = i % 3 === 0 ? CREATORS[0] : i % 5 === 1 ? CREATORS[1] : null;
    const sale = i % 4 === 1;
    const out: Item = {
      ...it,
      description: i % 2 ? `${it.name}: a Flint cosmetic that looks right from every angle.` : "Hand-made pixel art with a soft glow. Animated in game.",
      creator: creator ? { handle: creator.handle, displayName: creator.displayName, avatarUrl: avatar(creator.displayName[0], creator.hue) } : null,
      releasedAt: ago(i < 3 ? 2 + i : 20 + i * 3),
      markdownPercent: sale ? 20 : 0,
      listPriceCoins: sale && it.priceCoins ? Math.round(it.priceCoins / 0.8) : null,
      listDirectPriceMinor: sale && it.directPriceMinor ? Math.round(it.directPriceMinor / 0.8) : null,
      animated: !!it.art.animated,
      hd: i % 6 === 0,
      limitedEdition: i % 7 === 2,
      seasonal: i % 8 === 3,
      seasonLabel: i % 8 === 3 ? "Winter 2026" : null,
      tags: [],
      collections: i % 3 === 0 ? ["ember-collection"] : i % 3 === 1 ? ["neon-nights"] : [],
    };
    return out;
  });
}

export const COLLECTIONS = [
  { slug: "ember-collection", title: "Ember Collection", description: "Warm capes, wings and auras for the cold months.", ids: [] as string[] },
  { slug: "neon-nights", title: "Neon Nights", description: "Glass, light and late-night colours.", ids: [] as string[] },
];

/** `store_creators`, `store_creator`, `store_home` from the mock catalog. */
export function creatorsFor(shop: Item[], none: boolean) {
  const strip = (it: Item) => {
    const { art: _a, grantedAt: _g, test: _t, gift: _gi, giftFrom: _gf, obtainedVia: _o, ...rest } = it;
    return rest;
  };
  const card = (c: (typeof CREATORS)[number], withPreview: boolean) => {
    const items = shop.filter((s) => s.creator?.handle === c.handle);
    return {
      handle: c.handle,
      displayName: c.displayName,
      avatarUrl: avatar(c.displayName[0], c.hue),
      bannerUrl: c.handle === "mossbyte" ? null : banner(c.displayName + " Storefront", c.hue, c.hue + 40),
      accent: c.accent,
      bio: c.bio || null,
      links: c.links,
      itemCount: items.length,
      previewItems: withPreview ? items.slice(0, 10).map(strip) : [],
    };
  };
  return {
    list: () => (none ? { available: false, creators: [] } : { available: true, creators: CREATORS.map((c) => card(c, true)) }),
    one: (handle: string) => {
      const c = CREATORS.find((x) => x.handle === handle);
      if (!c || none) throw "That creator's storefront isn't there any more.";
      const items = shop.filter((s) => s.creator?.handle === handle);
      return {
        creator: card(c, false),
        cosmetics: items.map(strip),
        featured: items.slice(0, 2).map((i) => i.cosmeticId),
        sections: handle === "kestrel" ? [{ title: "Winter drop", cosmeticIds: items.slice(0, 3).map((i) => i.cosmeticId) }, { title: "Classics", cosmeticIds: items.slice(3).map((i) => i.cosmeticId) }] : [],
      };
    },
    home: (banners: boolean) => ({
      banners: banners
        ? [
            { id: "b1", title: "Ember Collection", alt: "Ember Collection", art: banner("Ember Collection", 20, 350), width: 1280, height: 720, collection: "ember-collection", linkCosmeticId: null, linkUrl: null },
            { id: "b2", title: "Neon Nights", alt: "Neon Nights", art: banner("Neon Nights", 260, 200), width: 1280, height: 720, collection: "neon-nights", linkCosmeticId: null, linkUrl: null },
          ]
        : [],
      featured: shop.slice(0, 8).map((s) => s.cosmeticId),
      collections: COLLECTIONS,
      rotateMs: 7000,
    }),
  };
}
