// A Bedrock geometry file read into plain data (no three.js), so the Store and wardrobe pages can read a model's
// geometry without loading the 3D engine; lib/bedrockModel.ts builds the meshes from it (and re-exports this).
export type Vec3 = [number, number, number];
export type FaceUv = { uv?: number[]; uv_size?: number[] };
export type Cube = { origin?: number[]; size?: number[]; uv?: number[] | Record<string, FaceUv>; inflate?: number; mirror?: boolean; pivot?: number[]; rotation?: number[] };
export type Bone = { name?: string; parent?: string; pivot?: number[]; rotation?: number[]; mirror?: boolean; cubes?: Cube[] };

export type ParsedGeometry = { textureWidth: number; textureHeight: number; bones: Bone[] };

/** The most cubes Flint draws for one cosmetic (the Store's limit). */
export const MAX_CUBES = 160;

export const vec = (v: unknown, fallback: Vec3 = [0, 0, 0]): Vec3 =>
  Array.isArray(v) && v.length >= 3 && v.slice(0, 3).every((n) => typeof n === "number" && Number.isFinite(n)) ? [v[0], v[1], v[2]] : fallback;

/** The first geometry of a Bedrock geometry file, or null when it isn't one. */
export function parseGeometry(text: string): ParsedGeometry | null {
  let json: unknown;
  try {
    json = JSON.parse(text);
  } catch {
    return null;
  }
  const list = (json as Record<string, unknown>)?.["minecraft:geometry"];
  const geometry = Array.isArray(list) ? (list[0] as Record<string, unknown>) : null;
  if (!geometry || typeof geometry !== "object") return null;
  const description = (geometry.description ?? {}) as Record<string, unknown>;
  const size = (n: unknown) => (typeof n === "number" && n > 0 && n <= 4096 ? n : 64);
  const bones = Array.isArray(geometry.bones) ? (geometry.bones as Bone[]).filter((b) => b && typeof b === "object") : [];
  return { textureWidth: size(description.texture_width), textureHeight: size(description.texture_height), bones };
}
