/**
 * A 3D cosmetic's own Bedrock animation (Blockbench "Bedrock Entity" `animations`, format 1.8.0): its first looping
 * animation's keyframes, for a pet's idle on the wardrobe preview (owner round 8: the pet plays its own idle animation in
 * place). Numbers only: a keyframe written as a Molang expression is skipped, so an animation the launcher can't read
 * simply holds its rest pose. Linear between keyframes ("catmullrom" is read as linear), looped on the wall clock.
 * Pure, for the tests.
 */

export type Vec3 = [number, number, number];
type Track = { times: number[]; values: Vec3[] };
export type BoneTracks = { rotation?: Track; position?: Track; scale?: Track };
export type BedrockAnimation = { length: number; loop: boolean; bones: Map<string, BoneTracks> };
/** A bone's pose at a moment: rotation in degrees, position in pixels, scale (absent: rest). */
export type BonePose = { rotation?: Vec3; position?: Vec3; scale?: Vec3 };

const MAX_KEYS = 2000;

function vec(v: unknown): Vec3 | null {
  if (typeof v === "number" && Number.isFinite(v)) return [v, v, v];
  if (Array.isArray(v) && v.length >= 3 && v.slice(0, 3).every((n) => typeof n === "number" && Number.isFinite(n))) return [v[0], v[1], v[2]];
  if (v && typeof v === "object" && !Array.isArray(v)) {
    const k = v as Record<string, unknown>;
    return vec(k.post ?? k.pre ?? k.vector);
  }
  return null;
}

function track(raw: unknown): Track | undefined {
  const still = vec(raw);
  if (still && (Array.isArray(raw) || typeof raw === "number")) return { times: [0], values: [still] };
  if (!raw || typeof raw !== "object") return undefined;
  const keys = Object.entries(raw as Record<string, unknown>)
    .map(([t, v]) => [Number(t), vec(v)] as const)
    .filter((k): k is readonly [number, Vec3] => Number.isFinite(k[0]) && k[0] >= 0 && !!k[1])
    .sort((a, b) => a[0] - b[0])
    .slice(0, MAX_KEYS);
  return keys.length ? { times: keys.map((k) => k[0]), values: keys.map((k) => k[1]) } : undefined;
}

/** The file's idle animation (one named "idle"; else the first that moves), or null when there is none Flint can read. */
export function parseAnimation(text: string): BedrockAnimation | null {
  let json: unknown;
  try {
    json = JSON.parse(text);
  } catch {
    return null;
  }
  const all = (json as Record<string, unknown>)?.animations;
  if (!all || typeof all !== "object") return null;
  const entries = Object.entries(all as Record<string, Record<string, unknown>>).filter(([, a]) => a && typeof a === "object");
  const read = (anim: Record<string, unknown>) => (anim.bones && typeof anim.bones === "object" ? clip(anim) : null);
  const idle = entries.find(([name]) => /(^|[._])idle($|[._])/i.test(name));
  if (idle) return read(idle[1]);
  for (const [, anim] of entries) {
    const c = read(anim);
    if (c) return c;
  }
  return null;
}

function clip(anim: Record<string, unknown>): BedrockAnimation | null {
  const bones = new Map<string, BoneTracks>();
  let last = 0;
  for (const [name, channels] of Object.entries(anim.bones as Record<string, Record<string, unknown>>)) {
    if (!channels || typeof channels !== "object") continue;
    const t: BoneTracks = { rotation: track(channels.rotation), position: track(channels.position), scale: track(channels.scale) };
    for (const c of [t.rotation, t.position, t.scale]) if (c) last = Math.max(last, c.times[c.times.length - 1]);
    if (t.rotation || t.position || t.scale) bones.set(name, t);
  }
  if (!bones.size) return null;
  const length = typeof anim.animation_length === "number" && anim.animation_length > 0 ? anim.animation_length : last;
  return { length: Math.max(0.05, Math.min(600, length)), loop: anim.loop === true, bones };
}

function sample(t: Track, s: number): Vec3 {
  const { times, values } = t;
  if (s <= times[0]) return values[0];
  const n = times.length - 1;
  if (s >= times[n]) return values[n];
  let lo = 0;
  let hi = n;
  while (hi - lo > 1) {
    const mid = (lo + hi) >>> 1;
    if (times[mid] <= s) lo = mid;
    else hi = mid;
  }
  const k = (s - times[lo]) / (times[hi] - times[lo] || 1);
  const a = values[lo];
  const b = values[hi];
  return [a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k];
}

/** Every animated bone's pose `ms` into the animation (looped, or held at its end). */
export function poseAt(anim: BedrockAnimation, ms: number): Map<string, BonePose> {
  const len = anim.length * 1000;
  const s = (anim.loop ? ((ms % len) + len) % len : Math.min(ms, len)) / 1000;
  const out = new Map<string, BonePose>();
  for (const [name, t] of anim.bones) out.set(name, { rotation: t.rotation && sample(t.rotation, s), position: t.position && sample(t.position, s), scale: t.scale && sample(t.scale, s) });
  return out;
}
