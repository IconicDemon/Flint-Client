import { useEffect, useMemo, useState, type KeyboardEvent } from "react";
import type { Profile } from "../../lib/api";
import { fileTime, playTime, relativeTime } from "../../lib/format";
import { formatLocale, useT } from "../../lib/i18n";
import { playStats, weeklyPlay, type Breakdown, type PlayWeek } from "../../lib/playStats";
import { Button, Segmented } from "../../ui/controls";
import { Dropdown, Modal } from "../../ui/overlays";
import { hasPlay, playHint, playKey, savePlayHint, usePlaySessionsState, type PlayShape } from "./usePlaySessions";

/** Whole hours and minutes, never "null": a stat tile always has a value. */
const duration = (seconds: number) => playTime(seconds) ?? playTime(60)!.replace(/\d+/, "0");

/** Twelve weeks: about a season of play, every bar wide enough to carry its own value. */
const WEEKS = 12;

/** "all", a Minecraft version ("v:1.21.11") or one profile ("p:<id>"). */
type Scope = string;

/**
 * Playtime: how long you've played in Flint, from the one list of play it records (playstats.rs): sessions, plus the play
 * from before 1.0.9 carried over once (one row of its own, counted in the totals but never as sessions or weeks).
 * Everything can be narrowed to one Minecraft version or one profile. Tiles for the headline numbers, the hours of each of
 * the last 12 weeks as labelled bars (weeks start on Monday everywhere; this week in the accent, the others a step quieter;
 * a week's sessions on hover and keyboard focus, and a table for screen readers), and the time by version or by profile as
 * a plain ranked list where there is more than one to rank.
 */
