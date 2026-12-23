import { useEffect, useLayoutEffect, useMemo, useRef, useState, type CSSProperties, type RefObject } from "react";
import { RELEASE_NOTES } from "../../data/releaseNotes";
import { api, errorText, subscribe, type FeedRelease } from "../../lib/api";
import { relativeInSentence, shortDate } from "../../lib/format";
import { useT } from "../../lib/i18n";
import { afterReload, articleSource, columnsFor, feedDay, filterNotes, fullRows, leadLines, MC_NEWS_UPDATED, nativeWidth, noteSections, type FeedLoad, type McArticle, type McFeed, type McPatchNote, type McPatchNoteBody, type PatchFilter } from "../../lib/mcNews";
import { newsReleases, releasePage } from "../../lib/newsLinks";
import { Button, Segmented, Spinner } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { PageHeader } from "../pages/PageHeader";
import type { Navigate } from "../shell/Shell";
import { ReleaseArt, RELEASE_COVERS } from "./releaseArt";
import "../../styles/news.css";

/**
 * The News page (1.0.9): Minecraft's Java news and patch notes from Mojang's launcher content feed (fetched and checked by
 * Rust, src-tauri/src/mcnews.rs, with the last good copy kept for offline), and Flint's own release notes. Flat rows and
 * cards with 1 px lines; the only colour is the real pictures (owner rule 12-20: no glow, no decoration).
 */
export type NewsTab = "minecraft" | "patch" | "flint";
const TABS: NewsTab[] = ["minecraft", "patch", "flint"];
const TAB_LABEL = { minecraft: "news.tab.minecraft", patch: "news.tab.patch", flint: "news.tab.flint" } as const;
const FILTER_LABEL = { all: "news.filter.all", release: "news.filter.release", snapshot: "news.filter.snapshot" } as const;
const TYPE_LABEL = { release: "news.type.release", snapshot: "news.type.snapshot", rc: "news.type.rc", pre: "news.type.pre" } as const;

/** What a patch note is: Mojang files release candidates and pre-releases as snapshots, so the version says which. */
function noteKind(n: McPatchNote): keyof typeof TYPE_LABEL {
  const v = `${n.version} ${n.title}`;
  if (/-rc\d|release candidate/i.test(v)) return "rc";
  if (/-pre\d|pre-?release/i.test(v)) return "pre";
  return n.type;
}

/** A list row's title without the "Minecraft" every row repeats: "26.4.1 Release Candidate 4" (audit N1). */
const listTitle = (title: string) => title.replace(/^Minecraft(?::\s*Java Edition)?\s+/i, "") || title;

/** Mojang's picture sizes: news banners (newsPageImage) and patch-note pictures. */
const NEWS_ART = 772;
const NOTE_ART = 540;
/** The patch-note picture beside its title: small, so the note's text is on the first screen. */
const NOTE_THUMB = 168;
/** The grid's narrowest card and its gap (news.css). */
const CARD_MIN = 280;
const CARD_GAP = 16;
/** Full rows of Minecraft news shown before "More news". */
const NEWS_ROWS = 4;

/** The screen's device pixels per CSS pixel (the launcher's zoom included), kept current. */
function useDpr(): number {
  const [dpr, setDpr] = useState(() => window.devicePixelRatio || 1);
  useEffect(() => {
    const update = () => setDpr(window.devicePixelRatio || 1);
    window.addEventListener("resize", update);
    return () => window.removeEventListener("resize", update);
  }, []);
  return dpr;
}

/** The news grid's columns: as many 280 px cards as fit, and enough that no card is wider than Mojang's banner on this
 * screen (review v5, P1-4). */
function gridColumns(width: number, artMax: number): number {
  return Math.max(columnsFor(width, CARD_MIN, CARD_GAP), Math.ceil((width + CARD_GAP) / (artMax + CARD_GAP)));
}

/** Whether a media query matches, kept current. */
function useMedia(query: string): boolean {
  const [on, setOn] = useState(() => window.matchMedia(query).matches);
  useEffect(() => {
    const media = window.matchMedia(query);
    const update = () => setOn(media.matches);
    update();
    media.addEventListener("change", update);
    return () => media.removeEventListener("change", update);
  }, [query]);
  return on;
}

/** An element's width, kept current. */
function useWidth(ref: RefObject<HTMLElement | null>): number {
  const [width, setWidth] = useState(0);
  useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    const observer = new ResizeObserver(() => setWidth(el.clientWidth));
    observer.observe(el);
    setWidth(el.clientWidth);
    return () => observer.disconnect();
  });
  return width;
}

