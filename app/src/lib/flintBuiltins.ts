/**
 * What Flint already does itself, so Flint AI doesn't recommend a mod that only repeats it (a second
 * zoom, a second minimap, another keystrokes HUD). Each entry is one of Flint's own mods, as named
 * in its in-game menu (Right Shift), on every Minecraft version Flint runs, except those marked
 * `legacy: false`: 1.8.9's runtime (game-runtime/legacy189) has no Minimap, World Map, Freelook and so on.
 *
 * - `wish`: how a request or a search phrase asks for it ("a zoom key", "keystrokes", "minimap").
 * - `title`: how a Modrinth project's name says it does the same thing.
 * - `slugs`: well-known Modrinth projects that do the same thing.
 *
 * A project the player names in their own words is never held back: they asked for that mod.
 * Pure data and matching, no Tauri or API imports.
 */

export type Builtin = { id: string; name: string; wish: RegExp; title: RegExp; slugs: string[]; legacy?: false };

export const BUILTINS: Builtin[] = [
  { id: "zoom", name: "Zoom", wish: /\bzoom(ing|s)?\b/i, title: /\bzoom/i, slugs: ["zoomify", "ok-zoomer", "logical-zoom", "wi-zoom"] },
  { id: "minimap", name: "Minimap", wish: /\bmini ?-?maps?\b|\bradar\b/i, title: /\bmini ?-?map\b/i, slugs: ["xaeros-minimap", "journeymap", "voxelmap-updated", "voxelmap"], legacy: false },
  { id: "world_map", name: "World Map", wish: /\bworld ?maps?\b|\bfull ?screen maps?\b/i, title: /\bworld ?map\b/i, slugs: ["xaeros-world-map"], legacy: false },
  { id: "freelook", name: "Freelook", wish: /\bfree ?look\b|\bperspective (mod|key)\b|\bsnap ?look\b|\blook (around|behind)\b/i, title: /\bfree ?look\b|\bperspective\b|\bsnap ?look\b/i, slugs: ["freelook", "perspective-mod-redux", "behindyou"], legacy: false },
  { id: "toggle_sneak_sprint", name: "Toggle Sneak/Sprint", wish: /\btoggle ?(sprint|sneak)\b|\bauto ?sprint\b/i, title: /\btoggle ?(sprint|sneak)\b|\b(auto|always) ?sprint\b/i, slugs: [] },
  { id: "keystrokes", name: "Keystrokes", wish: /\bkey ?strokes?\b|\bmouse ?strokes?\b/i, title: /\bkey ?strokes?\b/i, slugs: [] },
  { id: "cps", name: "CPS", wish: /\bcps\b|\bclicks? per second\b/i, title: /\bcps\b/i, slugs: [] },
  { id: "fps", name: "FPS", wish: /\bfps (counter|display|hud|meter)\b|\b(show|see) (my )?fps\b/i, title: /\bfps (counter|display|hud)\b/i, slugs: [] },
  { id: "armor", name: "Armor", wish: /\barmou?r ?(hud|status|durability|display|bar)\b/i, title: /\barmou?r ?(hud|status|display)\b/i, slugs: ["armor-hud"] },
  { id: "effects", name: "Effects", wish: /\b(status|potion) ?effects? ?(hud|bars?|timers?|display)?\b|\bpotion timers?\b|\beffect (bars?|timers?)\b/i, title: /\bstatus effects?\b|\bpotion (hud|timers?)\b|\beffect bars?\b/i, slugs: ["status-effect-bars"] },
  { id: "coordinates", name: "Coordinates", wish: /\bcoordinates?\b|\bcoords\b/i, title: /\bcoordinates\b/i, slugs: [] },
  { id: "crosshair", name: "Crosshair", wish: /\bcross ?hairs?\b/i, title: /\bcross ?hairs?\b/i, slugs: ["dynamic-crosshair"] },
  { id: "hitbox", name: "Hitbox", wish: /\bhit ?box(es)?\b/i, title: /\bhit ?box(es)?\b/i, slugs: ["hitbox"] },
  { id: "hit_color", name: "Hit Color", wish: /\bhit ?colou?r\b|\bdamage ?tint\b/i, title: /\bhit ?colou?r\b|\bdamage ?tint\b/i, slugs: ["damagetint"] },
  { id: "animations", name: "Animations", wish: /\b(old|1\.7|legacy) animations?\b/i, title: /\b(old|1\.7|legacy) animations?\b/i, slugs: ["animations"], legacy: false },
  { id: "motion_blur", name: "Motion Blur", wish: /\bmotion ?blur\b/i, title: /\bmotion ?blur\b/i, slugs: ["motion-blur"] },
  { id: "saturation", name: "Saturation", wish: /\bsaturation\b|\bhunger (hud|info|bar)\b/i, title: /\bsaturation\b/i, slugs: ["appleskin"] },
  { id: "shulker_preview", name: "Shulker Preview", wish: /\bshulker( box)? ?(preview|tooltips?|contents)\b/i, title: /\bshulker( ?box)? ?(preview|tooltip)/i, slugs: ["shulkerboxtooltip"], legacy: false },
  { id: "3d_skins", name: "3D Skins", wish: /\b3d skins?( layers?)?\b/i, title: /\b3d skin/i, slugs: ["3dskinlayers"] },
  { id: "wavy_capes", name: "Wavy Capes", wish: /\bwav(e|ey|y) capes?\b|\bcape physics\b/i, title: /\bwav(e|ey|y) capes?\b/i, slugs: ["wavey-capes"] },
  { id: "custom_f3", name: "Custom F3", wish: /\b(better|custom) f3\b|\bdebug screen\b/i, title: /\bf3\b/i, slugs: ["betterf3"], legacy: false },
  { id: "chunk_borders", name: "Chunk Borders", wish: /\bchunk ?borders?\b/i, title: /\bchunk ?borders?\b/i, slugs: [] },
  { id: "item_physics", name: "Item Physics", wish: /\bitem physics\b/i, title: /\bitem physics?\b/i, slugs: ["item-physic"], legacy: false },
  { id: "sound_physics", name: "Sound Physics", wish: /\bsound physics\b/i, title: /\bsound physics\b/i, slugs: ["sound-physics-remastered"], legacy: false },
  { id: "no_chat_reports", name: "No Chat Reports", wish: /\bchat reports?\b/i, title: /\bchat reports?\b/i, slugs: ["no-chat-reports"], legacy: false },
  { id: "keybind_search", name: "Keybind Search", wish: /\b(search|find) (my )?key ?binds?\b|\bkey ?bind search\b/i, title: /\bkey ?bind(ing)?s? search\b|\bcontrolling\b/i, slugs: ["controlling"], legacy: false },
  { id: "reconnect", name: "Reconnect", wish: /\bauto ?-?reconnect\b/i, title: /\bauto ?-?reconnect\b/i, slugs: ["autoreconnect"] },
  { id: "time_changer", name: "Time Changer", wish: /\btime changer\b|\bchange the time\b/i, title: /\btime changer\b/i, slugs: [] },
  { id: "weather_changer", name: "Weather Changer", wish: /\bweather changer\b/i, title: /\bweather changer\b/i, slugs: [] },
  { id: "reach_display", name: "Reach Display", wish: /\breach (display|indicator|hud)\b/i, title: /\breach (display|indicator)\b/i, slugs: [] },
  { id: "clumps", name: "Clumps", wish: /\bxp clumps?\b|\bclump(s|ing)? xp\b/i, title: /\bclumps\b/i, slugs: ["clumps"], legacy: false },
];

