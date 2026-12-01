import assert from "node:assert/strict";
import { test } from "node:test";
import { prefetchSkinProfile } from "./skinProfiles.ts";
import type { SkinProfile, SkinProfileResult } from "./api.ts";

const profile: SkinProfile = { name: "Steve", variant: "classic", capes: [] };

test("the capes panel's profile is fetched ahead once per account, never interactively", async () => {
  const cache = new Map<string, SkinProfile>();
  const once = new Set<string>();
  const calls: [string, boolean][] = [];
  const fetch = async (uuid: string, interactive: boolean): Promise<SkinProfileResult> => {
    calls.push([uuid, interactive]);
    return profile;
  };
  await prefetchSkinProfile("u1", false, fetch, cache, once);
  await prefetchSkinProfile("u1", false, fetch, cache, once);
  assert.deepEqual(calls, [["u1", false]]);
  assert.equal(cache.get("u1")?.name, "Steve");
});

test("no account, the QA identity, a locked sign-in or a failure keep nothing", async () => {
  const cache = new Map<string, SkinProfile>();
  const once = new Set<string>();
  let asked = 0;
  const count = async (): Promise<SkinProfileResult> => {
    asked += 1;
    return profile;
  };
  await prefetchSkinProfile(null, false, count, cache, once);
  await prefetchSkinProfile("qa", true, count, cache, once);
  assert.equal(asked, 0);
  await prefetchSkinProfile("locked", false, async () => ({ locked: true }), cache, once);
  await prefetchSkinProfile("down", false, async () => Promise.reject(new Error("offline")), cache, once);
  assert.equal(cache.size, 0);
});