/** The element that scrolls the page around `el`. */
function scroller(el: HTMLElement | null): HTMLElement | null {
  for (let node = el?.parentElement ?? null; node; node = node.parentElement) {
    const y = getComputedStyle(node).overflowY;
    if ((y === "auto" || y === "scroll") && node.scrollHeight > node.clientHeight) return node;
  }
  return document.scrollingElement as HTMLElement | null;
}

export default function NewsPage({ target }: { navigate: Navigate; target?: string }) {
  const t = useT();
  const [tab, setTab] = useState<NewsTab>(TABS.includes(target as NewsTab) ? (target as NewsTab) : "minecraft");
  const dpr = useDpr();
  // Mojang's art is never drawn bigger than it is (review v5, P1-4): news banners are 772 px wide, note pictures 540.
  const style = { "--nw-art-max": `${nativeWidth(NEWS_ART, dpr)}px`, "--nw-note-art": `${Math.min(NOTE_THUMB, nativeWidth(NOTE_ART, dpr))}px` } as CSSProperties;
  return (
    <div className="page-body nw-page" style={style}>
      <PageHeader title={t("news.title")} subtitle={t("news.subtitle")} />
      <div className="nw-tabs" role="tablist" aria-label={t("news.tabs")}>
        {TABS.map((id) => (
          <button key={id} type="button" role="tab" aria-selected={tab === id} className={`nw-pill${tab === id ? " is-on" : ""}`} onClick={() => setTab(id)}>
            {t(TAB_LABEL[id])}
          </button>
        ))}
      </div>
      {tab === "minecraft" && <MinecraftNews />}
      {tab === "patch" && <PatchNotes />}
      {tab === "flint" && <FlintNews />}
    </div>
  );
}

/**
 * A feed for the page: loads when shown (or on Try again), then reloads quietly whenever the launcher has read the feeds
 * again (shortly after start, then every 30 minutes, mcnews.rs), without a spinner and without wiping what is shown.
 */
