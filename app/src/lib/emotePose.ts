/**
 * An emote on the launcher's preview player, posed exactly as the game poses it (game-runtime `EmotePose.java` and
 * `CosmeticAnimation.java`, ported): the emote's Bedrock animation (bones `head`, `body`, `right_arm`, `left_arm`,
 * `right_leg`, `left_leg`, Blockbench's `rightArm` spellings too) is sampled at a time, then laid over the player's pose. A
 * part the emote animates takes the emote's rotation (and its position offset, on top of where the part stands); the head
 * and arms are the body's children (Bedrock's rule), so they take its whole transform: its turn about its pivot and its
 * position offset; the legs don't follow. It blends in over its first 0.15 s and a one-shot out over its last, the
 * rotation taking the shortest way (never a backwards whirl from a spin's raw angle).
 *
 * Model space is the game's (Java model space: y down, front -z): rotations keep Bedrock's numbers, positions are
 * `(x, -y, z)` pixels. Keyframes: numbers, `[x, y, z]`, `{pre, post, lerp_mode}` with `linear`, `catmullrom` or `step`
 * (a Molang keyframe reads as 0). Allocation-free after parsing (the preview samples it every frame). Pure, for the tests.
 */

export const HEAD = 0;
export const BODY = 1;
export const RIGHT_ARM = 2;
export const LEFT_ARM = 3;
export const RIGHT_LEG = 4;
export const LEFT_LEG = 5;
export const PARTS = 6;
/** Numbers per part in a pose: x, y, z (pixels), x, y, z rotation (radians). */
export const STRIDE = 6;
/** An emote blends in, and out, over this long (seconds). */
export const BLEND_SECONDS = 0.15;
/** Each part's pivot in Minecraft's player model (Java model space, pixels), where the pose starts from. */
export const MODEL_PIVOTS: readonly (readonly [number, number, number])[] = [
  [0, 0, 0],
  [0, 0, 0],
  [-5, 2, 0],
  [5, 2, 0],
  [-1.9, 12, 0],
  [1.9, 12, 0],
];

const LINEAR = 0;
const CATMULLROM = 1;
const STEP = 2;

/** A channel's keyframes: times (s), pre and post values (3 a key), and each key's lerp mode. */
export type Channel = { times: Float64Array; pre: Float64Array; post: Float64Array; lerp: Uint8Array };
export type EmoteTrack = { part: number; rotation: Channel | null; position: Channel | null };
export type EmoteLoop = "once" | "loop" | "hold";
export type EmoteClip = { name: string; length: number; loop: EmoteLoop; tracks: EmoteTrack[] };

/** A track's part by its bone name, or -1. */
export function partOf(bone: string): number {
  switch (bone.toLowerCase().replace(/_/g, "")) {
    case "head":
      return HEAD;
    case "body":
      return BODY;
    case "rightarm":
      return RIGHT_ARM;
    case "leftarm":
      return LEFT_ARM;
    case "rightleg":
      return RIGHT_LEG;
    case "leftleg":
      return LEFT_LEG;
    default:
      return -1;
  }
}

const MAX_KEYS = 4000;

function num(v: unknown): number {
  if (typeof v === "number" && Number.isFinite(v)) return v;
  if (typeof v === "string") {
    const n = Number(v.trim());
    return Number.isFinite(n) ? n : 0;
  }
  return 0;
}

function triple(v: unknown): [number, number, number] | null {
  if (typeof v === "number" || typeof v === "string") {
    const n = num(v);
    return [n, n, n];
  }
  if (Array.isArray(v) && v.length >= 3) return [num(v[0]), num(v[1]), num(v[2])];
  return null;
}