export function PlaytimeDialog({ open, onClose, profiles, initialScope = "all" }: { open: boolean; onClose: () => void; profiles: Profile[]; initialScope?: Scope }) {
  const t = useT();
  // The same sessions the profile cards read (usePlaySessions), so a profile shows one number everywhere.
  const { sessions, failed, newer, retry } = usePlaySessionsState(playKey(profiles), open);
  const [scope, setScope] = useState<Scope>(initialScope);
  const [by, setBy] = useState<"version" | "profile">("version");
  useEffect(() => {
    if (open) setScope(initialScope);
  }, [open, initialScope]);

  const versions = useMemo(() => [...new Set(profiles.map((p) => p.gameVersion))].sort((a, b) => b.localeCompare(a, undefined, { numeric: true })), [profiles]);
  const inScope = useMemo(() => {
    if (scope.startsWith("p:")) return profiles.filter((p) => p.id === scope.slice(2));
    if (scope.startsWith("v:")) return profiles.filter((p) => p.gameVersion === scope.slice(2));
    return profiles;
  }, [profiles, scope]);
  const scopedSessions = useMemo(() => {
    if (!sessions) return null;
    if (scope === "all") return sessions;
    const ids = new Set(inScope.map((p) => p.id));
    return sessions.filter((s) => ids.has(s.profileId));
  }, [sessions, inScope, scope]);
  const stats = useMemo(() => (scopedSessions ? playStats(scopedSessions, inScope) : null), [scopedSessions, inScope]);
  const locale = formatLocale();
  // Monday first in every language: one calendar for everyone, the way Flint counts its weeks.
  const weeks = useMemo(() => (scopedSessions ? weeklyPlay(scopedSessions, Date.now() / 1000, WEEKS, 1) : null), [scopedSessions]);
  // A ranking needs two or more: a grouping with one entry (or none) isn't offered.
  const groupings = stats ? (["version", "profile"] as const).filter((g) => (g === "version" ? stats.byVersion : stats.byProfile).length > 1) : [];
  const shownBy = groupings.includes(by) ? by : groupings[0];
  const list: Breakdown[] = stats && shownBy ? (shownBy === "version" ? stats.byVersion : stats.byProfile) : [];
  const thisWeek = weeks?.[weeks.length - 1];
  const lastWeek = weeks?.[weeks.length - 2];
  const weeklyAverage = weeks ? weeks.reduce((sum, w) => sum + w.seconds, 0) / weeks.length : 0;

  // Bare names under the Profiles and Versions headings; the trigger, which has no heading, says which kind it is.
  const scopes = [
    { value: "all", label: t("profiles.playtime.scope.all") },
    ...profiles.map((p) => ({ value: `p:${p.id}`, label: p.name, selected: t("profiles.playtime.scope.profileItem", { name: p.name }), hint: p.gameVersion, group: t("profiles.playtime.scope.profiles") })),
    ...versions.map((v) => ({ value: `v:${v}`, label: v, selected: t("profiles.playtime.scope.versionItem", { version: v }), group: t("profiles.playtime.scope.versions") })),
  ];
  // Nothing played anywhere yet: no scopes to pick between.
  const anyPlay = !!sessions?.some((s) => s.seconds > 0);
  const empty = !stats || stats.totalSeconds === 0;

  // Remember the shape of all profiles' play, so the next loading state is drawn at the size that will arrive.
  const rows = Math.min(8, list.length);
  const earlier = (stats?.earlierSeconds ?? 0) > 0;
  useEffect(() => {
    if (stats && scope === "all") savePlayHint({ rows, earlier });
  }, [stats, scope, rows, earlier]);
  const skeletonShape = (): PlayShape => {
    const play = hasPlay(sessions, profiles);
    // Narrowed to one profile there is nothing to rank; for all, the last shape, or one row a version when there are two.
    if (!play || initialScope !== "all") return { play, rows: 0, earlier: false };
    const h = playHint();
    return { play, rows: h.rows ?? (versions.length > 1 ? Math.min(8, versions.length) : 0), earlier: h.earlier ?? false };
  };

  return (
    // Pinned to the top, so changing the scope (and so the dialog's height) never moves what you're reading.
    <Modal open={open} onClose={onClose} title={t("profiles.playtime.title")} width={660} className="is-top">
      {!sessions && failed ? (
        // The list couldn't be read after a few tries: say so, with a way to try again, instead of loading forever. Saved by
        // a newer Flint (after going back a version): say that instead; trying again can't help, and new games are kept.
        <div className="playtime-error" role="alert">
          <p>{t(newer ? "profiles.playtime.newerFlint" : "profiles.playtime.loadFailed")}</p>
          {!newer && <Button onClick={retry}>{t("common.tryAgain")}</Button>}
        </div>
      ) : !stats || !weeks ? (
        <PlaytimeSkeleton hint={skeletonShape()} />
      ) : (
        <div className="playtime">
          {anyPlay && (
            <div className="playtime-scope">
              <Dropdown label={t("profiles.playtime.scope.label")} value={scopes.some((s) => s.value === scope) ? scope : "all"} onChange={setScope} options={scopes} />
            </div>
          )}
          <div className="playtime-tiles">
            {/* Every note reads the same way: a word, then its value ("Average 46 min", "Longest 2 h", "Last week 9 h"). A
                tile with nothing to count says "—", never "0 min" next to hours from before 1.0.9. */}
            <Tile label={t("profiles.playtime.total")} value={empty ? "—" : duration(stats.totalSeconds)} note={stats.sessions ? t("profiles.playtime.average", { time: duration(stats.averageSession) }) : undefined} />
            <Tile label={t("profiles.playtime.sessions")} value={stats.sessions ? String(stats.sessions) : "—"} note={stats.sessions ? t("profiles.playtime.longestNote", { time: duration(stats.longestSession) }) : undefined} />
            <Tile label={t("import.table.col.lastPlayed")} value={!empty && stats.lastPlayed ? relativeTime(stats.lastPlayed) : "—"} note={!empty && stats.lastPlayed ? fileTime(stats.lastPlayed) : undefined} />
            <Tile label={t("profiles.playtime.thisWeek")} value={stats.sessions ? duration(thisWeek?.seconds ?? 0) : "—"} note={stats.sessions ? t("profiles.playtime.lastWeek", { time: duration(lastWeek?.seconds ?? 0) }) : undefined} />
          </div>

          {stats.sessions ? (
            <WeeklyChart weeks={weeks} locale={locale} average={weeklyAverage >= 60 ? t("profiles.playtime.weekAverage", { time: duration(weeklyAverage) }) : ""} />
          ) : (
            // No sessions yet: one line instead of twelve empty weeks (hours from before 1.0.9 have no weeks to show).
            <p className="playtime-empty">{t(empty ? "profiles.playtime.empty" : "profiles.playtime.noSessions")}</p>
          )}
          {shownBy && (
            <div className="playtime-section-head">
              {/* One name for the grouping: the switch when there are two, a heading when there is one (audit P2-27). */}
              {groupings.length > 1 ? (
                <Segmented
                  label={t("profiles.playtime.byLabel")}
                  value={shownBy}
                  onChange={setBy}
                  options={[
                    { value: "version", label: t("profiles.playtime.byVersion") },
                    { value: "profile", label: t("profiles.playtime.byProfile") },
                  ]}
                />
              ) : (
                <h3 className="eyebrow">{t(shownBy === "version" ? "profiles.playtime.byVersion" : "profiles.playtime.byProfile")}</h3>
              )}
            </div>
          )}
          {list.length > 0 && (
            <ul className="playtime-list">
              {list.slice(0, 8).map((p) => (
                <li key={p.id}>
                  <strong title={p.name}>{shownBy === "version" ? t("profiles.playtime.scope.versionItem", { version: p.name }) : p.name}</strong>
                  <span className="playtime-list-value">{duration(p.seconds)}</span>
                  <span className="playtime-list-bar" aria-hidden="true">
                    <span style={{ width: `${Math.max(2, (p.seconds / list[0].seconds) * 100)}%` }} />
                  </span>
                  <span className="faint playtime-list-meta">
                    {t("profiles.playtime.sessionsCount", { count: p.sessions })}
                    {p.lastPlayed ? ` · ${relativeTime(p.lastPlayed)}` : ""}
                  </span>
                </li>
              ))}
            </ul>
          )}
          {stats.earlierSeconds > 0 && (
            // Play from before 1.0.9: one row, already inside the totals and the rows above, with no sessions of its own.
            <ul className={`playtime-list playtime-earlier ${list.length ? "has-list" : ""}`}>
              <li>
                <strong>{t("profiles.playtime.earlier")}</strong>
                <span className="playtime-list-value">{duration(stats.earlierSeconds)}</span>
                <span className="faint playtime-list-meta">{t("profiles.playtime.earlierNote")}</span>
              </li>
            </ul>
          )}
          <p className="faint playtime-note">{t("profiles.playtime.note")}</p>
        </div>
      )}
    </Modal>
  );
}

