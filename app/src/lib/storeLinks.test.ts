import assert from "node:assert/strict";
import { test } from "node:test";
import { storeItemLink, storeLink } from "./storeLinks.ts";

test("a kind opens the Store's catalog for it; none opens the Store's home", () => {
  assert.equal(storeLink("https://store.flintclient.com", "wings"), "https://store.flintclient.com/cosmetics/?kind=wings");
  assert.equal(storeLink("https://store.flintclient.com/", "headwear"), "https://store.flintclient.com/cosmetics/?kind=headwear");
  assert.equal(storeLink("https://store.flintclient.com"), "https://store.flintclient.com/");
  assert.equal(storeLink("https://store.flintclient.com", null), "https://store.flintclient.com/");
  assert.equal(storeLink("https://store.flintclient.com", "x&y=1"), "https://store.flintclient.com/", "only a plain kind name");
});

test("a locked item opens its own page in the Store", () => {
  assert.equal(storeItemLink("https://store.flintclient.com", "monarch-s-cape-notspyking-s-themed-t1tf2", "cape"), "https://store.flintclient.com/cosmetics/monarch-s-cape-notspyking-s-themed-t1tf2/");
  assert.equal(storeItemLink("https://store.flintclient.com/", "../evil", "cape"), "https://store.flintclient.com/cosmetics/?kind=cape", "never an odd path");
  assert.equal(storeItemLink("https://store.flintclient.com", null, null), "https://store.flintclient.com/");
});
