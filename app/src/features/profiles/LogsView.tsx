import { Fragment, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { api, errorText, type LogFile, type Profile } from "../../lib/api";
import { bytes, crashTime, fileTime } from "../../lib/format";
import { useT } from "../../lib/i18n";
import { countEntries, crashDescription, filterLines, parseLog, type LevelFilter } from "../../lib/logLines";
import { useStoreSelect } from "../../lib/store";
import { Button, EmptyState, IconButton, Segmented, Switch } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { Dropdown, useToast } from "../../ui/overlays";

const LOG_ROW = 22;
/** .log-rows' padding (8px above and below): part of its height, so the last line isn't cut off at the bottom. */
const LOG_PAD = 16;
/** How often an open game log is read again while its game runs. */
export const LIVE_MS = 2000;

/** A token long enough that it may need to wrap: a class path, a file path or a URL. */
const LONG = /\S{28,}/;

/**
 * A wrapped line breaks where a reader would: after "." "/" "\\" "$" and before "(" inside long names
 * (net.minecraft.client.SkinTextureDownloader.load(...) never splits mid-word), and a stack frame's "at" stays with its
 * frame. Short lines are returned as they are.
 */
export function breakable(text: string): ReactNode {
  if (!text) return " ";
  const lead = text.replace(/^(\s*)at /, "$1at\u00a0");
  if (!LONG.test(lead)) return lead;
  const parts = lead.split(/(?<=[./\\$])|(?=\()/);
  return parts.map((part, i) => (i === 0 ? part : <Fragment key={i}><wbr />{part}</Fragment>));
}

/** A log the running game is still writing: Minecraft's latest.log and Flint's own launch log. */
export const isLiveLog = (log: LogFile | null) => !!log && log.folder === "logs" && (log.name === "latest.log" || log.name === "flint-launch.log");

/**
 * A profile's logs and crash reports: a file picker over the open file (so the lines get the whole width), its levels
 * coloured, a filter with the warning and error counts, Copy, Save a copy (a local file to send to support; nothing leaves
 * the computer) and Open folder. Long lines wrap under their own start by default; "Wrap lines" off scrolls them sideways. While the game runs, latest.log follows
 * the game ("Live") and keeps to the bottom only while the player is reading the bottom. A crash report opens at the top,
 * where its cause is. The profile's Logs tab and Settings → Game logs share this one view: nothing is uploaded from either.
 */
/** Loading: the tab's own shape at its final size (file row, toolbar, the log's panel with faint lines), so nothing jumps. */
function LogsSkeleton() {
  const t = useT();
  const none = () => undefined;
  return (
    <section className="logs-tab is-skeleton" aria-busy="true">
      <div className="log-view">
        <header className="log-head">
          <span className="log-title">
            <span className="sk sk-pick" />
            <span className="faint">
              <span className="sk sk-text" style={{ width: 200 }} />
            </span>
          </span>
        </header>
        {/* The toolbar itself, unusable until a file is open: the same controls at the same sizes, so nothing moves. */}
        <div className="log-tools" inert>
          <label className="lib-search">
            <Icon name="search" size={15} />
            <input type="search" placeholder={t("workspace.logs.filter")} aria-label={t("workspace.logs.filterLabel")} disabled />
          </label>
          <Segmented
            label={t("workspace.logs.show")}
            value="all"
            onChange={none}
            options={[
              { value: "all", label: t("workspace.logs.level.all") },
              { value: "warn", label: t("workspace.logs.level.warn") },
              { value: "error", label: t("workspace.logs.level.error") },
            ]}
          />
          <span className="log-tools-gap" />
          <label className="log-wrap">
            <span>{t("workspace.logs.wrap")}</span>
            <Switch label={t("workspace.logs.wrap")} checked onChange={none} disabled />
          </label>
          <IconButton icon="refresh" label={t("workspace.logs.reload")} size="sm" disabled />
          <IconButton icon="copy" label={t("workspace.logs.copyAll")} size="sm" disabled />
          <IconButton icon="folder" label={t("workspace.logs.openFolder")} size="sm" disabled />
          <Button size="sm" className="log-save-wide" disabled>
            {t("workspace.logs.saveCopyButton")}
          </Button>
          <IconButton icon="download" className="log-save-narrow" label={t("workspace.logs.saveCopy")} size="sm" disabled />
        </div>
        <div className="log-scroll-wrap">
          <div className="log-scroll">
            {[72, 54, 88, 61, 47, 80, 66, 39, 75, 58, 84, 50].map((w, i) => (
              <span key={i} className="sk sk-line log-sk-row" style={{ width: `${w}%` }} />
            ))}
          </div>
        </div>
      </div>
    </section>
  );
}

export function LogsView({ profile }: { profile: Profile }) {
  const [logs, setLogs] = useState<LogFile[] | null>(null);
  const [open, setOpen] = useState<LogFile | null>(null);
  const [text, setText] = useState<string | null>(null);
  const [filter, setFilter] = useState("");
  const [level, setLevel] = useState<LevelFilter>("all");
  const [revision, setRevision] = useState(0);
  const [tick, setTick] = useState(0);
  const [follow, setFollow] = useState(true);
  const [saving, setSaving] = useState(false);
  const [view, setView] = useState({ top: 0, height: 480 });
  const [wrap, setWrap] = useState(true);
  // Lines wider than the viewer scroll sideways; while more of them is off to the right, its edge fades to say so.
  const [edge, setEdge] = useState({ more: false, right: 0, bottom: 0 });
  const measureEdge = () => {
    const el = scroller.current;
    if (!el) return;
    const next = { more: el.scrollLeft + el.clientWidth < el.scrollWidth - 2, right: el.offsetWidth - el.clientWidth, bottom: el.offsetHeight - el.clientHeight };
    setEdge((e) => (e.more === next.more && e.right === next.right && e.bottom === next.bottom ? e : next));
  };
  useEffect(measureEdge);
  const scroller = useRef<HTMLDivElement>(null);
  // Whether the next change of lines should land at the bottom: a new file, filter or level does; a live read does only
  // while the player is already at the bottom (scrolling up to read stops it).
  const stick = useRef(true);
  const t = useT();
  const toast = useToast();
  const running = useStoreSelect((st) => st.states[profile.id]?.state === "running", Object.is);
  const live = running && follow && isLiveLog(open);

  useEffect(() => {
    void api
      .profileLogs(profile.id)
      .then((l) => {
        setLogs(l);
        setOpen((current) => {
          if (current && l.some((x) => x.name === current.name && x.folder === current.folder)) return current;
          const launchLog = l.find((x) => x.name === "flint-launch.log");
          const latest = l.find((x) => x.folder === "logs" && x.name === "latest.log");
          const crash = l.find((x) => x.kind === "crash" && (!launchLog || (x.modified ?? 0) >= (launchLog.modified ?? 0)));
          // A running game's own log first; after a crash, its report.
          return (running ? latest : null) ?? crash ?? launchLog ?? l[0] ?? null;
        });
      })
      .catch(() => setLogs([]));
    // `running` only picks the first file; a game starting later doesn't move the player off what they opened.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [profile.id, revision]);

  useEffect(() => {
    stick.current = true;
    setText(null);
  }, [open, profile.id, revision]);

  useEffect(() => {
    if (!open) return;
    let alive = true;
    void api
      .readLog(profile.id, open.folder, open.name)
      .then((next) => alive && setText((prev) => (prev === next ? prev : next)))
      .catch((e) => alive && setText(errorText(e)));
    return () => {
      alive = false;
    };
  }, [open, profile.id, revision, tick]);

  // Live: read the file again every two seconds while the game runs and Flint is on screen.
  useEffect(() => {
    if (!live) return;
    const id = window.setInterval(() => {
      if (document.visibilityState === "visible") setTick((n) => n + 1);
    }, LIVE_MS);
    return () => window.clearInterval(id);
  }, [live]);

  const parsed = useMemo(() => (text === null ? null : parseLog(text)), [text]);
  const shown = useMemo(() => (parsed ? filterLines(parsed, level, filter) : null), [parsed, level, filter]);
  const counts = useMemo(() => (parsed ? countEntries(parsed) : { warn: 0, error: 0 }), [parsed]);
  const description = open?.kind === "crash" && text ? crashDescription(text) : null;
  // Logs with timestamps show the time beside each line; others (crash reports) show line numbers instead.
  const timed = useMemo(() => !!parsed?.some((l) => l.time), [parsed]);

  useEffect(() => {
    stick.current = true;
  }, [level, filter]);

  // Newest lines are what matter in a log: start at the bottom, and stay there while following. A crash report is the
  // other way round: its cause ("Description: …" and the exception) is at the top.
  const crashReport = open?.kind === "crash";
  useEffect(() => {
    const el = scroller.current;
    if (!el || !shown || !stick.current) return;
    if (crashReport) {
      el.scrollTop = 0;
      stick.current = false;
    } else el.scrollTop = el.scrollHeight;
  }, [shown, crashReport]);

  useEffect(() => {
    const el = scroller.current;
    if (!el) return;
    const measure = () => setView((v) => (v.height === el.clientHeight ? v : { ...v, height: el.clientHeight }));
    const observer = new ResizeObserver(measure);
    observer.observe(el);
    return () => observer.disconnect();
  }, [logs]);

  const onScroll = () => {
    const el = scroller.current;
    if (!el) return;
    stick.current = el.scrollTop + el.clientHeight >= el.scrollHeight - LOG_ROW;
    setView((v) => (v.top === el.scrollTop && v.height === el.clientHeight ? v : { top: el.scrollTop, height: el.clientHeight }));
    measureEdge();
  };

  const saveCopy = async () => {
    if (!open) return;
    setSaving(true);
    try {
      const saved = await api.saveLog(profile.id, open.folder, open.name);
      if (saved) toast({ tone: "success", title: t("workspace.logs.saved"), body: saved.shortened ? `${saved.path} · ${t("workspace.logs.savedEnd")}` : saved.path });
    } catch (e) {
      toast({ tone: "danger", title: t("workspace.logs.saveFailed"), body: errorText(e) });
    } finally {
      setSaving(false);
    }
  };

  // Files are named the way people say them ("Crash", "Minecraft log"); every row of the list then has the same meta (when,
  // size). Over the open file a crash also says when: its time today ("Crash · 5:45 PM"), else its day ("Crash · Dec 19").
  // The file's own name is the open file's second line.
  const crashWord = t("workspace.logs.crash");
  const logTitle = (l: LogFile) =>
    l.kind === "crash"
      ? crashWord
      : l.name === "latest.log"
        ? t("workspace.logs.minecraftLog")
        : l.name === "flint-launch.log"
          ? t("workspace.logs.launchTitle")
          : l.name;

  if (!logs) return <LogsSkeleton />;
  if (logs.length === 0) return <EmptyState icon="terminal" title={t("workspace.logs.none")} body={t("workspace.logs.noneBody")} />;

  // Unwrapped, only the rows in view (plus a margin) are rendered, so large logs stay smooth. Wrapped rows have no fixed
  // height, so all of them are in the page; the file is at most its last 256 KB, and rows out of view skip layout.
  const total = shown?.length ?? 0;
  const first = wrap ? 0 : Math.max(0, Math.floor(view.top / LOG_ROW) - 30);
  const last = wrap ? total : Math.min(total, Math.ceil((view.top + view.height) / LOG_ROW) + 30);
  const visible = shown ? shown.slice(first, last) : [];
  const key = (l: LogFile) => `${l.folder}/${l.name}`;

  return (
    <section className="logs-tab">
      <div className="log-view">
        <header className="log-head">
          <span className="log-title">
            <Dropdown
              className="log-pick"
              label={t("workspace.logs.files")}
              value={open ? key(open) : ""}
              onChange={(k) => setOpen(logs.find((l) => key(l) === k) ?? null)}
              options={logs.map((l) => ({
                value: key(l),
                label: logTitle(l),
                selected: l.kind === "crash" && l.modified ? t("workspace.logs.crashAt", { time: crashTime(l.modified) }) : undefined,
                hint: [l.modified ? fileTime(l.modified) : null, bytes(l.size), running && isLiveLog(l) ? t("workspace.logs.live") : null].filter(Boolean).join(" · "),
              }))}
            />
            {/* A crash report says what crashed in the file's own row (no separate banner taking the log's lines). */}
            {description ? (
              <span className="log-crash" role="note" title={description}>
                <strong>{t("workspace.logs.crashed")}</strong> {description}
              </span>
            ) : (
              <span className="faint">
                {open?.name} · {t("workspace.logs.tokensHidden")}
              </span>
            )}
          </span>
          {running && isLiveLog(open) && (
            // Live while following; paused, it says so and offers the way back to the newest lines.
            <button
              type="button"
              className={`badge log-live ${live ? "badge-accent" : ""}`}
              aria-pressed={live}
              title={live ? t("workspace.logs.liveHint") : undefined}
              onClick={() => {
                setFollow((f) => !f);
                if (!follow) {
                  stick.current = true;
                  const el = scroller.current;
                  if (el) el.scrollTop = el.scrollHeight;
                }
              }}
            >
              {live ? t("workspace.logs.live") : t("workspace.logs.pausedJump")}
            </button>
          )}
        </header>
        <div className="log-tools">
          <label className="lib-search">
            <Icon name="search" size={15} />
            <input type="search" placeholder={t("workspace.logs.filter")} value={filter} onChange={(e) => setFilter(e.target.value)} aria-label={t("workspace.logs.filterLabel")} />
          </label>
          <Segmented
            label={t("workspace.logs.show")}
            value={level}
            onChange={setLevel}
            options={[
              { value: "all", label: t("workspace.logs.level.all") },
              { value: "warn", label: t("workspace.logs.level.warn"), count: counts.warn },
              { value: "error", label: t("workspace.logs.level.error"), count: counts.error },
            ]}
          />
          <span className="log-tools-gap" />
          <label className="log-wrap" title={t("workspace.logs.wrap")}>
            <span>{t("workspace.logs.wrap")}</span>
            <Switch label={t("workspace.logs.wrap")} checked={wrap} onChange={setWrap} />
          </label>
          <IconButton icon="refresh" label={t("workspace.logs.reload")} size="sm" onClick={() => setRevision((r) => r + 1)} />
          <IconButton
            icon="copy"
            label={t(filter || level !== "all" ? "workspace.logs.copyShown" : "workspace.logs.copyAll")}
            size="sm"
            disabled={!shown?.length}
            onClick={() => {
              const lines = (shown ?? []).map((l) => (l.time ? `[${l.time}] ${l.text}` : l.text)).join("\n");
              void navigator.clipboard
                .writeText(lines)
                .then(() => toast({ tone: "success", title: t("workspace.logs.copied"), body: t("workspace.logs.copiedLines", { count: shown?.length ?? 0 }) }));
            }}
          />
          <IconButton icon="folder" label={t("workspace.logs.openFolder")} size="sm" onClick={() => void api.revealFolder(open?.folder === "crash-reports" ? "profile" : "logs", profile.id)} />
          {/* Named where there's room: what it does (a local file for support) matters more than a few pixels. A narrow
              viewer (under 860 px, a small window) shows it as an icon with the same name, so the tools keep one row. */}
          <Button size="sm" className="log-save-wide" title={t("workspace.logs.saveCopy")} loading={saving} disabled={!open} onClick={() => void saveCopy()}>
            {t("workspace.logs.saveCopyButton")}
          </Button>
          <IconButton icon="download" className="log-save-narrow" label={t("workspace.logs.saveCopy")} size="sm" disabled={!open || saving} onClick={() => void saveCopy()} />
        </div>
        <div className={`log-scroll-wrap ${edge.more && !wrap ? "has-more" : ""}`} style={{ ["--log-bar-right" as string]: `${edge.right}px`, ["--log-bar-bottom" as string]: `${edge.bottom}px` }}>
          <div ref={scroller} className={`log-scroll scroll ${wrap ? "is-wrapped" : ""}`} onScroll={onScroll} role="log" aria-live={live ? "off" : undefined} aria-label={open?.name}>
            {shown === null ? (
              <p className="log-empty">{t("common.loading")}</p>
            ) : total === 0 ? (
              <p className="log-empty">{t(filter || level !== "all" ? "workspace.logs.noMatches" : "workspace.logs.emptyFile")}</p>
            ) : (
              <div className={`log-rows ${timed ? "is-timed" : "is-numbered"}`} style={wrap ? undefined : { height: total * LOG_ROW + LOG_PAD }}>
                <div style={wrap ? undefined : { transform: `translateY(${first * LOG_ROW}px)` }}>
                  {visible.map((l) => (
                    <div key={l.n} className={`log-line lv-${l.level} ${l.stack ? "is-stack" : ""}`}>
                      <span className="log-time">{timed ? l.time ?? "" : l.n}</span>
                      <span className="log-msg">{wrap ? breakable(l.text) : l.text || " "}</span>
                    </div>
                  ))}
                </div>
              </div>
            )}
          </div>
          <span className="log-edge" aria-hidden="true" />
        </div>
      </div>
    </section>
  );
}