function channel(raw: unknown): Channel | null {
  const still = triple(raw);
  const keys: { t: number; pre: [number, number, number]; post: [number, number, number]; lerp: number }[] = [];
  if (still) keys.push({ t: 0, pre: still, post: still, lerp: LINEAR });
  else if (raw && typeof raw === "object") {
    for (const [time, v] of Object.entries(raw as Record<string, unknown>)) {
      const t = Number(time);
      if (!Number.isFinite(t) || t < 0) continue;
      const direct = triple(v);
      if (direct) {
        keys.push({ t, pre: direct, post: direct, lerp: LINEAR });
        continue;
      }
      if (!v || typeof v !== "object") continue;
      const k = v as Record<string, unknown>;
      const post = triple(k.post) ?? triple(k.pre) ?? triple(k.vector);
      if (!post) continue;
      const pre = triple(k.pre) ?? post;
      const lerp = k.lerp_mode === "catmullrom" ? CATMULLROM : k.lerp_mode === "step" ? STEP : LINEAR;
      keys.push({ t, pre, post, lerp });
    }
  }
  if (!keys.length) return null;
  keys.sort((a, b) => a.t - b.t);
  keys.length = Math.min(keys.length, MAX_KEYS);
  const n = keys.length;
  const c: Channel = { times: new Float64Array(n), pre: new Float64Array(n * 3), post: new Float64Array(n * 3), lerp: new Uint8Array(n) };
  keys.forEach((k, i) => {
    c.times[i] = k.t;
    c.pre.set(k.pre, i * 3);
    c.post.set(k.post, i * 3);
    c.lerp[i] = k.lerp;
  });
  return c;
}

function catmullRom(p0: number, p1: number, p2: number, p3: number, t: number): number {
  const t2 = t * t;
  const t3 = t2 * t;
  return 0.5 * (2 * p1 + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 + (-p0 + 3 * p1 - 3 * p2 + p3) * t3);
}

/** Writes the channel's value at `t` (seconds into the clip) to `out[0..2]` (CosmeticAnimation.Channel.sample). */
export function sampleChannel(c: Channel, t: number, out: Float64Array): void {
  const { times, pre, post, lerp } = c;
  const n = times.length;
  if (n === 1 || t <= times[0]) {
    const v = n === 1 ? post : pre;
    out[0] = v[0];
    out[1] = v[1];
    out[2] = v[2];
    return;
  }
  if (t >= times[n - 1]) {
    out[0] = post[(n - 1) * 3];
    out[1] = post[(n - 1) * 3 + 1];
    out[2] = post[(n - 1) * 3 + 2];
    return;
  }
  // Binary search for the key at or before t (the game walks; the result is the same).
  let lo = 0;
  let hi = n - 1;
  while (hi - lo > 1) {
    const mid = (lo + hi) >>> 1;
    if (times[mid] <= t) lo = mid;
    else hi = mid;
  }
  const k = lo;
  const span = times[k + 1] - times[k];
  const p = span <= 0 ? 1 : (t - times[k]) / span;
  if (lerp[k] === STEP) {
    out[0] = post[k * 3];
    out[1] = post[k * 3 + 1];
    out[2] = post[k * 3 + 2];
    return;
  }
  const smooth = lerp[k] === CATMULLROM || lerp[k + 1] === CATMULLROM;
  for (let i = 0; i < 3; i++) {
    const a = post[k * 3 + i];
    const b = pre[(k + 1) * 3 + i];
    if (smooth) {
      const before = k > 0 ? post[(k - 1) * 3 + i] : a;
      const after = k + 2 < n ? pre[(k + 2) * 3 + i] : b;
      out[i] = catmullRom(before, a, b, after, p);
    } else out[i] = a + (b - a) * p;
  }
}

/**
 * The emote in an `animation.json` (Bedrock "animations"), as the game picks it: the first animation that moves one of
 * the player's parts. Null when there is none.
 */
export function parseEmote(text: string): EmoteClip | null {
  let json: unknown;
  try {
    json = JSON.parse(text);
  } catch {
    return null;
  }
  const all = (json as Record<string, unknown> | null)?.animations;
  if (!all || typeof all !== "object") return null;
  for (const [name, raw] of Object.entries(all as Record<string, unknown>)) {
    if (!raw || typeof raw !== "object") continue;
    const anim = raw as Record<string, unknown>;
    if (!anim.bones || typeof anim.bones !== "object") continue;
    const tracks: EmoteTrack[] = [];
    let last = 0;
    for (const [bone, ch] of Object.entries(anim.bones as Record<string, unknown>)) {
      const part = partOf(bone);
      if (part < 0 || !ch || typeof ch !== "object") continue;
      const c = ch as Record<string, unknown>;
      const rotation = channel(c.rotation);
      const position = channel(c.position);
      if (!rotation && !position) continue;
      for (const x of [rotation, position]) if (x) last = Math.max(last, x.times[x.times.length - 1]);
      tracks.push({ part, rotation, position });
    }
    if (!tracks.length) continue;
    const length = typeof anim.animation_length === "number" && anim.animation_length > 0 ? anim.animation_length : last;
    const loop: EmoteLoop = anim.loop === true ? "loop" : anim.loop === "hold_on_last_frame" ? "hold" : "once";
    return { name, length: Math.min(600, length), loop, tracks };
  }
  return null;
}

