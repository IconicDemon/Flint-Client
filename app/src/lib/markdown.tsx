import { useMemo, type MouseEvent } from "react";
import { api } from "./api";
import { sanitizeMarkdown } from "./sanitize";

export { sanitizeMarkdown };

export function Markdown({ source, className = "" }: { source: string; className?: string }) {
  const html = useMemo(() => sanitizeMarkdown(source), [source]);
  const onClick = (e: MouseEvent<HTMLDivElement>) => {
    const link = (e.target as HTMLElement).closest("a");
    if (!link) return;
    e.preventDefault();
    const href = link.getAttribute("href");
    if (href) void api.openExternal(href);
  };
  // A middle click on a link goes to the browser too, never to a pop-up window of the app.
  return <div className={`markdown ${className}`} onClick={onClick} onAuxClick={onClick} dangerouslySetInnerHTML={{ __html: html }} />;
}
