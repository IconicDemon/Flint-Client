import { Fragment, useState, type ReactNode } from "react";
import { useT } from "../../lib/i18n";
import { compactCount, motdLines, pingBars, smoothed, type Community, type MotdSpan, type ServerEntry, type ServerStatus } from "../../lib/servers";
import { Icon } from "../../ui/Icon";
import { Tooltip } from "../../ui/overlays";

/**
 * A server's icon: the live favicon, else the one its Multiplayer list saved, else the last one it sent (`kept`, so a
 * server that's down keeps its own picture), else its initial on a plain tile.
 */
export function ServerIcon({ entry, status, kept, size }: { entry: ServerEntry; status?: ServerStatus; kept?: string; size: number }) {
  const src = status?.favicon ?? entry.icon ?? kept;
  const [broken, setBroken] = useState(false);
  if (src && !broken) {
    return (
      <img
        className="sv-icon"
        src={src}
        alt=""
        width={size}
        height={size}
        style={{ width: size, height: size }}
        onError={() => setBroken(true)}
        draggable={false}
      />
    );
  }
  return (
    <span
      className="sv-icon sv-icon-letter"
      style={{ width: size, height: size, fontSize: Math.round(size * 0.42) }}
      aria-hidden
    >
      {entry.name.trim().charAt(0).toUpperCase() || "?"}
    </span>
  );
}

/**
 * The server's message of the day on one line, in its own colours (its two lines joined by a dot, cut with an ellipsis);
 * `fallback` when it has no visible text. The colours were made for the game's dark list: on a light theme each is
 * deepened towards the text colour, and on a dark theme the near-black ones are lifted, so every colour keeps its hue and
 * stays readable. Obfuscated runs (the game's scrambling noise) are left out (lib/servers.ts motdLines).
 */
export function Motd({ spans, fallback = null }: { spans: MotdSpan[]; fallback?: ReactNode }) {
  const lines = motdLines(spans);
  if (lines.length === 0) return <>{fallback}</>;
  const plain = lines.map((runs) => runs.map((r) => r.text).join("")).join(" · ");
  return (
    <p className="sv-motd" title={plain}>
      {lines.map((runs, li) => (
        <Fragment key={li}>
          {li > 0 && "\u2002·\u2002"}
          {runs.map((s, i) => (
            <span
              key={i}
              className={[s.color && "has-c", s.color && isDim(s.color) && "is-dim"].filter(Boolean).join(" ") || undefined}
              style={
                {
                  "--c": s.color ?? undefined,
                  fontWeight: s.bold ? 700 : undefined,
                  fontStyle: s.italic ? "italic" : undefined,
                  textDecoration: [s.underlined && "underline", s.strikethrough && "line-through"].filter(Boolean).join(" ") || undefined,
                } as React.CSSProperties
              }
            >
              {s.text}
            </span>
          ))}
        </Fragment>
      ))}
    </p>
  );
}