/** Seconds into the clip after `seconds` of playing (CosmeticAnimation.Clip.time). */
export function clipTime(clip: EmoteClip, seconds: number): number {
  if (clip.length <= 0) return 0;
  if (clip.loop === "loop") {
    const t = seconds % clip.length;
    return t < 0 ? t + clip.length : t;
  }
  return Math.max(0, Math.min(seconds, clip.length));
}

/** The blend weight `seconds` into `clip`: up over the first {@link BLEND_SECONDS}, down over the last (one-shot). */
export function emoteWeight(clip: EmoteClip, seconds: number): number {
  let w = Math.min(1, seconds / BLEND_SECONDS);
  if (clip.loop === "once" && clip.length > 0) w = Math.min(w, (clip.length - seconds) / BLEND_SECONDS);
  return Math.max(0, Math.min(1, w));
}

const TAU = Math.PI * 2;
/** `a` turned into -π..π: the shortest way to an angle, whatever turns its raw number holds. */
export function wrapAngle(a: number): number {
  const r = (((a + Math.PI) % TAU) + TAU) % TAU;
  return r - Math.PI;
}

/** Rz·Ry·Rx into `out[at..at+8]`, column-major (Mat.rotationZYX). */
function rotationZYX(z: number, y: number, x: number, out: Float64Array) {
  const cz = Math.cos(z);
  const sz = Math.sin(z);
  const cy = Math.cos(y);
  const sy = Math.sin(y);
  const cx = Math.cos(x);
  const sx = Math.sin(x);
  out[0] = cz * cy;
  out[1] = sz * cy;
  out[2] = -sy;
  out[3] = cz * sy * sx - sz * cx;
  out[4] = sz * sy * sx + cz * cx;
  out[5] = cy * sx;
  out[6] = cz * sy * cx + sz * sx;
  out[7] = sz * sy * cx - cz * sx;
  out[8] = cy * cx;
}

/** `out = a · b` for affine transforms (12 numbers: a column-major 3×3, then the translation); `out` overlaps neither. */
function mul(a: Float64Array, b: Float64Array, out: Float64Array) {
  for (let c = 0; c < 3; c++) {
    const b0 = b[c * 3];
    const b1 = b[c * 3 + 1];
    const b2 = b[c * 3 + 2];
    out[c * 3] = a[0] * b0 + a[3] * b1 + a[6] * b2;
    out[c * 3 + 1] = a[1] * b0 + a[4] * b1 + a[7] * b2;
    out[c * 3 + 2] = a[2] * b0 + a[5] * b1 + a[8] * b2;
  }
  const tx = b[9];
  const ty = b[10];
  const tz = b[11];
  out[9] = a[0] * tx + a[3] * ty + a[6] * tz + a[9];
  out[10] = a[1] * tx + a[4] * ty + a[7] * tz + a[10];
  out[11] = a[2] * tx + a[5] * ty + a[8] * tz + a[11];
}

const FOLLOW_BODY = [HEAD, RIGHT_ARM, LEFT_ARM];

/** The emote's pose (EmotePose.java): {@link sample} at a time, then {@link apply} over a pose. Allocation-free. */
export class EmotePose {
  /** Each part's rotation (radians, x y z) while it {@link moves}. */
  readonly rotation = new Float64Array(PARTS * 3);
  /** Each part's position offset (model pixels). */
  readonly offset = new Float64Array(PARTS * 3);
  private readonly sampled = new Float64Array(3);
  private readonly body = new Float64Array(12);
  private readonly child = new Float64Array(12);
  private readonly out = new Float64Array(12);
  private moved = 0;

  /** The pose `seconds` into `clip`. */
  sample(clip: EmoteClip, seconds: number): void {
    this.moved = 0;
    this.rotation.fill(0);
    this.offset.fill(0);
    const t = clipTime(clip, seconds);
    const s = this.sampled;
    for (const track of clip.tracks) {
      const p = track.part;
      if (track.rotation) {
        sampleChannel(track.rotation, t, s);
        this.rotation[p * 3] = (s[0] * Math.PI) / 180;
        this.rotation[p * 3 + 1] = (s[1] * Math.PI) / 180;
        this.rotation[p * 3 + 2] = (s[2] * Math.PI) / 180;
        this.moved |= 1 << p;
      }
      if (track.position) {
        sampleChannel(track.position, t, s);
        this.offset[p * 3] = s[0];
        this.offset[p * 3 + 1] = -s[1];
        this.offset[p * 3 + 2] = s[2];
        this.moved |= 1 << p;
      }
    }
  }

