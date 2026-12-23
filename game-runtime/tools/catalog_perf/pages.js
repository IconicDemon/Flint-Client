// Performance and Graphics pages of the Right Shift catalog (rshift perf part), on top of the groups part's catalog
// (its moved mods' rows are kept where it put them). General loses only its blur row, which joins Graphics › Blur.
// Idempotent: run it again on its own output and nothing changes.
const fs = require("fs");
const file = process.argv[2];
const c = JSON.parse(fs.readFileSync(file, "utf8"));
const r = (label, kind, bind) => ({ label, kind, bind });
const page = key => c.pages.find(p => p.key === key);
const rowsOf = (p, title) => (p.sections.find(s => s.title === title) || { rows: [] }).rows;
const fromModule = (p, id) => p.sections.flatMap(s => s.rows).filter(x => (x.bind || "").startsWith(id + "/"));

const general = page("general");
for (const s of general.sections) {
	s.rows = s.rows.filter(x => x.bind !== "global/menuBlurStrength");
}

const perf = page("performance");
const culling = [
	r("Hide entities behind walls", "toggle", "minecraft/cullEntities"),
	r("Hide chests and signs behind walls", "toggle", "minecraft/cullBlockEntities"),
	r("Skip ticking hidden entities", "toggle", "minecraft/tickCulling"),
	r("Nametags through walls", "toggle", "minecraft/nametagsThroughWalls"),
];
const entities = culling.concat(rowsOf(perf, "Entities").filter(x => !culling.some(m => m.bind === x.bind)));
perf.sections = [
	{ title: "Preset", rows: [r("Preset", "choice", "minecraft/performancePreset")] },
	{ title: "Frame Rate", rows: [
		r("Max framerate", "slider", "minecraft/maxFps"),
		r("VSync", "toggle", "minecraft/enableVsync"),
		r("Menu frame rate", "choice", "minecraft/menuFrameRate"),
		r("Smooth screen sharing", "toggle", "global/smoothScreenSharing"),
	] },
	{ title: "World", rows: [
		r("Render distance", "slider", "minecraft/renderDistance"),
		r("Simulation distance", "slider", "minecraft/simulationDistance"),
		r("Entity distance", "slider", "minecraft/entityDistanceScaling"),
		r("Chunk builder", "choice", "minecraft/prioritizeChunkUpdates"),
	] },
	...(entities.length ? [{ title: "Entities", rows: entities }] : []),
	{ title: "In the Background", rows: [
		r("Unfocused FPS", "slider", "minecraft/unfocusedFps"),
		r("Unfocused volume", "slider", "minecraft/unfocusedVolume"),
		r("Minimized: stop drawing", "toggle", "minecraft/minimizedPaused"),
		r("Idle after", "slider", "minecraft/idleAfter"),
		r("Idle FPS", "slider", "minecraft/idleFps"),
	] },
];

const graphics = page("graphics");
const guiScaleMod = fromModule(graphics, "gui_scale");
const menuBlurMod = fromModule(graphics, "menu_blur");
const modelGapFix = fromModule(graphics, "model_gap_fix");
const quality = rowsOf(graphics, "Quality");
graphics.sections = [
	{ title: "Display", rows: [
		r("Fullscreen mode", "choice", "minecraft/fullscreenMode"),
		r("GUI scale", "slider", "minecraft/guiScale"),
		...guiScaleMod,
		r("Field of view", "slider", "minecraft/fov"),
		r("Brightness", "slider", "minecraft/gamma"),
		r("More brightness", "link", "link/lighting"),
		r("View bobbing", "toggle", "minecraft/bobView"),
		r("Minimal view bobbing", "toggle", "global/minimalViewBobbing"),
	] },
	{ title: "Quality", rows: quality },
	{ title: "Picture", rows: [r("Render quality", "link", "link/visual_polish"), ...modelGapFix] },
	{ title: "Clear View", rows: [
		r("Fire and screen overlays", "link", "link/overlay"),
		r("Fog, clear water and lava", "link", "link/fog_customizer"),
	] },
	{ title: "Blur", rows: [
		...menuBlurMod,
		r("Blur behind Flint menus", "toggle", "global/transitionBlur"),
		r("Flint menu blur strength", "slider", "global/menuBlurStrength"),
		r("Motion blur", "link", "link/motion_blur"),
		r("Gameplay motion blur", "toggle", "global/gameplayBlur"),
	] },
	{ title: "Comfort", rows: [
		r("FOV effects", "slider", "minecraft/fovEffectScale"),
		r("Distortion effects", "slider", "minecraft/screenEffectScale"),
		r("Darkness pulsing", "slider", "minecraft/darknessEffectScale"),
		r("Hide lightning flashes", "toggle", "minecraft/hideLightningFlash"),
		r("Damage tilt", "link", "link/hurt_cam"),
	] },
];
fs.writeFileSync(file, JSON.stringify(c, null, "\t") + "\n");
console.log("pages rewritten");
