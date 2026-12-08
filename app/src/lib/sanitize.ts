import DOMPurify, { type DOMPurify as Purifier } from "dompurify";
import { marked } from "marked";

const ALLOWED_TAGS = [
  "a", "b", "blockquote", "br", "code", "del", "details", "div", "em", "h1", "h2", "h3", "h4", "h5", "h6",
  "hr", "i", "img", "kbd", "li", "ol", "p", "pre", "s", "span", "strong", "sub", "summary", "sup",
  "table", "tbody", "td", "th", "thead", "tr", "u", "ul", "center", "picture", "source",
];
const ALLOWED_ATTR = ["href", "src", "srcset", "alt", "title", "width", "height", "align", "colspan", "rowspan", "open"];

/** Purifiers that already have Flint's link and picture rules (once each: DOMPurify keeps hooks per instance). */
const hooked = new WeakSet<Purifier>();
function ensureHooks(purify: Purifier) {
  if (hooked.has(purify)) return;
  hooked.add(purify);
  purify.addHook("afterSanitizeAttributes", (node) => {
    const el = node as Element;
    if (el.tagName === "A") {
      const href = el.getAttribute("href") ?? "";
      if (!/^https:\/\//i.test(href)) el.removeAttribute("href");
      el.setAttribute("rel", "noopener noreferrer");
    }
    if (el.tagName === "IMG" || el.tagName === "SOURCE") {
      for (const attr of ["src", "srcset"]) {
        const value = el.getAttribute(attr);
        if (value && !value.split(",").every((part) => /^\s*https:\/\//i.test(part))) el.removeAttribute(attr);
      }
      el.setAttribute("loading", "lazy");
      el.setAttribute("referrerpolicy", "no-referrer");
    }
  });
}

/**
 * Converts Modrinth markdown (which may contain raw HTML) into sanitized markup with `purify`: the page's own DOMPurify in
 * the app, one bound to a test document in the tests (Node has no DOM of its own).
 */
export function sanitizeMarkdownWith(purify: Purifier, source: string): string {
  ensureHooks(purify);
  const html = marked.parse(source, { async: false, gfm: true, breaks: false }) as string;
  return purify.sanitize(html, { ALLOWED_TAGS, ALLOWED_ATTR, ALLOW_DATA_ATTR: false, FORBID_TAGS: ["style", "script", "iframe", "form", "input", "object", "embed"] });
}

/** Converts Modrinth markdown (which may contain raw HTML) into sanitized markup. */
export function sanitizeMarkdown(source: string): string {
  return sanitizeMarkdownWith(DOMPurify, source);
}