/**
 * Loading: the dialog's own markup at its final size. The words that don't depend on the play (tile names, the chart
 * heading, "This week", the note) are written as they will be; only the numbers are grey bars, each one line of its text
 * tall, so nothing moves when they arrive. The scope menu and the ranked rows follow the last loaded shape (playHint).
 */
function PlaytimeSkeleton({ hint }: { hint: PlayShape }) {
  const t = useT();
  const bar = (width: string | number) => <span className="sk sk-text" style={{ width }} />;
  return (
    <div className="playtime is-skeleton" aria-busy="true">
      {hint.play && (
        <div className="playtime-scope">
          <span className="sk sk-trigger" />
        </div>
      )}
      <div className="playtime-tiles">
        {(["profiles.playtime.total", "profiles.playtime.sessions", "import.table.col.lastPlayed", "profiles.playtime.thisWeek"] as const).map((k) => (
          <div key={k} className="playtime-tile">
            <span className="faint">{t(k)}</span>
            <strong>{bar("55%")}</strong>
            {hint.play && <span className="faint playtime-tile-note">{bar("70%")}</span>}
          </div>
        ))}
      </div>
      {hint.play ? (
        <div className="weekly">
          <div className="playtime-section-head">
            <h3 className="eyebrow">{t("profiles.playtime.activity")}</h3>
            <span className="faint">{bar(150)}</span>
          </div>
          <div className="weekly-bars">
            {Array.from({ length: WEEKS }, (_, i) => (
              <div key={i} className={`weekly-col ${i === WEEKS - 1 ? "is-now" : ""}`}>
                <span className="weekly-value">{bar(26)}</span>
                <span className="weekly-track">
                  <span className="sk weekly-bar" style={{ height: `${28 + ((i * 37) % 55)}%` }} />
                </span>
                <span className="weekly-date">{i === WEEKS - 1 ? t("profiles.playtime.thisWeek") : (WEEKS - 1 - i) % 2 === 0 ? bar(30) : ""}</span>
              </div>
            ))}
          </div>
        </div>
      ) : (
        <p className="playtime-empty">{bar(240)}</p>
      )}
      {hint.rows > 0 && (
        <>
          <div className="playtime-section-head">
            <span className="sk sk-seg" />
          </div>
          <ul className="playtime-list">
            {Array.from({ length: hint.rows }, (_, i) => (
              <li key={i}>
                <strong>{bar(120)}</strong>
                <span className="playtime-list-value">{bar(36)}</span>
                <span className="playtime-list-bar">
                  <span className="sk" style={{ width: `${Math.max(12, 86 - i * 22)}%` }} />
                </span>
                <span className="faint playtime-list-meta">{bar(110)}</span>
              </li>
            ))}
          </ul>
        </>
      )}
      {hint.earlier && (
        <ul className={`playtime-list playtime-earlier ${hint.rows ? "has-list" : ""}`}>
          <li>
            <strong>{t("profiles.playtime.earlier")}</strong>
            <span className="playtime-list-value">{bar(36)}</span>
            <span className="faint playtime-list-meta">{t("profiles.playtime.earlierNote")}</span>
          </li>
        </ul>
      )}
      <p className="faint playtime-note">{t("profiles.playtime.note")}</p>
    </div>
  );
}

