// Browser-only development stand-in: the REAL production catalog's capes, pets and wings, owned by the mock account
// (`?demo&store=prod&prodart=http://localhost:5899`, with scripts/prod-art-proxy.mjs running), so the previews can be
// checked against every real animated cape. Read-only public catalog and art; never bundled into production builds.
import type { CapeAnimation } from "./capeAnimation";

/** Where a production item's files are (addresses as the catalog lists them). */
export type ProdArt = {
  poster: string | null;
  strips: string[];
  previewStrips: string[];
  model?: { geometry?: string; texture?: string; thumbnail?: string; animation?: string };
};

export type ProdItem = {
  cosmeticId: string;
  slug: string;
  kind: string;
  name: string;
  asset: { id: string; version: number; width: number; height: number; animation: CapeAnimation | null; model?: unknown; hasTexture?: boolean };
  prod: ProdArt;
  /** The catalog's own prices, creator and facts, as `store_shop` lists them (`?store=prodshop`). */
  listing: Record<string, unknown>;
};

type Json = Record<string, any>;

/** The manifest as Rust's store/anim.rs `parse` hands it to the interface (camelCase, the preview with the main timing). */
function animation(a: Json | null | undefined): CapeAnimation | null {
  if (!a || a.v !== 1 || a.layout !== "cape-atlas-22x17") return null;
  const frames = (v: Json): CapeAnimation => ({
    scale: v.scale,
    width: v.width,
    height: v.height,
    frameCount: a.frame_count,
    durationsMs: a.durations_ms,
    durationMs: a.duration_ms,
    framesPerStrip: v.frames_per_strip,
    strips: (v.strips as Json[]).map((s) => ({ frames: s.frames })),
  });
  const main = frames(a);
  const preview = a.preview && a.preview.scale < a.scale ? frames(a.preview) : null;
  return preview ? { ...main, preview } : main;
}

const file = (f: Json | null | undefined) => (f ? { bytes: f.bytes ?? 0, width: f.width ?? null, height: f.height ?? null } : null);

export async function loadProd(base: string): Promise<ProdItem[]> {
  const [shop, community] = await Promise.all([fetch(`${base}/catalog/cosmetics`).then((r) => r.json()), fetch(`${base}/catalog/community`).then((r) => r.json())]);
  const raw: Json[] = [...(shop.items ?? []), ...((community.rewards ?? []) as Json[]).map((r) => r.cosmetic ?? r)];
  const out: ProdItem[] = [];
  for (const it of raw) {
    const a = it.asset;
    if (!a || !it.cosmetic_id || (it.kind !== "cape" && it.kind !== "pet" && it.kind !== "wings")) continue;
    if (out.some((o) => o.cosmeticId === it.cosmetic_id)) continue;
    const m = a.model;
    out.push({
      cosmeticId: it.cosmetic_id,
      slug: it.slug ?? it.cosmetic_id,
      kind: it.kind,
      name: it.name ?? it.slug,
      asset: {
        id: a.id,
        version: a.version ?? 1,
        width: a.width ?? 512,
        height: a.height ?? 512,
        animation: animation(a.animation),
        ...(m
          ? {
              hasTexture: false,
              model: {
                geometry: file(m.geometry),
                texture: file(m.texture),
                animation: file(m.animation),
                thumbnail: file(m.thumbnail),
                textureFrames: m.texture_frames ?? null,
                frameMs: m.frame_ms == null ? [] : Array.isArray(m.frame_ms) ? m.frame_ms : [m.frame_ms],
                attach: m.attach ? { anchor: m.attach.anchor ?? null, side: m.attach.side ?? null } : null,
                hidesCape: !!m.hides_cape,
              },
            }
          : {}),
      },
      listing: {
        description: it.description ?? null,
        creator: it.creator ? { handle: it.creator.handle, displayName: it.creator.display_name ?? it.creator.handle, avatarUrl: it.creator.avatar_url ?? null } : null,
        releasedAt: it.released_at ?? null,
        priceCoins: it.price_coins ?? null,
        directPriceMinor: it.direct_price_minor ?? null,
        directCurrency: it.direct_currency ?? null,
        listPriceCoins: it.list_price_coins ?? null,
        listDirectPriceMinor: it.list_direct_price_minor ?? null,
        markdownPercent: it.markdown_percent ?? 0,
        animated: !!it.animated,
        hd: !!it.hd,
        limitedEdition: !!it.limited_edition,
        seasonal: !!it.seasonal,
        seasonLabel: it.season_label ?? null,
        tags: it.tags ?? [],
        collections: [],
      },
      prod: {
        poster: a.url ?? null,
        strips: (a.animation?.strips ?? []).map((s: Json) => s.cdn_url ?? s.url),
        previewStrips: (a.animation?.preview?.strips ?? []).map((s: Json) => s.cdn_url ?? s.url),
        model: m ? { geometry: m.geometry?.url, texture: m.texture?.url, thumbnail: m.thumbnail?.url ?? a.url, animation: m.animation?.url } : undefined,
      },
    });
  }
  return out;
}

const bytes = new Map<string, Promise<ArrayBuffer>>();
/** A production file through the proxy (kept for the visit). */
export function prodBytes(base: string, url: string): Promise<ArrayBuffer> {
  let known = bytes.get(url);
  if (!known) {
    known = fetch(`${base}/art?u=${encodeURIComponent(url)}`).then((r) => {
      if (!r.ok) throw `HTTP ${r.status}`;
      return r.arrayBuffer();
    });
    bytes.set(url, known);
    known.catch(() => bytes.delete(url));
  }
  return known;
}

export async function prodDataUrl(base: string, url: string, type = "image/png"): Promise<string> {
  const buf = new Uint8Array(await prodBytes(base, url));
  let bin = "";
  for (let i = 0; i < buf.length; i += 0x8000) bin += String.fromCharCode(...buf.subarray(i, i + 0x8000));
  return `data:${type};base64,${btoa(bin)}`;
}

export async function prodText(base: string, url: string): Promise<string> {
  return new TextDecoder().decode(await prodBytes(base, url));
}
