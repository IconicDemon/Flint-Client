import { useEffect, useMemo, useState, type CSSProperties } from "react";
import { api, type Profile } from "../../lib/api";
import { playTime, shortDate } from "../../lib/format";
import { useT } from "../../lib/i18n";
import { playStats, type PlaySession } from "../../lib/playStats";
import { Button, Spinner } from "../../ui/controls";
import { Modal } from "../../ui/overlays";

/** Inline layout on the theme's own tokens: the dialog adds no stylesheet of its own. */
const TILES: CSSProperties = { display: "grid", gridTemplateColumns: "repeat(4, minmax(0, 1fr))", gap: 8, marginBottom: 18 };
const TILE: CSSProperties = { padding: "10px 12px", borderRadius: "var(--r-md)", background: "var(--surface-2)", boxShadow: "inset 0 0 0 1px var(--line)" };
const TILE_VALUE: CSSProperties = { display: "block", fontSize: 18, fontWeight: 650, color: "var(--fg)", fontVariantNumeric: "tabular-nums" };
const HEADING: CSSProperties = { margin: "0 0 8px", fontSize: 12, fontWeight: 600 };
const CHART_HEIGHT = 72;

/** Whole hours and minutes, never "null": a stat tile always has a value. */
const duration = (seconds: number) => playTime(seconds) ?? playTime(60)!.replace(/\d+/, "0");

/**
 * Playtime: how long you've played in Flint, from the sessions it records (playstats.rs) and each profile's own total.
 * Tiles for the headline numbers, the last 14 days as one-colour bars (each with its value on hover and for screen
 * readers), and the profiles by time played as a plain list.
 */
export function PlaytimeDialog({ open, onClose, profiles }: { open: boolean; onClose: () => void; profiles: Profile[] }) {
  const t = useT();
  const [sessions, setSessions] = useState<PlaySession[] | null>(null);
  useEffect(() => {
    if (!open) return;
    let live = true;
    void api
      .playSessions()
      .then((s) => live && setSessions(s))
      .catch(() => live && setSessions([]));
    return () => {
      live = false;
    };
  }, [open]);
  const stats = useMemo(() => (sessions ? playStats(sessions, profiles) : null), [sessions, profiles]);
  const peak = stats ? Math.max(1, ...stats.recent.map((d) => d.seconds)) : 1;

  return (
    <Modal
      open={open}
      onClose={onClose}
      title={t("profiles.playtime.title")}
      width={560}
      footer={
        <Button variant="ghost" onClick={onClose} data-autofocus>
          {t("common.close")}
        </Button>
      }
    >
      {!stats ? (
        <div className="ws-loading">
          <Spinner />
        </div>
      ) : (
        <>
          <div style={TILES}>
            <Tile label={t("profiles.playtime.total")} value={duration(stats.totalSeconds)} />
            <Tile label={t("profiles.playtime.sessions")} value={String(stats.sessions)} />
            <Tile label={t("profiles.playtime.streak")} value={t("profiles.playtime.days", { count: stats.streak })} note={t("profiles.playtime.best", { count: stats.bestStreak })} />
            <Tile label={t("profiles.playtime.longest")} value={duration(stats.longestSession)} note={stats.sessions ? t("profiles.playtime.average", { time: duration(stats.averageSession) }) : undefined} />
          </div>

          <h3 className="eyebrow" style={HEADING}>
            {t("profiles.playtime.recent")}
          </h3>
          <div role="list" aria-label={t("profiles.playtime.recent")} style={{ display: "flex", alignItems: "flex-end", gap: 2, height: CHART_HEIGHT, borderBottom: "1px solid var(--line)", marginBottom: 4 }}>
            {stats.recent.map((d) => {
              const label = `${shortDate(d.day)}: ${d.seconds ? duration(d.seconds) : t("profiles.playtime.none")}`;
              return (
                <span key={d.day} role="listitem" aria-label={label} title={label} style={{ flex: 1, height: "100%", display: "flex", alignItems: "flex-end" }}>
                  <span
                    style={{
                      width: "100%",
                      height: d.seconds ? Math.max(3, Math.round((d.seconds / peak) * CHART_HEIGHT)) : 0,
                      borderRadius: "4px 4px 0 0",
                      background: "var(--accent)",
                    }}
                  />
                </span>
              );
            })}
          </div>
          <p className="faint" style={{ display: "flex", justifyContent: "space-between", margin: "0 0 18px", fontSize: 12 }}>
            <span>{shortDate(stats.recent[0].day)}</span>
            <span>{t("profiles.playtime.today")}</span>
          </p>

          <h3 className="eyebrow" style={HEADING}>
            {t("profiles.playtime.byProfile")}
          </h3>
          {stats.byProfile.length === 0 ? (
            <p className="faint">{t("profiles.playtime.empty")}</p>
          ) : (
            <ul style={{ listStyle: "none", margin: 0, padding: 0, display: "grid", gap: 8 }}>
              {stats.byProfile.slice(0, 8).map((p) => (
                <li key={p.id} style={{ display: "grid", gridTemplateColumns: "minmax(0, 1fr) auto", gap: "4px 12px" }}>
                  <strong style={{ overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap", fontWeight: 550 }} title={p.name}>
                    {p.name}
                  </strong>
                  <span className="faint" style={{ fontVariantNumeric: "tabular-nums" }}>
                    {duration(p.seconds)}
                  </span>
                  <span aria-hidden="true" style={{ gridColumn: "1 / -1", height: 4, borderRadius: 4, background: "var(--surface-3)" }}>
                    <span style={{ display: "block", height: "100%", borderRadius: 4, width: `${Math.max(2, (p.seconds / stats.byProfile[0].seconds) * 100)}%`, background: "var(--accent)" }} />
                  </span>
                </li>
              ))}
            </ul>
          )}
          <p className="faint" style={{ margin: "16px 0 0", fontSize: 12 }}>
            {t("profiles.playtime.note")}
          </p>
        </>
      )}
    </Modal>
  );
}

function Tile({ label, value, note }: { label: string; value: string; note?: string }) {
  return (
    <div style={TILE}>
      <span className="faint" style={{ fontSize: 12 }}>
        {label}
      </span>
      <span style={TILE_VALUE}>{value}</span>
      {note && (
        <span className="faint" style={{ fontSize: 11 }}>
          {note}
        </span>
      )}
    </div>
  );
}