function useFeed<T>(load: () => Promise<McFeed<T>>, again: number): FeedLoad<T> {
  const [value, setValue] = useState<FeedLoad<T>>({ state: "loading" });
  useEffect(() => {
    let live = true;
    // Reads can finish out of order: an answer older than the one shown is dropped (review v5, P2-6).
    let asked = 0;
    let applied = 0;
    setValue({ state: "loading" });
    const read = (first: boolean) => {
      const n = ++asked;
      load().then(
        (feed) => {
          if (!live || n < applied) return;
          applied = n;
          setValue((shown) => afterReload(shown, { ok: true, feed }));
        },
        (e) => live && n > applied && setValue((shown) => afterReload(shown, { ok: false, message: errorText(e) }, first)),
      );
    };
    read(true);
    const off = subscribe(MC_NEWS_UPDATED, () => read(false));
    return () => {
      live = false;
      off();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [again]);
  return value;
}

/** The line over a list when it is the saved copy: "Offline. Showing the news Flint saved 2 h ago." */
function OfflineNote({ feed }: { feed: McFeed<unknown> }) {
  const t = useT();
  if (!feed.offline) return null;
  return <p className="nw-offline">{feed.fetchedAt ? t("news.offlineSaved", { time: relativeInSentence(feed.fetchedAt) }) : t("news.offline")}</p>;
}

function Failed({ message, onRetry }: { message: string; onRetry: () => void }) {
  const t = useT();
  return (
    <div className="nw-state" role="alert">
      <h3>{t("news.error")}</h3>
      <p>{message}</p>
      <Button variant="secondary" onClick={onRetry}>
        {t("news.retry")}
      </Button>
    </div>
  );
}

function Loading() {
  return (
    <div className="nw-state is-loading" aria-busy="true">
      <Spinner size={20} />
    </div>
  );
}

/** The patch notes list's shape while it loads: rows of picture and two lines. */
function NotesSkeleton() {
  return (
    <div className="nw-split is-skeleton" aria-busy="true">
      <div className="nw-list">
        {Array.from({ length: 6 }, (_, i) => (
          <div key={i} className="nw-row nw-skel" aria-hidden>
            <span className="nw-row-art" />
            <span className="nw-row-text">
              <span className="nw-skel-line is-title" />
              <span className="nw-skel-line is-short" />
            </span>
          </div>
        ))}
      </div>
    </div>
  );
}

/** The news grid's shape while the feed loads: the lead and one full row, picture then lines, in the surface tone (review
 * v5, P2-10: no card alone on a row). */
function NewsSkeleton() {
  const grid = useRef<HTMLDivElement>(null);
  const columns = gridColumns(useWidth(grid) || 1200, nativeWidth(NEWS_ART, useDpr()));
  return (
    <div ref={grid} className="nw-grid is-skeleton" aria-busy="true" style={{ gridTemplateColumns: `repeat(${columns}, minmax(0, 1fr))` }}>
      {Array.from({ length: 1 + columns }, (_, i) => (
        <div key={i} className={`nw-card nw-skel${i === 0 ? " is-lead" : ""}`} aria-hidden>
          <span className="nw-card-art" />
          <span className="nw-card-text">
            <span className="nw-skel-line is-short" />
            <span className="nw-skel-line is-title" />
            <span className="nw-skel-line" />
            <span className="nw-skel-line is-mid" />
          </span>
        </div>
      ))}
    </div>
  );
}

const day = (date: string) => shortDate(feedDay(date).getTime() / 1000);

/** A picture from the feed. With no picture, or one that can't load, the frame goes too: never an empty slab (review v5,
 * P1-2). The launcher keeps every listed picture on disk, so offline they still show. */
function FeedImage({ src, className }: { src: string | null; className: string }) {
  const [failed, setFailed] = useState(false);
  useEffect(() => setFailed(false), [src]);
  if (!src || failed) return null;
  return (
    <span className={className} aria-hidden>
      <img src={src} alt="" loading="lazy" decoding="async" draggable={false} onError={() => setFailed(true)} />
    </span>
  );
}

// ---------- Minecraft: Java Edition news ----------

function MinecraftNews() {
  const t = useT();
  const [again, setAgain] = useState(0);
  const load = useFeed<McArticle>(() => api.mcNews(), again);
  const grid = useRef<HTMLDivElement>(null);
  const width = useWidth(grid);
  const artMax = nativeWidth(NEWS_ART, useDpr());
  // "More news" shows every article from this one on; its first card then takes the keyboard focus.
  const [allFrom, setAllFrom] = useState<number | null>(null);
  useEffect(() => {
    if (allFrom === null) return;
    const card = grid.current?.querySelectorAll<HTMLElement>(".nw-card:not(.is-lead)")[allFrom];
    if (!card) return;
    if (card.tabIndex < 0) card.tabIndex = -1;
    card.focus();
  }, [allFrom]);
  if (load.state === "loading") return <NewsSkeleton />;
  if (load.state === "error") return <Failed message={load.message} onRetry={() => setAgain((n) => n + 1)} />;
  const { feed } = load;
  const [lead, ...rest] = feed.entries;
  // First NEWS_ROWS full rows (review v5, P2-10: never one card alone on a row); "More news" under the grid shows the
  // rest, so no article is ever out of reach (owner, review v6).
  const columns = gridColumns(width || 1200, artMax);
  const first = Math.min(fullRows(rest.length, columns), columns * NEWS_ROWS);
  const cards = allFrom === null ? rest.slice(0, first) : rest;
  return (
    <>
      <OfflineNote feed={feed} />
      {!lead ? (
        <p className="nw-empty">{t("news.empty")}</p>
      ) : (
        <div ref={grid} className="nw-grid" style={{ gridTemplateColumns: `repeat(${columns}, minmax(0, 1fr))` }}>
          <ArticleCard article={lead} lead />
          {cards.map((a) => (
            <ArticleCard key={a.id} article={a} />
          ))}
        </div>
      )}
      {lead && cards.length < rest.length && (
        <div className="nw-more">
          <Button variant="secondary" onClick={() => setAllFrom(cards.length)}>
            {t("news.more")}
          </Button>
        </div>
      )}
    </>
  );
}

/** One article: its banner, where and when, title, short text and "Read on minecraft.net". The lead's text fills the
 * height of its banner (review v5, P2-9). */
function ArticleCard({ article: a, lead = false }: { article: McArticle; lead?: boolean }) {
  const t = useT();
  const card = useRef<HTMLElement>(null);
  const lines = useLeadLines(card, lead);
  const body = (
    <>
      <FeedImage src={a.image} className="nw-card-art" />
      <span className="nw-card-text">
        <span className="nw-meta">{[a.category && articleSource(a.category), day(a.date)].filter(Boolean).join(" · ")}</span>
        <strong className="nw-card-title">{a.title}</strong>
        {a.text && (
          <span className="nw-card-sum" style={lines ? { WebkitLineClamp: lines } : undefined}>
            {a.text}
          </span>
        )}
        {a.url && (
          <span className="nw-card-more">
            {t("news.readMore")}
            <Icon name="external" size={13} />
          </span>
        )}
      </span>
    </>
  );
  const className = `nw-card${a.url ? " is-link" : ""}${lead ? " is-lead" : ""}`;
  return a.url ? (
    <button ref={card as RefObject<HTMLButtonElement>} type="button" className={className} onClick={() => void api.openExternal(a.url!)}>
      {body}
    </button>
  ) : (
    <article ref={card} className={className}>
      {body}
    </article>
  );
}

/** For the lead card: how many summary lines fit beside its banner (null for other cards, or before it is measured). */
function useLeadLines(card: RefObject<HTMLElement | null>, lead: boolean): number | null {
  const [lines, setLines] = useState<number | null>(null);
  useLayoutEffect(() => {
    const el = card.current;
    if (!lead || !el) return;
    const measure = () => {
      const art = el.querySelector<HTMLElement>(".nw-card-art");
      const text = el.querySelector<HTMLElement>(".nw-card-text");
      const sum = el.querySelector<HTMLElement>(".nw-card-sum");
      if (!art || !text || !sum || getComputedStyle(el).flexDirection !== "row") return setLines(null);
      const style = getComputedStyle(text);
      const others = Array.from(text.children).filter((c) => c !== sum) as HTMLElement[];
      const gap = parseFloat(style.rowGap) || 0;
      const other = others.reduce((h, c) => h + c.offsetHeight, 0) + gap * others.length + parseFloat(style.paddingTop) + parseFloat(style.paddingBottom);
      setLines(leadLines(art.offsetHeight, other, parseFloat(getComputedStyle(sum).lineHeight) || 21));
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(el);
    return () => observer.disconnect();
  }, [card, lead]);
  return lines;
}

// ---------- Java Edition patch notes: the list and the note open beside it ----------

function PatchNotes() {
  const t = useT();
  const [again, setAgain] = useState(0);
  const load = useFeed<McPatchNote>(() => api.mcPatchNotes(), again);
  const [filter, setFilter] = useState<PatchFilter>("all");
  const [open, setOpen] = useState<string | null>(null);
  // Below 1100 px there is room for one column: the list, then the note you click with a Back control (review v5, P1-1).
  const narrow = useMedia("(max-width: 1100px)");
  const root = useRef<HTMLDivElement>(null);
  const listScroll = useRef(0);
  // The row a note was opened from: Back gives it the keyboard focus again (review v6, P2-C).
  const openedFrom = useRef<string | null>(null);
  const notes = useMemo(() => (load.state === "ready" ? filterNotes(load.feed.entries, filter) : []), [load, filter]);
  const picked = notes.find((n) => n.id === open) ?? null;
  const shown = narrow ? picked : (picked ?? notes[0] ?? null);
  const reading = narrow && !!picked;
  const choose = (id: string) => {
    if (narrow) {
      listScroll.current = scroller(root.current)?.scrollTop ?? 0;
      openedFrom.current = id;
    }
    setOpen(id);
  };
  // Opening a note shows it from its top; Back returns to the list where it was.
  useLayoutEffect(() => {
    const page = scroller(root.current);
    if (!narrow || !page) return;
    page.scrollTop = reading ? 0 : listScroll.current;
    // The clicked row is gone while the note shows, so the focus goes to Back; Back hands it back to that row.
    if (reading) root.current?.querySelector<HTMLElement>(".nw-back")?.focus({ preventScroll: true });
    else if (openedFrom.current) {
      root.current?.querySelector<HTMLElement>(`[data-note="${CSS.escape(openedFrom.current)}"]`)?.focus({ preventScroll: true });
      openedFrom.current = null;
    }
  }, [reading, narrow]);
  if (load.state === "loading") return <NotesSkeleton />;
  if (load.state === "error") return <Failed message={load.message} onRetry={() => setAgain((n) => n + 1)} />;
  return (
    <div ref={root}>
      <div className="nw-filters">
        {reading ? (
          <Button variant="secondary" icon="arrowLeft" className="nw-back" onClick={() => setOpen(null)}>
            {t("common.back")}
          </Button>
        ) : (
          <Segmented value={filter} onChange={setFilter} label={t("news.filter")} options={(["all", "release", "snapshot"] as const).map((f) => ({ value: f, label: t(FILTER_LABEL[f]) }))} />
        )}
        <OfflineNote feed={load.feed} />
      </div>
      {notes.length === 0 ? (
        <p className="nw-empty">{t("news.empty")}</p>
      ) : (
        <div className={`nw-split${narrow ? " is-narrow" : ""}`}>
          {!reading && (
          <ul className="nw-list" aria-label={t("news.tab.patch")}>
            {notes.map((n) => (
              <li key={n.id}>
                <button type="button" data-note={n.id} className={`nw-row${!narrow && shown?.id === n.id ? " is-on" : ""}`} aria-current={!narrow && shown?.id === n.id ? "true" : undefined} onClick={() => choose(n.id)}>
                  <FeedImage src={n.image} className="nw-row-art" />
                  <span className="nw-row-text">
                    <strong>{listTitle(n.title)}</strong>
                    <span className="nw-meta">
                      {t(TYPE_LABEL[noteKind(n)])} · {day(n.date)}
                    </span>
                  </span>
                </button>
              </li>
            ))}
          </ul>
          )}
          {shown && <NoteReader key={shown.id} note={shown} />}
        </div>
      )}
    </div>
  );
}

function NoteReader({ note }: { note: McPatchNote }) {
  const t = useT();
  const [again, setAgain] = useState(0);
  const [body, setBody] = useState<{ state: "loading" } | { state: "error"; message: string } | { state: "ready"; note: McPatchNoteBody }>({ state: "loading" });
  useEffect(() => {
    let live = true;
    setBody({ state: "loading" });
    api.mcPatchNote(note.id).then(
      (n) => live && setBody({ state: "ready", note: n }),
      (e) => live && setBody({ state: "error", message: errorText(e) }),
    );
    return () => {
      live = false;
    };
  }, [note.id, again]);
  const sections = body.state === "ready" ? noteSections(body.note.blocks) : [];
  return (
    <article className="nw-reader" aria-label={note.title}>
      {/* The note's picture beside its title, never bigger than Mojang made it, so the text starts on the first screen
          (review v5, P1-4). */}
      <header className="nw-reader-head">
        <FeedImage src={note.image} className="nw-reader-art" />
        <span className="nw-reader-title">
          <span className="nw-meta">
            {t(TYPE_LABEL[noteKind(note)])} · {day(note.date)}
          </span>
          <h2>{note.title}</h2>
        </span>
      </header>
      {body.state === "loading" && <Loading />}
      {body.state === "error" && <Failed message={body.message} onRetry={() => setAgain((n) => n + 1)} />}
      {body.state === "ready" &&
        sections.map((s, i) => (
          <section key={i} className="nw-sec">
            {s.heading && <h3>{s.heading}</h3>}
            {s.parts.map((p, j) =>
              p.kind === "list" ? (
                <ul key={j}>
                  {p.items.map((item, k) => (
                    <li key={k} style={item.depth > 0 ? { marginLeft: item.depth * 18 } : undefined}>
                      {item.text}
                    </li>
                  ))}
                </ul>
              ) : p.kind === "s" ? (
                <h4 key={j}>{p.text}</h4>
              ) : (
                <p key={j}>{p.text}</p>
              ),
            )}
          </section>
        ))}
    </article>
  );
}

// ---------- Flint's own release notes ----------

function FlintNews() {
  const t = useT();
  const [feed, setFeed] = useState<FeedRelease[] | null>(null);
  useEffect(() => {
    let live = true;
    void api
      .news()
      .then((r) => live && setFeed(r.entries))
      .catch(() => undefined);
    return () => {
      live = false;
    };
  }, []);
  const releases = newsReleases(RELEASE_NOTES, feed, 40);
  const points = new Map(RELEASE_NOTES.map((n) => [n.version, n.points]));
  return (
    <ul className="nw-flint">
      {releases.map((note) => {
        const href = releasePage(note);
        return (
          <li key={note.version} className="nw-release">
            <ReleaseArt cover={RELEASE_COVERS[note.version] ?? note.cover} />
            <div className="nw-release-text">
              <span className="nw-meta">
                <strong className="nw-version">{note.version}</strong>
                <span>{shortDate(`${note.date}T12:00:00`)}</span>
              </span>
              <h3>{note.title}</h3>
              {note.summary && <p>{note.summary}</p>}
              {(points.get(note.version)?.length ?? 0) > 0 && (
                <ul>
                  {points.get(note.version)!.map((p, i) => (
                    <li key={i}>{p}</li>
                  ))}
                </ul>
              )}
              {href && (
                <button type="button" className="nw-link" onClick={() => void api.openExternal(href)}>
                  {t("news.readFlint")}
                  <Icon name="external" size={12} />
                </button>
              )}
            </div>
          </li>
        );
      })}
    </ul>
  );
}
