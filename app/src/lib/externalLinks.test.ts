import { test } from "node:test";
import assert from "node:assert/strict";
import { confirmExternal, hostOf, isFirstParty, isTrusted, resetExternalLinksForTest, setExternalConfirm } from "./externalLinks.ts";

test("hostOf reads the site of web links only", () => {
  assert.equal(hostOf("https://www.Modrinth.com/mod/sodium"), "modrinth.com");
  assert.equal(hostOf("http://example.org/a"), "example.org");
  assert.equal(hostOf("mailto:someone@example.org"), null);
  assert.equal(hostOf("not a url"), null);
});

test("Flint's own sites are first party", () => {
  assert.ok(isFirstParty("flintclient.com"));
  assert.ok(isFirstParty("store.flintclient.com"));
  assert.ok(!isFirstParty("notflintclient.com"));
});

test("a site is confirmed once, then remembered; a refusal is not remembered", async () => {
  resetExternalLinksForTest();
  const asked: string[] = [];
  let answer = false;
  setExternalConfirm(async (_url, host) => (asked.push(host), answer));
  assert.equal(await confirmExternal("https://example.org/x"), false);
  assert.ok(!isTrusted("example.org"));
  answer = true;
  assert.equal(await confirmExternal("https://example.org/y"), true);
  assert.equal(await confirmExternal("https://example.org/z"), true);
  assert.deepEqual(asked, ["example.org", "example.org"]);
  assert.equal(await confirmExternal("https://store.flintclient.com/"), true);
  assert.equal(asked.length, 2);
  resetExternalLinksForTest();
});

test("without a mounted confirm, links open as before", async () => {
  resetExternalLinksForTest();
  assert.equal(await confirmExternal("https://example.net/"), true);
});