/** A colour too dark to read on a dark theme (the game's black, dark blue, dark grey). */
function isDim(color: string): boolean {
  const m = /^#([0-9a-f]{6})$/i.exec(color);
  if (!m) return false;
  const n = parseInt(m[1], 16);
  const [r, g, b] = [(n >> 16) & 255, (n >> 8) & 255, n & 255].map((v) => {
    const c = v / 255;
    return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b < 0.09;
}

/** Five signal bars and the round trip in milliseconds. */
export function Ping({ ms }: { ms: number | null | undefined }) {
  const t = useT();
  const bars = pingBars(ms);
  const tone = bars >= 4 ? "good" : bars === 3 ? "fair" : "slow";
  return (
    <span className={`sv-ping is-${tone}`} aria-label={ms != null ? t("servers.ping", { ms: Math.round(ms) }) : undefined}>
      <span className="sv-bars" aria-hidden>
        {[1, 2, 3, 4, 5].map((b) => (
          <i key={b} className={b <= bars ? "is-on" : undefined} style={{ height: 3 + b * 2 }} />
        ))}
      </span>
      {ms != null && <span className="sv-ping-ms">{t("servers.ping", { ms: Math.round(ms) })}</span>}
    </span>
  );
}

/** Players online with the live dot ("33.2K online"); the full count and the maximum in the tooltip. */
export function Players({ status }: { status: ServerStatus }) {
  const t = useT();
  if (status.playersOnline == null) return null;
  const exact = new Intl.NumberFormat(t.locale).format(status.playersOnline);
  const label = status.playersMax
    ? t("servers.playersOf", {
        players: exact,
        max: new Intl.NumberFormat(t.locale).format(status.playersMax),
      })
    : t("servers.players", { players: exact });
  return (
    <Tooltip label={label}>
      <span className="sv-players">
        <span className="sv-live" aria-hidden />
        <strong>{compactCount(status.playersOnline, t.locale)}</strong>
        <span className="sv-players-label">{t("servers.online")}</span>
      </span>
    </Tooltip>
  );
}

/** The average rating and, when signed in, the player's own stars (only while ratings are on). */
export function Rating({ community, onRate, name }: { community?: Community; onRate?: (stars: number) => void; name: string }) {
  const t = useT();
  const [hover, setHover] = useState(0);
  if (!community) return null;
  const shown = hover || community.mine || 0;
  return (
    <span className="sv-rating">
      {community.rating != null && (
        <Tooltip label={t("servers.rated", { rating: community.rating.toFixed(1) })}>
          <span className="sv-rating-avg">
            <Icon name="starFill" size={13} />
            {community.rating.toFixed(1)}
            <span className="faint">({community.ratings})</span>
          </span>
        </Tooltip>
      )}
      {onRate && (
        <span className={`sv-stars ${community.mine ? "is-rated" : ""}`} role="radiogroup" aria-label={t("servers.rate", { name })} onMouseLeave={() => setHover(0)}>
          {[1, 2, 3, 4, 5].map((n) => (
            <button
              key={n}
              type="button"
              role="radio"
              className={n <= shown ? "is-on" : undefined}
              aria-checked={community.mine === n}
              aria-label={String(n)}
              onMouseEnter={() => setHover(n)}
              onClick={() => onRate(n)}
            >
              <Icon name={n <= shown ? "starFill" : "star"} size={13} />
            </button>
          ))}
        </span>
      )}
    </span>
  );
}

/** Players over the last week as a small line, six hours a point, ending in a live dot (only while history is on). */
export function Trend({ community }: { community?: Community }) {
  const t = useT();
  // Six-hour averages on a scale from zero: the week's shape at its true size (a day's quiet hours don't look like the
  // server emptying), drawn as a smooth curve.
  const points = smoothed(community?.history ?? [], 6);
  if (points.length < 2) return null;
  const w = 96;
  const h = 26;
  const max = Math.max(1, ...points.map((p) => p.players));
  const xy = points.map((p, i) => [(i / (points.length - 1)) * w, Math.min(h - 1, Math.max(1, h - 1 - (p.players / max) * (h - 4)))]);
  const f = (n: number) => n.toFixed(1);
  const d = xy
    .map(([px, py], i) => {
      if (!i) return `M${f(px)},${f(py)}`;
      // Catmull-Rom through the neighbours, as cubic Bézier control points.
      const [ax, ay] = xy[i - 2] ?? xy[i - 1];
      const [bx, by] = xy[i - 1];
      const [cx, cy] = xy[i + 1] ?? [px, py];
      return `C${f(bx + (px - ax) / 6)},${f(by + (py - ay) / 6)} ${f(px - (cx - bx) / 6)},${f(py - (cy - by) / 6)} ${f(px)},${f(py)}`;
    })
    .join(" ");
  return (
    <svg className="sv-trend" width={w} height={h} viewBox={`0 0 ${w} ${h}`} role="img" aria-label={t("servers.trend")}>
      <path d={`${d} L${w},${h} L0,${h} Z`} className="sv-trend-fill" />
      <path d={d} className="sv-trend-line" />
      <circle cx={w} cy={xy[xy.length - 1][1]} r={2.4} className="sv-trend-end" />
    </svg>
  );
}