  /** Whether the last {@link sample} animates `part`. */
  moves(part: number): boolean {
    return (this.moved & (1 << part)) !== 0;
  }

  /**
   * Lays the emote over `parts` ({@link STRIDE} numbers a part, in {@link HEAD}… order: the pose the player has), `weight`
   * of the way from that pose to the emote's (0..1), writing the result back.
   */
  apply(parts: Float64Array, weight = 1): void {
    const w = Math.max(0, Math.min(1, weight));
    if (this.moved === 0 || w === 0) return;
    const { rotation, offset } = this;
    // The body's own pivot, before the emote moves it: the head and arms hang from here.
    const b = BODY * STRIDE;
    const px = parts[b];
    const py = parts[b + 1];
    const pz = parts[b + 2];
    for (let p = 0; p < PARTS; p++) {
      if (!this.moves(p)) continue;
      const o = p * STRIDE;
      parts[o] += offset[p * 3] * w;
      parts[o + 1] += offset[p * 3 + 1] * w;
      parts[o + 2] += offset[p * 3 + 2] * w;
      // The shortest way between the two angles: a spin stopped at 540° blends back half a turn, not one and a half.
      parts[o + 3] += wrapAngle(rotation[p * 3] - parts[o + 3]) * w;
      parts[o + 4] += wrapAngle(rotation[p * 3 + 1] - parts[o + 4]) * w;
      parts[o + 5] += wrapAngle(rotation[p * 3 + 2] - parts[o + 5]) * w;
    }
    if (!this.moves(BODY)) return;
    // Bedrock's rule: the head and arms are the body's children, so they take its whole transform, its turn about its
    // pivot and its position offset (as the game, Admin, Store and Creator all do).
    const { body, child, out } = this;
    rotationZYX(parts[b + 5], parts[b + 4], parts[b + 3], body);
    body[9] = parts[b];
    body[10] = parts[b + 1];
    body[11] = parts[b + 2];
    for (const p of FOLLOW_BODY) {
      const o = p * STRIDE;
      rotationZYX(parts[o + 5], parts[o + 4], parts[o + 3], child);
      child[9] = parts[o] - px;
      child[10] = parts[o + 1] - py;
      child[11] = parts[o + 2] - pz;
      mul(body, child, out);
      parts[o] = out[9];
      parts[o + 1] = out[10];
      parts[o + 2] = out[11];
      // Back to Minecraft's angles (Rz·Ry·Rx).
      const sy = Math.max(-1, Math.min(1, -out[2]));
      parts[o + 4] = Math.asin(sy);
      parts[o + 3] = Math.atan2(out[5], out[8]);
      parts[o + 5] = Math.atan2(out[1], out[0]);
    }
  }
}

/** Fills `parts` with Minecraft's standing pose: each part at its pivot, unturned. */
export function restPose(parts: Float64Array): void {
  for (let p = 0; p < PARTS; p++) {
    const o = p * STRIDE;
    parts[o] = MODEL_PIVOTS[p][0];
    parts[o + 1] = MODEL_PIVOTS[p][1];
    parts[o + 2] = MODEL_PIVOTS[p][2];
    parts[o + 3] = 0;
    parts[o + 4] = 0;
    parts[o + 5] = 0;
  }
}

/** How long the preview waits after a one-shot ends before playing it again (ms). */
export const REPLAY_REST_MS = 900;

/**
 * The preview's clock for an emote shown on a loop: the seconds into the emote `elapsedMs` after it was first shown (a
 * looping emote just loops; a one-shot plays, rests {@link REPLAY_REST_MS}, and plays again), or -1 while it rests.
 */
export function previewSeconds(clip: EmoteClip, elapsedMs: number): number {
  const ms = Math.max(0, elapsedMs);
  if (clip.loop === "loop") return ms / 1000;
  const cycle = clip.length * 1000 + REPLAY_REST_MS;
  const t = ms % cycle;
  return t <= clip.length * 1000 ? t / 1000 : -1;
}
