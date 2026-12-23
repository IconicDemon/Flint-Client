import { useEffect, useMemo, useRef, useState } from "react";
import { DAILY_SCHEDULE, dailyWeek, waitText, type DailyWeek, type WeekDay } from "../../lib/dailyWeek";
import { formatLocale, useT } from "../../lib/i18n";
import { type StoreWallet } from "../../lib/storeSync";
import { rewardResetTime } from "../../lib/rewardDay";
import { grouped } from "../../lib/cosmeticsShop";
import { Icon } from "../../ui/Icon";
import { Popover } from "../../ui/overlays";
import { MeritIcon } from "./ShopParts";
import "../../styles/daily.css";

/**
 * The time, every 30 s while the panel is `open` (its countdown) and every minute while closed (the row turns to a new
 * reward day at 4:00 PM Pacific with the page left open). Opening reads it at once, never minutes behind.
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

/** The day of the week that is "today": the claim made today, or the one waiting. */
function todayDay(week: DailyWeek): number | null {
  if (week.today) return [...week.days].reverse().find((d) => d.state === "claimed")?.day ?? null;
  return week.days.find((d) => d.state === "today")?.day ?? null;
}

/** One day of the week: its name, the Merit star and what it gives (day 7 like the others), a check once claimed. */
function DayTile({ d, isToday }: { d: WeekDay; isToday: boolean }) {
  const t = useT();
  const claimed = d.state === "claimed";
  const amount = claimed && d.amount !== null ? d.amount : DAILY_SCHEDULE[d.day - 1];
  const name = isToday ? t("cosm.daily.today") : t("cosm.daily.day", { day: d.day });
  const label = [name, claimed ? t("cosm.daily.claimed") : null, `+${grouped(amount)}`].filter(Boolean).join(", ");
  return (
    <li className={`fd-day is-${d.state} ${isToday ? "is-now" : ""}`} aria-label={label} title={d.state === "next" ? t("cosm.daily.tomorrow") : undefined}>
      <span className="fd-day-name" aria-hidden>
        {name}
      </span>
      <span className="fd-day-art" aria-hidden>
        <MeritIcon size={20} />
      </span>
      <span className="fd-day-amount" aria-hidden>
        +{grouped(amount)}
      </span>
      {claimed && (
        <span className="fd-day-check" aria-hidden>
          <Icon name="check" size={11} />
        </span>
      )}
    </li>
  );
}

/**
 * The daily reward as one text row in the sidebar's Merit card (owner checklist 12-20: no streak chip in the top bar, no
 * bar of pips): "Daily rewards · Ready" or "· in 6 h". It opens the week beside the sidebar: seven day tiles (the Merit
 * star and what each gives), today's state with the time to the next reward, and the local time reward days turn over
 * (4:00 PM Pacific). Rewards are collected in game; the panel says so. The balance and the full history stay in the card.
 */
export function DailyCheckIn({ wallet }: { wallet: StoreWallet | null }) {
  const t = useT();
  const anchor = useRef<HTMLButtonElement>(null);
  const [open, setOpen] = useState(false);
  const now = useMinuteTick(open);
  const week = useMemo(() => dailyWeek(wallet?.ledger, new Date(now)), [wallet, now]);
  if (!wallet) return null;
  const wait = week.nextAt !== null ? waitText(week.nextAt - now) : null;
  // Reward days turn over at 4:00 PM Pacific: the player's own time for it ("4:00 PM"), the same every day.
  const resetTime = rewardResetTime(formatLocale(), now);
  const nowDay = todayDay(week);
  const ready = !week.today;
  const state = ready ? t("cosm.daily.rowReady") : wait ? (wait.hours > 0 ? t("cosm.daily.rowHours", { hours: wait.hours }) : t("cosm.daily.rowMinutes", { minutes: Math.max(1, wait.minutes) })) : t("cosm.daily.rowSoon");
  return (
    <>
      <button ref={anchor} type="button" className={`cz-daily ${open ? "is-open" : ""}`} onClick={() => setOpen((o) => !o)} aria-expanded={open} aria-haspopup="dialog">
        <span className="cz-daily-label">{t("cosm.daily.title")}</span>
        <span className={`cz-daily-state ${ready ? "is-ready" : ""}`}>{state}</span>
      </button>
      <Popover anchor={anchor} open={open} onClose={() => setOpen(false)} label={t("cosm.daily.title")} placement="right" offset={12} className="fd-panel">
        <div className="fd-head">
          <strong>{week.streak > 0 ? t("cosm.daily.streak", { count: week.streak }) : t("cosm.daily.start")}</strong>
          {week.best > 0 && <span>{t("cosm.daily.best", { count: week.best })}</span>}
        </div>

        <ol className="fd-week">
          {week.days.map((d) => (
            <DayTile key={d.day} d={d} isToday={d.day === nowDay} />
          ))}
        </ol>

        <div className={`fd-status ${week.today ? "is-done" : "is-waiting"}`}>
          {week.today ? (
            <>
              <span className="fd-status-icon">
                <Icon name="check" size={14} />
              </span>
              <div>
                <strong>{t("cosm.daily.claimedToday", { amount: grouped(week.todayAmount ?? 0), count: week.todayAmount ?? 0 })}</strong>
                <span>{wait ? t("cosm.daily.nextIn", { hours: wait.hours, minutes: wait.minutes }) : t("cosm.daily.nextSoon")}</span>
              </div>
            </>
          ) : (
            <div>
              <strong>{t("cosm.daily.waiting")}</strong>
              <span>{t("cosm.daily.howTo")}</span>
            </div>
          )}
        </div>

        <p className="fd-reset">{t("cosm.daily.resets", { time: resetTime })}</p>
      </Popover>
    </>
  );
}
