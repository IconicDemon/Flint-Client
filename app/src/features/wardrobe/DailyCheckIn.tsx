import { useEffect, useMemo, useRef, useState } from "react";
import { dailyWeek, waitText, type WeekDay } from "../../lib/dailyWeek";
import { useT } from "../../lib/i18n";
import type { StoreWallet } from "../../lib/storeSync";
import { grouped } from "../../lib/cosmeticsShop";
import { Icon } from "../../ui/Icon";
import { Popover } from "../../ui/overlays";
import { MeritIcon } from "./ShopParts";
import "../../styles/daily.css";

/** A small flame, for the streak (the same mark the game's Daily Rewards window wears). */
function Flame({ size = 16 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden className="fd-flame">
      <path
        fill="currentColor"
        d="M12.6 2.2c.4 3-1.2 4.6-2.7 6.2C8.4 10 7 11.6 7 14.2a5 5 0 0 0 10 0c0-1.7-.7-3-1.5-4 .1 1.4-.4 2.5-1.4 3 .3-3.3-.8-7.6-1.5-11ZM12 21.5c-3.6 0-6.5-2.9-6.5-6.6 0-3.4 1.9-5.4 3.4-7 1.4-1.6 2.6-2.8 2.2-5.4L11 1l1.8.6c3.6 1.2 6.7 6.4 6.7 11.3v1.3c0 4.1-3.4 7.3-7.5 7.3Z"
      />
    </svg>
  );
}

/**
 * The time, every 30 s while the panel is `open` (its countdown) and every minute while closed (the chip turns to a new
 * day at midnight with the page left open). Opening reads it at once, never minutes behind.
 */
function useMinuteTick(open: boolean): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    setNow(Date.now());
    const id = window.setInterval(() => setNow(Date.now()), open ? 30_000 : 60_000);
    return () => window.clearInterval(id);
  }, [open]);
  return now;
}

function DayTile({ d }: { d: WeekDay }) {
  const t = useT();
  return (
    <li className={`fd-day is-${d.state} ${d.bonus ? "is-bonus" : ""}`}>
      {d.state === "today" ? <span className="fd-tab">{t("cosm.daily.today")}</span> : d.bonus && d.state !== "claimed" ? <span className="fd-tab is-gold">{t("cosm.daily.bonus")}</span> : null}
      {d.state === "claimed" && (
        <span className="fd-tick" aria-label={t("cosm.daily.claimed")}>
          <Icon name="check" size={10} />
        </span>
      )}
      <span className="fd-day-name">{t("cosm.daily.day", { day: d.day })}</span>
      <span className="fd-day-art" aria-hidden>
        {d.bonus && <Icon name="crown" size={14} />}
        <span className="fd-day-merits">
          {d.bonus && <MeritIcon size={16} />}
          <MeritIcon size={d.bonus ? 26 : 22} />
          {d.bonus && <MeritIcon size={16} />}
        </span>
      </span>
      <span className={`fd-pill ${d.amount === null && !d.bonus ? "is-blank" : ""}`}>{d.amount !== null ? `+${grouped(d.amount)}` : d.bonus ? t("cosm.daily.bonus") : "+0"}</span>
    </li>
  );
}

/**
 * The daily check-in beside the Merit balance, in the game's Daily Rewards look: the week's seven pips (claimed in the
 * accent, today's waiting, day 7 gold and wider) with the streak; a click opens the panel with the week as tiles, the
 * streak and the best streak, today's state and the time to the next reward. Rewards are collected in game; the panel says
 * so and links the Merit history. From the Store wallet's history (`daily_reward` entries); nothing until it has loaded.
 */
export function DailyCheckIn({ wallet, onOpenHistory }: { wallet: StoreWallet | null; onOpenHistory: () => void }) {
  const t = useT();
  const anchor = useRef<HTMLButtonElement>(null);
  const [open, setOpen] = useState(false);
  const now = useMinuteTick(open);
  const week = useMemo(() => dailyWeek(wallet?.ledger, new Date(now)), [wallet, now]);
  if (!wallet) return null;
  const claimedCount = week.days.filter((d) => d.state === "claimed").length;
  const fill = `${(Math.max(0, claimedCount - 1) / 6) * 100}%`;
  const wait = week.nextAt !== null ? waitText(week.nextAt - now) : null;
  return (
    <>
      <button
        ref={anchor}
        type="button"
        className={`fd-chip ${week.today ? "is-done" : "is-waiting"}`}
        onClick={() => setOpen((o) => !o)}
        aria-expanded={open}
        title={t("cosm.daily.tooltip")}
      >
        <span className="fd-pips" aria-hidden>
          {week.days.map((d) => (
            <i key={d.day} className={`is-${d.state} ${d.bonus ? "is-bonus" : ""}`} />
          ))}
        </span>
        <span className="fd-chip-text">
          <strong>
            <Flame size={13} />
            {week.streak > 0 ? t("cosm.daily.streak", { count: week.streak }) : t("cosm.daily.title")}
          </strong>
          <span>{week.today ? t("cosm.daily.collected", { amount: grouped(week.todayAmount ?? 0) }) : t("cosm.daily.collectInGame")}</span>
        </span>
      </button>
      <Popover anchor={anchor} open={open} onClose={() => setOpen(false)} label={t("cosm.daily.title")} placement="bottom-end" className="fd-panel">
        <div className="fd-head">
          <span className={`fd-flame-tile ${week.streak > 0 ? "is-lit" : ""}`}>
            <Flame size={22} />
          </span>
          <div className="fd-head-text">
            <strong>{week.streak > 0 ? t("cosm.daily.streak", { count: week.streak }) : t("cosm.daily.start")}</strong>
            {week.best > 0 && (
              <span>
                <Icon name="crown" size={12} /> {t("cosm.daily.best", { count: week.best })}
              </span>
            )}
          </div>
        </div>
        <ol className="fd-week">
          {week.days.map((d) => (
            <DayTile key={d.day} d={d} />
          ))}
        </ol>
        <div className="fd-track" aria-hidden>
          <span style={{ width: claimedCount > 0 ? fill : "0%" }} />
          {week.days.map((d) => (
            <i key={d.day} className={d.state === "claimed" ? "is-on" : ""} />
          ))}
        </div>
        <div className={`fd-status ${week.today ? "is-done" : "is-waiting"}`}>
          {week.today ? (
            <>
              <Icon name="check" size={15} />
              <div>
                <strong>{t("cosm.daily.collected", { amount: grouped(week.todayAmount ?? 0) })}</strong>
                <span>
                  {wait ? t("cosm.daily.nextIn", { hours: wait.hours, minutes: wait.minutes }) : t("cosm.daily.nextSoon")}
                </span>
              </div>
            </>
          ) : (
            <>
              <span className="fd-dot" aria-hidden />
              <div>
                <strong>{t("cosm.daily.waiting")}</strong>
                <span>{t("cosm.daily.howTo")}</span>
              </div>
            </>
          )}
        </div>
        <button type="button" className="fd-history" onClick={() => { setOpen(false); onOpenHistory(); }}>
          <Icon name="history" size={14} />
          {t("cosm.daily.history")}
        </button>
      </Popover>
    </>
  );
}
