// 1.0.9 mod consolidation, step 1 (run once): the eleven cards that don't need a card of their own move onto the settings pages
// (mod-consolidation.md, section 2). Each becomes rows on its page: the module's on/off as a switch row (`<id>/@enabled`) and the
// rows its card named, binding the same settings (no data change). Settings no row names follow on the same page section
// (Catalog.complete puts a page-homed module's leftovers there). Rewrites only the "pages" and "mods" arrays of catalog.json and
// keeps its tab formatting. Idempotent: a module whose switch row is already on a page is left as it is.
//
//   node tools/catalog_groups/move-to-pages.mjs
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const file = path.join(here, '..', '..', 'src', 'client', 'resources', 'assets', 'flintclient', 'rshift', 'catalog.json');
const catalog = JSON.parse(fs.readFileSync(file, 'utf8'));

const toggle = (label, bind) => ({ label, kind: 'toggle', bind });
const slider = (label, bind) => ({ label, kind: 'slider', bind });
const choice = (label, bind) => ({ label, kind: 'choice', bind });
const key = (label, bind) => ({ label, kind: 'key', bind });
/** The module's own toggle key and its on-screen notice, named for the page they now sit on. */
const keys = (id, name) => [key(`${name} toggle key`, `${id}/modKey`), toggle(`${name} toggle notice`, `${id}/modKeyNotify`)];

/** page key -> [section title, insert before this title (or null: at the end), cards it takes (catalog keys), rows]. */
const moves = [
	['general', 'Keys', 'HUD', ['searchkeybind'], [
		toggle('All keybinds', 'keybind_search/@enabled'),
		key('All keybinds search key', 'keybind_search/keybind'),
		slider('Results shown', 'keybind_search/entryCount'),
		toggle('Hide bound keys', 'keybind_search/hideBound'),
		...keys('keybind_search', 'All keybinds'),
	]],
	['general', 'Notifications', 'Social', ['toastcontrol'], [
		toggle('Minecraft pop-ups', 'toast_control/@enabled'),
		...keys('toast_control', 'Minecraft pop-ups'),
	]],
	['general', 'Privacy & streaming', 'Folders', ['discord'], [
		toggle('Discord status', 'discord/@enabled'),
		toggle('Show version', 'discord/showVersion'),
		toggle('Show singleplayer world name', 'discord/showWorldName'),
		toggle('Show dimension', 'discord/showDimension'),
		toggle('Show biome', 'discord/showBiome'),
		toggle('Show riding', 'discord/showRiding'),
		toggle('Show public server name', 'discord/showServerName'),
		toggle('Show Hypixel game modes', 'discord/hypixelGamemode'),
		...keys('discord', 'Discord status'),
	]],
	['general', 'Servers & worlds', 'Folders', ['reconnect'], [
		toggle('Reconnect button', 'reconnect/@enabled'),
		toggle('Auto reconnect', 'reconnect/auto'),
		slider('Attempts', 'reconnect/attempts'),
		slider('Delay', 'reconnect/delay'),
		toggle('Longer delay each try', 'reconnect/incrementDelay'),
		slider('Delay added each try', 'reconnect/increment'),
		slider('Longest delay', 'reconnect/maxDelay'),
		...keys('reconnect', 'Reconnect'),
	]],
	['general', 'Folders', null, ['culllogs', 'packorganizer'], [
		toggle('Delete old logs', 'cull_logs/@enabled'),
		slider('Keep at least', 'cull_logs/minLogsBeforeCull'),
		choice('Delete logs older than', 'cull_logs/cullDelayType'),
		slider('Log age', 'cull_logs/cullDelayAmount'),
		toggle('Say when logs are deleted', 'cull_logs/showNotification'),
		...keys('cull_logs', 'Delete old logs'),
		toggle('Pack folders', 'pack_organizer/@enabled'),
		...keys('pack_organizer', 'Pack folders'),
	]],
	['graphics', 'Display', null, ['uiscaling'], [
		toggle('Remember GUI scale per profile', 'gui_scale/@enabled'),
		...keys('gui_scale', 'GUI scale per profile'),
	]],
	['graphics', 'Blur', null, [], [
		toggle('Menu blur', 'menu_blur/@enabled'),
		...keys('menu_blur', 'Menu blur'),
	]],
	['graphics', 'Picture', null, [], [
		toggle('Model gap fix', 'model_gap_fix/@enabled'),
		...keys('model_gap_fix', 'Model gap fix'),
	]],
	['performance', 'Entities', null, [], [
		toggle('Group XP orbs', 'clumps/@enabled'),
		...keys('clumps', 'Group XP orbs'),
	]],
	['theme', 'Minecraft menus', null, ['darkmode'], [
		toggle('Dark Minecraft menus', 'dark_mode/@enabled'),
		toggle('Dark mode on', 'dark_mode/darkModeEnabled'),
		key('Dark mode key', 'dark_mode/darkModeKeybind'),
		{ label: 'Dark shade', kind: 'color', bind: 'dark_mode/darkModeShade' },
		{ label: 'Dark accent', kind: 'color', bind: 'dark_mode/darkModeAccent' },
		toggle('Dark hotbar', 'dark_mode/darkModeHotbar'),
		...keys('dark_mode', 'Dark Minecraft menus'),
	]],
];

const onPage = new Set();
for (const p of catalog.pages) for (const s of p.sections) for (const r of s.rows) if (r.bind && r.bind.endsWith('/@enabled')) onPage.add(r.bind);

for (const [pageKey, title, before, cards, rows] of moves) {
	if (onPage.has(rows[0].bind)) continue;
	let page = catalog.pages.find(p => p.key === pageKey);
	if (!page) {
		// The Theme tab's own settings (shown on the Theme tab under the theme picker).
		page = { key: pageKey, name: 'Theme', sections: [] };
		catalog.pages.push(page);
	}
	let section = page.sections.find(s => s.title === title);
	if (section) {
		section.rows.push(...rows);
	} else {
		section = { title, rows };
		const at = before == null ? -1 : page.sections.findIndex(s => s.title === before);
		if (at < 0) page.sections.push(section); else page.sections.splice(at, 0, section);
	}
	catalog.mods = catalog.mods.filter(m => !cards.includes(m.key));
}
// Discord's card is gone: its switch and rows are in General › Privacy & streaming, so the Social shortcut to it goes.
for (const p of catalog.pages) for (const s of p.sections) s.rows = s.rows.filter(r => r.bind !== 'link/discord');

fs.writeFileSync(file, JSON.stringify(catalog, null, '\t') + '\n');
console.log('pages:', catalog.pages.map(p => p.key + '(' + p.sections.map(s => s.title).join(', ') + ')').join(' | '));
console.log('mods:', catalog.mods.length);
