// Which picture a project's icon tile shows (features/library/InstallDialog.tsx ProjectIcon): its Modrinth icon, else
// the mod's own logo from its jar, else none (the tile's symbol). A picture that failed to load is remembered by its
// address, not by its place in the list, so an icon that arrives later (Modrinth names a hand-added jar after the list
// first showed) is still tried even when the jar's own address had already failed.

/** The pictures to try, in order, each once. */
export function iconSources(src?: string | null, fallback?: string | null): string[] {
  return [src, fallback].filter((s, i, all): s is string => !!s && all.indexOf(s) === i);
}

/** The first picture that hasn't failed, or undefined (show the symbol). */
export function shownIcon(sources: readonly string[], failed: readonly string[]): string | undefined {
  return sources.find((s) => !failed.includes(s));
}
