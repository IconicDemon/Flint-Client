/*
 * Minecraft's own default skin for a player whose skin can't be had (Mojang slow or unreachable, an offline account): Steve
 * or Alex as the game itself picks for that UUID, so the head, the Home character and every try-on show the player the
 * game would, never Flint's studio mannequin. The textures come from Mojang's texture host at runtime (never bundled), read
 * through an image (the launcher's pages may load https pictures but not fetch them) into a data URL like a real skin.
 */
import type { Skin } from "./store";

const TEXTURES = "https://textures.minecraft.net/texture/";
/** The classic default skins: Steve (wide arms) and Alex (slim arms). */
export const DEFAULT_SKINS = {
  classic: `${TEXTURES}1a4af718455d4aab528e7a61f86fa25e6a369d1768dcb13f7df319a713eb810b`,
  slim: `${TEXTURES}3b60a1f6d562f52aaebbf1434f1de147933a3affe0e764fa49ea057536623cd3`,
} as const;

/**
 * Steve or Alex for a UUID as Minecraft picks it: Alex when Java's `UUID.hashCode()` is odd. That hash is the XOR of the
 * UUID's four 32-bit words, so its lowest bit is the XOR of the four words' lowest bits: hex digits 7, 15, 23 and 31.
 */
export function defaultSkinModel(uuid: string): "classic" | "slim" {
  const hex = uuid.replace(/-/g, "").toLowerCase();
  if (!/^[0-9a-f]{32}$/.test(hex)) return "classic";
  const bit = (i: number) => parseInt(hex[i], 16) & 1;
  return (bit(7) ^ bit(15) ^ bit(23) ^ bit(31)) === 1 ? "slim" : "classic";
}

const loaded = new Map<string, Promise<string>>();

function asDataUrl(src: string): Promise<string> {
  let known = loaded.get(src);
  if (!known) {
    known = new Promise<string>((resolve, reject) => {
      const img = new Image();
      img.crossOrigin = "anonymous";
      img.decoding = "async";
      img.onload = () => {
        try {
          const canvas = document.createElement("canvas");
          canvas.width = img.naturalWidth;
          canvas.height = img.naturalHeight;
          canvas.getContext("2d")!.drawImage(img, 0, 0);
          resolve(canvas.toDataURL("image/png"));
        } catch (e) {
          reject(e);
        }
      };
      img.onerror = () => reject(new Error("default skin"));
      img.src = src;
    });
    // A failure is asked again next time (the network may be back).
    known.catch(() => loaded.delete(src));
    loaded.set(src, known);
  }
  return known;
}

/** The default skin for `uuid` as a {@link Skin}; rejects when Mojang's texture host can't be reached either. */
export async function defaultSkin(uuid: string): Promise<Skin> {
  const model = defaultSkinModel(uuid);
  return { dataUrl: await asDataUrl(DEFAULT_SKINS[model]), model, capeUrl: null };
}
