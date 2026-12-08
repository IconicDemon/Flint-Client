import assert from "node:assert/strict";
import { test } from "node:test";
import createDOMPurify from "dompurify";
import { JSDOM } from "jsdom";
import { sanitizeMarkdownWith } from "./sanitize.ts";

// Node has no DOM: the same DOMPurify, bound to a test document, with the app's own rules.
const window = new JSDOM("").window;
const purify = createDOMPurify(window as unknown as Parameters<typeof createDOMPurify>[0]);
const clean = (source: string) => sanitizeMarkdownWith(purify, source);
/** The cleaned markup as a document, to look at what survived. */
const parsed = (source: string) => new JSDOM(`<body>${clean(source)}</body>`).window.document;

test("the test document really sanitizes (a DOM-less DOMPurify would hand the input back as it is)", () => {
  assert.equal(purify.isSupported, true);
});

test("scripts, frames, styles, forms and embeds are removed", () => {
  const doc = parsed(
    [
      "Hello",
      "<script>alert(1)</script>",
      '<iframe src="https://evil.example/"></iframe>',
      "<style>body{display:none}</style>",
      '<form action="https://evil.example/"><input name="x"></form>',
      '<object data="https://evil.example/x.swf"></object><embed src="https://evil.example/x.swf">',
      '<svg><script>alert(1)</script></svg><math><mi xlink:href="javascript:alert(1)">x</mi></math>',
    ].join("\n\n"),
  );
  for (const tag of ["script", "iframe", "style", "form", "input", "object", "embed", "svg", "math"]) {
    assert.equal(doc.querySelector(tag), null, tag);
  }
  assert.match(doc.body.textContent ?? "", /Hello/);
  assert.doesNotMatch(doc.body.innerHTML, /alert\(1\)/);
});

test("event handler attributes never survive", () => {
  const doc = parsed(
    '<img src="https://cdn.modrinth.com/a.png" onerror="alert(1)" onload="alert(2)"> <a href="https://modrinth.com" onclick="alert(3)" onmouseover="alert(4)">x</a> <div onfocus="alert(5)" tabindex="0">y</div> <details open ontoggle="alert(6)"><summary>s</summary></details>',
  );
  for (const el of Array.from(doc.body.querySelectorAll("*"))) {
    for (const attr of Array.from(el.attributes)) assert.doesNotMatch(attr.name, /^on/i, `${el.tagName} ${attr.name}`);
  }
  assert.equal(doc.querySelector("img")?.getAttribute("src"), "https://cdn.modrinth.com/a.png", "the picture itself stays");
});

test("links and pictures keep only https addresses", () => {
  const doc = parsed(
    [
      "[a](javascript:alert(1)) [b](JaVaScRiPt:alert(1)) [c](data:text/html,<script>alert(1)</script>) [d](http://plain.example/) [e](https://modrinth.com/mod/sodium)",
      '<a href="  javascript:alert(1)">f</a> <a href="vbscript:msgbox(1)">g</a>',
      '<img src="javascript:alert(1)"> <img src="data:image/png;base64,AAAA"> <img src="http://plain.example/a.png">',
      '<picture><source srcset="https://cdn.example/a.webp, javascript:alert(1) 2x"><img src="https://cdn.example/a.png"></picture>',
    ].join("\n\n"),
  );
  const hrefs = Array.from(doc.querySelectorAll("a")).map((a) => a.getAttribute("href"));
  assert.deepEqual(hrefs.filter(Boolean), ["https://modrinth.com/mod/sodium"]);
  for (const a of Array.from(doc.querySelectorAll("a"))) assert.equal(a.getAttribute("rel"), "noopener noreferrer");
  const sources = Array.from(doc.querySelectorAll("img, source")).flatMap((el) => [el.getAttribute("src"), el.getAttribute("srcset")]).filter(Boolean);
  assert.deepEqual(sources, ["https://cdn.example/a.png"]);
  for (const img of Array.from(doc.querySelectorAll("img"))) assert.equal(img.getAttribute("referrerpolicy"), "no-referrer");
});

test("ordinary markdown still renders", () => {
  const doc = parsed("# Title\n\nSome **bold** and `code`.\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n- one\n- two");
  assert.equal(doc.querySelector("h1")?.textContent, "Title");
  assert.equal(doc.querySelector("strong")?.textContent, "bold");
  assert.equal(doc.querySelector("code")?.textContent, "code");
  assert.equal(doc.querySelectorAll("td").length, 2);
  assert.equal(doc.querySelectorAll("li").length, 2);
});