function Tile({ label, value, note }: { label: string; value: string; note?: string }) {
  return (
    <div className="playtime-tile">
      <span className="faint">{label}</span>
      <strong>{value}</strong>
      {note && <span className="faint playtime-tile-note">{note}</span>}
    </div>
  );
}

/**
 * Hours per week: a bar for each week, oldest on the left, its value written above it and its first day under it (every
 * other week, so the dates never crowd; this week is named). Bars share one scale, from the busiest week. Hovering or
 * arrowing to a week lights its column, and the line beside the heading says that week's date and sessions in place of
 * the weekly average; screen readers get the same as a table.
 */
function WeeklyChart({ weeks, locale, average }: { weeks: PlayWeek[]; locale: string; average: string }) {
  const t = useT();
  const [active, setActive] = useState<number | null>(null);
  const dateName = useMemo(() => new Intl.DateTimeFormat(locale, { month: "short", day: "numeric" }), [locale]);
  const most = Math.max(...weeks.map((w) => w.seconds));
  const last = weeks.length - 1;
  const label = (i: number) => (i === last ? t("profiles.playtime.thisWeek") : (last - i) % 2 === 0 ? dateName.format(new Date(weeks[i].start * 1000)) : "");
  const read = active !== null ? weeks[active] : null;

  const onKey = (e: KeyboardEvent<HTMLDivElement>) => {
    const step = e.key === "ArrowLeft" ? -1 : e.key === "ArrowRight" ? 1 : 0;
    if (!step) return;
    e.preventDefault();
    setActive((i) => Math.min(last, Math.max(0, (i ?? last) + step)));
  };

  return (
    <div className="weekly">
      <div className="playtime-section-head">
        <h3 className="eyebrow">{t("profiles.playtime.activity")}</h3>
        <span className="faint" role="status">
          {read ? `${t("profiles.playtime.weekOf", { date: dateName.format(new Date(read.start * 1000)) })} · ${t("profiles.playtime.sessionsCount", { count: read.sessions })}` : average}
        </span>
      </div>
      <div
        className="weekly-bars"
        role="group"
        tabIndex={0}
        aria-label={t("profiles.playtime.chartLabel")}
        onKeyDown={onKey}
        onFocus={() => setActive((i) => i ?? last)}
        onBlur={() => setActive(null)}
        onPointerLeave={() => setActive(null)}
      >
        {weeks.map((w, i) => (
          <div key={w.start} className={`weekly-col ${i === last ? "is-now" : ""} ${active === i ? "is-active" : ""}`} onPointerEnter={() => setActive(i)} aria-hidden="true">
            <span className="weekly-value">{w.seconds >= 60 ? duration(w.seconds) : ""}</span>
            <span className="weekly-track">
              <span className={`weekly-bar ${w.seconds < 60 ? "is-empty" : ""}`} style={{ height: w.seconds >= 60 && most ? `${Math.max(3, (w.seconds / most) * 100)}%` : undefined }} />
            </span>
            <span className="weekly-date">{label(i)}</span>
          </div>
        ))}
      </div>
      <table className="sr-only">
        <caption>{t("profiles.playtime.chartLabel")}</caption>
        <tbody>
          {weeks.map((w) => (
            <tr key={w.start}>
              <th scope="row">{t("profiles.playtime.weekOf", { date: dateName.format(new Date(w.start * 1000)) })}</th>
              <td>{w.seconds >= 60 ? duration(w.seconds) : t("profiles.playtime.none")}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
