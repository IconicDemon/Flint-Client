// Run with `npm test` (Node's built-in test runner; no extra dependencies).
// The title bar never shows English in another language (review 12-21 P1-5): the jobs chip's stage words, and every
// key the bar and its toasts use, exist in every locale and read differently from English in German and Russian.
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { test } from "node:test";
import { stageKey, stageWord, type StageKey } from "./jobStage.ts";

const locales = new URL("../locales/", import.meta.url);
const catalog = (name: string): Record<string, string> => JSON.parse(readFileSync(new URL(name, locales), "utf8"));
const en = catalog("en.json");
const all = readdirSync(locales).filter((f) => f.endsWith(".json"));

// The backend's stages (src-tauri: content.rs, content/updates.rs, curseforge/modpack.rs, profiles import).
const STAGES = ["Downloading", "Downloading pack files (2 of 9)", "Installing", "Checking compatibility", "Verifying", "Reading the modpack", "Unpacking files", "Applying pack settings", "Adding Ornithe Standard Libraries", "Cancelled", "Creating the profile", "Packing files", "Waiting"];
const KEYS: StageKey[] = ["home.chip.downloading", "home.chip.installing", "home.chip.checking", "shell.jobs.cancelled", "shell.jobs.working"];
// What the title bar and its toasts show on their own (not the page's words): the jobs chip, the update and status chips'
// fixed words, the toast's buttons and counts, the bell, and the sign-in error the onboarding header can raise.
const BAR_KEYS = [...KEYS, "shell.jobs.title", "shell.jobs.tasks.other", "common.dismiss", "common.toastsWaiting.other", "signIn.wait.notOpened", "notes.recent", "notes.clearRecent"];

test("the jobs chip has its own word for the common stages", () => {
  assert.equal(stageKey("Downloading"), "home.chip.downloading");
  assert.equal(stageKey("Downloading pack files (2 of 9)"), "home.chip.downloading");
  assert.equal(stageKey("Installing"), "home.chip.installing");
  assert.equal(stageKey("Checking compatibility"), "home.chip.checking");
  assert.equal(stageKey("Creating the profile"), null);
});

test("in German and Russian no stage reaches the chip in English", () => {
  for (const name of ["de.json", "ru.json"]) {
    const cat = catalog(name);
    const t = (key: StageKey) => cat[key] ?? en[key];
    for (const stage of STAGES) {
      const word = stageWord(stage, name.slice(0, 2), t);
      assert.notEqual(word, stage, `${name}: "${stage}" shown as is`);
      assert.ok(Object.values(cat).includes(word), `${name}: "${stage}" -> "${word}" is not one of its own words`);
    }
  }
  // English keeps the backend's own detail.
  assert.equal(stageWord("Creating the profile", "en", (k) => en[k]), "Creating the profile");
});

test("every key the title bar and its toasts use exists in every locale, and de/ru differ from English", () => {
  for (const key of BAR_KEYS) assert.ok(en[key], `en.json has ${key}`);
  for (const name of all) {
    const cat = catalog(name);
    for (const key of BAR_KEYS) assert.ok(typeof cat[key] === "string" && cat[key].trim(), `${name} has ${key}`);
  }
  for (const name of ["de.json", "ru.json"]) {
    const cat = catalog(name);
    // Words that are the same in that language ("Downloads" is German too).
    const SAME: Record<string, string[]> = { "de.json": ["shell.jobs.title"] };
    for (const key of BAR_KEYS) if (!SAME[name]?.includes(key)) assert.notEqual(cat[key], en[key], `${name} ${key} is still English: "${en[key]}"`);
  }
});
