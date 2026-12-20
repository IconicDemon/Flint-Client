// Run with `npm test` (Node's built-in test runner; no extra dependencies).
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { canInstallNow, checkForUpdates, classifyFailure, friendlyError, installAndRestart, keepsFailure, progressLabel, releaseName, retryStep, startStep, updateState } from "./updater.ts";

const appRoot = new URL("../../", import.meta.url);
const read = (path: string) => readFileSync(new URL(path, appRoot), "utf8");

test("progress shows a whole percentage when the size is known", () => {
  assert.equal(progressLabel(0, 1000), "0%");
  assert.equal(progressLabel(455, 1000), "45%");
  assert.equal(progressLabel(1000, 1000), "100%");
  assert.equal(progressLabel(1200, 1000), "100%");
});

test("progress shows the amount received when the size is unknown", () => {
  assert.equal(progressLabel(12_345_678, null), "12.3 MB");
  assert.equal(progressLabel(5, 0), "0.0 MB");
});

test("update errors are short and never expose raw details", () => {
  assert.match(friendlyError(new Error("signature verification failed: bad key")), /signature check/);
  assert.match(friendlyError("the platform darwin-x86_64 was not found"), /no update for this computer/);
  assert.match(friendlyError(new Error("operation timed out")), /didn't answer in time/);
  assert.match(friendlyError(new Error("error sending request for url (https://example.invalid)")), /Couldn't reach/);
  assert.equal(friendlyError(undefined), "The update couldn't be completed.");
  assert.doesNotMatch(friendlyError(new Error("error sending request for url (https://example.invalid)")), /https?:/);
});

// The exact texts tauri-plugin-updater 2.14 produced in the windowless update tests (docs/UPDATE_SYSTEM.md).
test("each real updater failure gets the right message", () => {
  const signature = /signature check/;
  assert.match(friendlyError("The signature verification failed", "download"), signature);
  assert.match(friendlyError("The signature was created with a different key than the one provided", "download"), signature);
  assert.match(
    friendlyError("The update was signed for version 0.5.0 but the update endpoint announced version 0.5.1. The endpoint response may have been tampered with", "download"),
    signature,
  );
  assert.equal(friendlyError("error decoding response body", "download"), "The download didn't finish. Try again.");
  assert.equal(friendlyError("`Download request failed with status: 404 Not Found`", "download"), "The download didn't finish. Try again.");
  assert.match(friendlyError("error sending request for url (http://127.0.0.1:9/latest.json)"), /Couldn't reach/);
  assert.match(friendlyError("Could not fetch a valid release JSON from the remote"), /didn't answer properly/);
  assert.match(friendlyError("error decoding response body for url (http://127.0.0.1:8765/m-garbage.json)"), /didn't answer properly/);
  assert.match(friendlyError("the platform `darwin-x86_64` was not found in the response `platforms` object"), /no update for this computer/);
  assert.match(
    friendlyError('None of the fallback platforms `["darwin-aarch64-app", "darwin-aarch64"]` were found in the response `platforms` object'),
    /no update for this computer/,
  );
});

test("a downloaded update waits while Minecraft is starting or running", () => {
  const ready = { phase: "ready", version: "0.5.1" } as const;
  assert.equal(canInstallNow(ready, false), true);
  assert.equal(canInstallNow(ready, true), false);
  assert.equal(canInstallNow({ phase: "downloading", version: "0.5.1", received: 1, total: 2 }, false), false);
  assert.equal(canInstallNow({ phase: "available", version: "0.5.1", notes: "", date: null }, false), false);
});

test("outside the desktop app nothing checks or installs", async () => {
  // Outside Tauri there's nothing to check and nothing a retry would fix, so a quiet check reports "settled" (true) and
  // the start-up retry loop never spins; the state stays idle.
  assert.equal(await checkForUpdates(false), true);
  await checkForUpdates(true);
  await installAndRestart(false);
  assert.deepEqual(updateState(), { phase: "idle" });
});

test("the launcher, its Rust crate and the game runtime share one version", () => {
  const pkg = JSON.parse(read("package.json")).version as string;
  const cargo = /^version\s*=\s*"([^"]+)"/m.exec(read("src-tauri/Cargo.toml"))?.[1];
  const conf = JSON.parse(read("src-tauri/tauri.conf.json"));
  assert.match(pkg, /^\d+\.\d+\.\d+(-[0-9A-Za-z.]+)?$/, "package.json version is semver");
  assert.equal(cargo, pkg, "src-tauri/Cargo.toml version matches package.json");
  assert.equal(conf.version, "../package.json", "tauri.conf.json takes its version from package.json");
});

test("updates are signed and come only over HTTPS", () => {
  const conf = JSON.parse(read("src-tauri/tauri.conf.json"));
  const updater = conf.plugins?.updater;
  assert.ok(conf.bundle?.createUpdaterArtifacts, "the bundle produces signed updater artifacts");
  assert.ok(typeof updater?.pubkey === "string" && updater.pubkey.length > 40, "a public key is configured");
  assert.ok(updater.endpoints.length > 0);
  for (const endpoint of updater.endpoints) assert.match(endpoint, /^https:\/\//);
  assert.equal(updater.dangerousInsecureTransportProtocol, undefined, "release builds never allow plain HTTP");
  assert.equal(updater.requireSignedVersion, true, "an older signed build can't be replayed as a newer version");
  assert.notEqual(updater.allowDowngrades, true, "no downgrades");
});

test("the update panel names a release by its title only: the first line of its notes, plain and short", () => {
  const notes = "**Real elytra wings, smooth motion blur and instant cape changes**\nYour Flint cape now covers…\n• Cape design on elytra…";
  assert.equal(releaseName(notes), "Real elytra wings, smooth motion blur and instant cape changes");
  assert.equal(releaseName("\n\n  Faster Friends.  \nMore"), "Faster Friends");
  assert.equal(releaseName(""), null);
  assert.equal(releaseName(null), null);
  const long = releaseName("A very long release title that keeps going and going well past what fits in the small update panel");
  assert.ok(long !== null && long.length <= 73 && long.endsWith("…"), String(long));
  assert.ok(!long.includes("  "));
});

test("Retry reads what failed: network, disk, file in use, signature", () => {
  assert.equal(classifyFailure("The signature verification failed"), "signature");
  assert.equal(classifyFailure("The update was signed for version 1.0.4 but the update endpoint announced version 1.0.5"), "signature");
  assert.equal(classifyFailure("Flint_Client_1.0.5_x64-setup.exe failed its integrity check"), "signature");
  assert.equal(classifyFailure("The installer isn't signed by Flint Client"), "signature");
  assert.equal(classifyFailure("There is not enough space on the disk. (os error 112)"), "disk");
  assert.equal(classifyFailure("No space left on device (os error 28)"), "disk");
  assert.equal(classifyFailure("The process cannot access the file because it is being used by another process. (os error 32)"), "inUse");
  assert.equal(classifyFailure("Access is denied. (os error 5)"), "inUse");
  assert.equal(classifyFailure("operation timed out"), "timeout");
  assert.equal(classifyFailure("error sending request for url (https://example.invalid)"), "network");
  assert.equal(classifyFailure("`Download request failed with status: 503 Service Unavailable`"), "network");
  assert.equal(classifyFailure("the platform `linux-x86_64` was not found"), "noBuild");
  assert.equal(classifyFailure(undefined), "other");
  assert.match(friendlyError("There is not enough space on the disk. (os error 112)", "download"), /disk space/);
  assert.match(friendlyError("being used by another process. (os error 32)", "install"), /in use/);
});

test("Retry never repeats a failure that can't fix itself: the full installer, then the website", () => {
  // The 1.0.5 case: the bundle's signature fails every time, so the first Retry already takes the full installer.
  assert.equal(retryStep(["signature"], false, true), "installer");
  // A dropped connection is tried again once; the same failure twice takes the full installer.
  assert.equal(retryStep(["network"], false, true), "again");
  assert.equal(retryStep(["network", "network"], false, true), "installer");
  assert.equal(retryStep(["timeout", "network"], false, true), "again");
  assert.equal(retryStep(["disk"], false, true), "again");
  assert.equal(retryStep(["inUse", "inUse"], false, true), "installer");
  // The full installer failed too, or there is none for this computer, or no build at all: the website, never a loop.
  assert.equal(retryStep(["signature", "network"], true, true), "website");
  assert.equal(retryStep(["signature"], false, false), "website");
  assert.equal(retryStep(["noBuild"], false, true), "website");
  assert.equal(retryStep([], false, true), "again");
});

test("a quiet check never turns a failed update back into the same failing download (no six-hourly loop)", () => {
  const failed = { phase: "error", message: "", during: "download", version: "1.0.8", next: "installer" } as const;
  // The same version found again by the six-hourly check: the failure and its next step stay on show.
  assert.equal(keepsFailure(failed, "1.0.8", false), true);
  // A newer version, a check the player asked for, or a failed check (nothing downloaded yet) show "available" as before.
  assert.equal(keepsFailure(failed, "1.0.9", false), false);
  assert.equal(keepsFailure(failed, "1.0.8", true), false);
  assert.equal(keepsFailure({ ...failed, during: "check" }, "1.0.8", false), false);
  assert.equal(keepsFailure({ phase: "idle" }, "1.0.8", false), false);
  // With no failure of this version, the Update button downloads the update itself.
  assert.equal(startStep(), "again");
});