const BY_SLUG = new Map(BUILTINS.flatMap((b) => b.slugs.map((s): [string, Builtin] => [s, b])));

/** Whether Flint's runtime has this mod on `gameVersion` (unknown version: the modern runtime's list). */
export const builtinOn = (b: Builtin, gameVersion?: string) => gameVersion !== "1.8.9" || b.legacy !== false;

/** Flint's own mod a request or search phrase asks for, if any ("toggle sprint" → Toggle Sneak/Sprint). */
export function builtinWish(text: string, gameVersion?: string): Builtin | null {
  return BUILTINS.find((b) => builtinOn(b, gameVersion) && b.wish.test(text)) ?? null;
}

/** Every one of Flint's own mods a request asks for, in the order of the list. */
export function builtinWishes(text: string, gameVersion?: string): Builtin[] {
  return BUILTINS.filter((b) => builtinOn(b, gameVersion) && b.wish.test(text));
}

/** Flint's own mod that a well-known Modrinth project repeats, by its slug. */
export function builtinForSlug(slug: string, gameVersion?: string): Builtin | null {
  const b = BY_SLUG.get(slug.toLowerCase()) ?? null;
  return b && builtinOn(b, gameVersion) ? b : null;
}

/**
 * Flint's own mod that a found project repeats: by its slug, or by its name saying it does the
 * same thing ("Zoomify", "Better Toggle Sprint", "Keystrokes HUD"). Only the name is read, never
 * the summary, where words like "zoom" or "sprint" can be incidental.
 */
export function builtinForProject(project: { slug: string; title: string }, gameVersion?: string): Builtin | null {
  return builtinForSlug(project.slug, gameVersion) ?? BUILTINS.find((b) => builtinOn(b, gameVersion) && b.title.test(project.title)) ?? null;
}

/** Whether the player named this project in their own words ("install zoomify", "Xaero's minimap"). */
export function namedInPrompt(prompt: string, project: { slug: string; title?: string }): boolean {
  const words = prompt.toLowerCase().replace(/['’]/g, "");
  const slug = project.slug.toLowerCase();
  if (new RegExp(`\\b${slug.replace(/[^a-z0-9]+/g, "[^a-z0-9]*")}\\b`).test(words)) return true;
  // The distinctive first word of the name ("xaeros" of Xaero's Minimap, "journeymap"), when it isn't the feature itself.
  const first = (project.title ?? slug).toLowerCase().replace(/['’]/g, "").split(/[^a-z0-9]+/).find((w) => w.length >= 4);
  return !!first && !BUILTINS.some((b) => b.wish.test(first)) && new RegExp(`\\b${first}\\b`).test(words);
}
