// 1.0.9 mod consolidation, step 2: the grid's ~40 cards (mod-consolidation.md sections 1, 3 and 4). Rewrites only the
// "categories" array and the grid entries of the "mods" array of catalog.json (entries with "members"; every module's own
// card entry stays as it is, since a group card's sections are made of them). Keeps the file's tab formatting. Re-runnable:
// the grid entries are replaced, in this order, each time.
//
// A grid entry: key, name, description, tagline (the tile's line, <= 26 characters), icon, categories (the chips), members
// (module ids, in order; one member = a single card), and for View Model: titles (a member's section title), expand (a member
// whose card sections each become a section) and links (a section with one shortcut row to another card).
//
//   node tools/catalog_groups/consolidate.mjs
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const file = path.join(here, '..', '..', 'src', 'client', 'resources', 'assets', 'flintclient', 'rshift', 'catalog.json');
const catalog = JSON.parse(fs.readFileSync(file, 'utf8'));

const card = (key, name, icon, categories, members, tagline, description, more = {}) =>
	({ key, name, description, tagline, icon, categories, members, ...more });

const grid = [
	// HUD (11)
	card('stats', 'Stats', 'GAUGE', ['HUD'], ['fps', 'ping', 'tps', 'memory_usage', 'chunk_counter', 'entity_counter', 'battery'],
		'FPS, ping, TPS and memory', 'The numbers about your game: frame rate, latency, server speed, memory and more'),
	card('position', 'Position', 'PIN', ['HUD'], ['coordinates', 'direction', 'momentum', 'view_angles', 'height_limit', 'block_above', 'weather_display'],
		'Coordinates, speed, facing', 'Where you are and where you\'re going'),
	card('clocktimers', 'Clock & Timers', 'CLOCK', ['HUD'], ['clock', 'analog_clock', 'day_counter', 'playtime', 'stopwatch'],
		'Time, playtime, stopwatch', 'The time, the day, how long you\'ve played and a stopwatch'),
	card('textinfo', 'Text & Info', 'TITLE_T', ['HUD'], ['server_address', 'pack_display', 'block_indicator', 'custom_text', 'hud_shape'],
		'Server, packs, custom text', 'Small text boxes: the server, your packs, the block you look at, your own text'),
	card('playermodel', 'Player Model', 'PLAYER', ['HUD'], ['player_model', 'player_head'],
		'Your player on the HUD', 'Show your own player, or just its head, on the HUD'),
	card('minecrafthud', 'Minecraft HUD', 'HOTBAR', ['HUD'], ['hotbar', 'hearts', 'saturation', 'boss_bar', 'scoreboard', 'tab_editor', 'titles', 'autohide_hud'],
		'Hotbar, hearts, scoreboard', 'Everything that changes Minecraft\'s own HUD'),
	card('armor', 'Armor', 'CHESTPLATE', ['HUD'], ['armor', 'armor_bar'],
		'Armor status and armor bar', 'Your armor, its durability, and the armor bar\'s colours'),
	card('itemseffects', 'Items & Effects', 'FLASK', ['HUD'], ['effects', 'potion_counter', 'cooldowns', 'item_counter', 'item_info'],
		'Potions, cooldowns, items', 'Your effects, potions, cooldowns and the items you carry'),
	card('inputdisplay', 'Input Display', 'KEYSTROKES', ['HUD'], ['keystrokes', 'cps', 'mousestrokes'],
		'Keystrokes, CPS, mouse', 'Your keys, clicks per second and mouse movement on the HUD'),
	card('combatstats', 'Combat Stats', 'REACH', ['HUD'], ['reach_display', 'combo_counter', 'jump_reset', 'damage_indicator'],
		'Reach, combos, jump resets', 'How your fights go: reach, combos, jump resets and your target\'s health'),
	card('musicplayergroup', 'Music Player', 'MUSIC', ['New', 'HUD'], ['music_player', 'lyrics', 'winter_music'],
		'Now playing and lyrics', 'Your music on the HUD, with its controls and lyrics'),
	// PvP (9; Zoom also in Camera)
	card('viewmodel', 'View Model', 'SWORD', ['New', 'PvP'], ['view_model', 'animations', 'shield_status', 'overlay'],
		'Hands, swing, fire, shield', 'Your hands and items, swing animations, shield, fire and screen overlays', {
			titles: {
				view_model: 'Hand & Items',
				animations: 'Swing & Animations',
				shield_status: 'Shield',
				'overlay/Fire': 'Fire',
				'overlay/Overlays': 'Screen Overlays',
			},
			expand: ['overlay'],
			links: [{ title: 'Totem', label: 'Totem pop and in-hand size', bind: 'link/totem' }],
		}),
	card('crosshairgroup', 'Crosshair', 'CROSSHAIR', ['PvP'], ['crosshair', 'attack_indicator'],
		'Shape, colour, cooldown', 'Your crosshair\'s shape, size and colour, and the attack cooldown'),
	card('hitfeedback', 'Hit Feedback', 'HIT_MARKER', ['PvP'], ['hit_color', 'damage_tint', 'kill_sounds'],
		'Hit colours, tint, sounds', 'See and hear your hits land'),
	card('hitbox', 'Hitbox', 'CUBE', ['PvP'], ['hitbox'], 'Entity hitboxes', ''),
	card('nametagsgroup', 'Nametags', 'TAG', ['PvP'], ['nametags', 'health_indicators', 'tier_tagger'],
		'Names, health and tiers', 'How nametags look, players\' health and their PvP tiers'),
	card('teamtracker', 'Team Tracker', 'USERS', ['PvP'], ['team_tracker'], 'Where your teammates are', ''),
	card('totem', 'Totem', 'SHIELD_STAR', ['PvP'], ['totem'], 'Pops, counter, animation', ''),
	card('togglesprint', 'Toggle Sprint', 'RUNNER', ['PvP'], ['toggle_sneak_sprint'], 'Sprint and sneak toggles', ''),
	card('zoom', 'Zoom', 'ZOOM_IN', ['PvP', 'Camera'], ['zoom'], 'Hold a key to zoom', ''),
	// Camera (2 with Zoom)
	card('cameragroup', 'Camera', 'CAMERA', ['Camera'], ['freelook', 'snaplook', 'auto_perspective', 'camera', 'hurt_cam', 'fov_changer'],
		'Freelook, FOV, hurt cam', 'Freelook, quick views, the third-person camera, field of view and hurt camera'),
	// Visual (9)
	card('lighting', 'Lighting', 'BULB', ['Visual'], ['lighting'], 'Brightness and fullbright', ''),
	card('fogcustomizer', 'Fog Customizer', 'FOG', ['Visual'], ['fog_customizer'], 'Fog distance and colour', ''),
	card('skyweather', 'Sky & Weather', 'CLOUD_RAIN', ['Visual'], ['time_changer', 'weather_changer', 'falling_leaves'],
		'Time, weather, leaves', 'The time and weather you see, and falling leaves'),
	card('picture', 'Picture', 'DROPLET', ['New', 'Visual'], ['visual_polish', 'motion_blur', 'color_saturation'],
		'Polish, blur, saturation', 'Crisper textures, motion blur and colour'),
	card('glint', 'Glint', 'SPARK', ['Visual'], ['glint'], 'Enchantment glint', ''),
	card('particles', 'Particles', 'PARTICLES', ['Visual'], ['particle_changer'], 'Particle size and filters', ''),
	card('droppeditems', 'Dropped Items', 'APPLE', ['Visual'], ['item_physics', '2d_items', 'loot_beams', 'item_despawn', 'uhc_overlay'],
		'Physics, beams, 2D items', 'How items on the ground look and behave'),
	card('playerlook', 'Player Look', 'CAPE', ['Visual'], ['3d_skins', 'wavy_capes', 'elytras'],
		'3D skins, capes, elytras', 'How players look: 3D skin layers, capes and elytras'),
	card('worldoverlays', 'World Overlays', 'DASHED_SQUARE', ['Visual'], ['block_outline', 'mob_overlay', 'chunk_borders', 'light_overlay'],
		'Outlines, chunks, light', 'Block outlines, mob outlines, chunk borders and light levels'),
	// World (2)
	card('maps', 'Maps', 'COMPASS', ['World'], ['minimap', 'world_map', 'waypoints', 'death_info'],
		'Minimap, map, waypoints', 'Minimap, world map, waypoints and where you died'),
	card('backups', 'Backups', 'FOLDER', ['World'], ['backups'], 'Back up your worlds', ''),
	// Utility (7)
	card('chat', 'Chat', 'CHAT', ['Utility'], ['chat', 'auto_text', 'no_chat_reports'],
		'Chat look, auto text', 'How chat looks and works, quick messages and chat reports'),
	card('streamermodegroup', 'Streamer Mode', 'BROADCAST', ['New', 'Utility'], ['streamer_mode', 'nick_hider'],
		'Hide your name and server', 'Keep your name, server and location off stream'),
	card('inventorygroup', 'Inventory', 'SLOTS', ['Utility'], ['inventory', 'drop_prevention', 'shulker_preview', 'scrollable_tooltips', 'ender_chest', 'horse_stats'],
		'Tooltips, shulkers, horses', 'Inventory tweaks, tooltips, shulker previews and horse stats'),
	card('capture', 'Capture', 'UPLOAD_FRAME', ['Utility'], ['screenshot_uploader', 'flint_clips'],
		'Screenshots and recaps', 'Screenshots and your fight recaps'),
	card('screens', 'Screens', 'LIST', ['Utility'], ['custom_f3', 'advancements_screen'],
		'F3 and advancements', 'Better F3 and advancements screens'),
	card('sounds', 'Sounds', 'SPEAKER', ['Utility'], ['better_sounds', 'sound_filters', 'sound_physics', 'ambient_sounds', 'subtitles'],
		'Sound filters, subtitles', 'Better sounds, reverb, ambience and subtitles'),
	card('fightcoach', 'Fight Coach', 'STAR', ['Utility'], ['fight_highlights', 'fight_progress', 'fight_review', 'lag_source'],
		'Highlights, reviews, lag', 'Flint\'s training tools: highlights, progress, reviews and lag'),
	// Hypixel (1)
	card('hypixelgroup', 'Hypixel', 'STAR', ['Hypixel'], ['hypixel', 'tnt_countdown'],
		'Automations, TNT timer', 'Handy automations for Hypixel and the TNT fuse timer'),
];

catalog.categories = ['New', 'HUD', 'PvP', 'Visual', 'Camera', 'World', 'Utility', 'Hypixel'];
const keys = new Set(catalog.mods.filter(m => !m.members).map(m => m.key));
for (const g of grid) {
	if (g.tagline != null && g.tagline.length > 26) throw new Error(`${g.key}: tagline over 26 characters`);
	// A grid key that is also a module's own card key is fine for single cards (the same mod); a group's gets "group" after it.
	if (g.members.length > 1 && keys.has(g.key)) g.key += 'group';
	if (!g.description) delete g.description;
}
catalog.mods = catalog.mods.filter(m => !m.members).concat(grid);
fs.writeFileSync(file, JSON.stringify(catalog, null, '\t') + '\n');
console.log('grid cards:', grid.length);
