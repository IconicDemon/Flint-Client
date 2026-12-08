import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { test } from "node:test";
import { videoPlan } from "./season.ts";

// Each platform installs only the Village loop format it plays (lib/season.ts videoPlan), so no installer carries both.
const conf = (name: string) => JSON.parse(readFileSync(new URL(`../../src-tauri/${name}`, import.meta.url), "utf8"));
const seasonFiles = (c: { bundle?: { resources?: Record<string, string> } }) => Object.keys(c.bundle?.resources ?? {}).filter((k) => k.includes("season"));

test("the base config installs no loop; each platform installs exactly the format it plays", () => {
  assert.deepEqual(seasonFiles(conf("tauri.conf.json")), []);
  for (const [file, platform] of [["tauri.windows.conf.json", "windows"], ["tauri.macos.conf.json", "macos"], ["tauri.linux.conf.json", "linux"]] as const) {
    const { format } = videoPlan(platform, 1920, 1, false);
    const resources = conf(file).bundle.resources as Record<string, string>;
    assert.deepEqual(seasonFiles(conf(file)).sort(), [`resources/season/village-loop-720.${format}`, `resources/season/village-loop.${format}`], file);
    for (const [from, to] of Object.entries(resources)) {
      assert.ok(existsSync(new URL(`../../src-tauri/${from}`, import.meta.url)), `${from} exists`);
      assert.equal(to, from.replace("resources/", ""), "served from <resources>/season/ (season.rs MEDIA_DIR)");
    }
  }
});

test("the staging config doesn't replace the platform's resources", () => {
  assert.deepEqual(seasonFiles(conf("tauri.staging.conf.json")), []);
  assert.equal(conf("tauri.staging.conf.json").bundle?.resources, undefined);
});
