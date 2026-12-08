import assert from "node:assert/strict";
import { test } from "node:test";
import { waitView } from "./signInWait.ts";

const url = "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize?client_id=x";

test("the waiting card shows only while the sign-in waits for the browser", () => {
  assert.equal(waitView(null), null);
  for (const stage of ["exchange", "xbox", "minecraft", "done", "failed"]) assert.equal(waitView({ stage, url }), null, stage);
  assert.notEqual(waitView({ stage: "browser", url }), null);
});

test("while the browser opens, the link is there to copy at once", () => {
  assert.deepEqual(waitView({ stage: "browser", url }), { notOpened: false, code: null, link: url });
});

test("a browser that didn't open says so, and the code and link stay", () => {
  const view = waitView({ stage: "browser", url, opened: false, code: "FLNT7K2Q", codeUrl: "https://www.microsoft.com/link" });
  assert.equal(view?.notOpened, true);
  assert.deepEqual(view?.code, { value: "FLNT7K2Q", page: "https://www.microsoft.com/link", shown: "microsoft.com/link" });
  assert.equal(view?.link, url);
});

test("an opened browser shows no alert; no code from Microsoft leaves the link alone", () => {
  const view = waitView({ stage: "browser", url, opened: true, code: null });
  assert.equal(view?.notOpened, false);
  assert.equal(view?.code, null);
  // A code without its page still points at microsoft.com/link.
  assert.equal(waitView({ stage: "browser", url, code: "ABC" })?.code?.page, "https://www.microsoft.com/link");
});
