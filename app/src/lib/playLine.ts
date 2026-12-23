import { playTime, relativeInSentence, shortDate } from "./format.ts";
import type { Translate } from "./i18n.ts";
import { profilePlay, type PlaySession, type ProfileTime } from "./playStats.ts";

/** Timestamps are Unix seconds. Dates before 2020 can only come from a missing or corrupt record, so they aren't shown. */
const sane = (seconds: number | null | undefined) => (seconds && seconds > 1_577_836_800 ? seconds : null);

/**
 * The profile card's line under its name: "Playing now · 86 hours in all" while its game runs, "Played 2 hours ago · 86
 * hours in all" after, from the same list as the Playtime dialog (profilePlay), so the two always read the same hours.
 */
export function playLine(p: ProfileTime & { createdAt?: number }, t: Translate, sessions: PlaySession[] | null, running: boolean, now = Date.now() / 1000): string {
  const play = profilePlay(p, sessions ?? []);
  const total = sessions ? playTime(play.seconds, true) : null;
  if (running) return total ? t("profiles.history.playingTotal", { total }) : t("profiles.history.playing");
  const played = sane(play.lastPlayed);
  if (played && total) return t("profiles.history.playedTotal", { when: relativeInSentence(played, now), total });
  if (played) return t("profiles.history.played", { when: relativeInSentence(played, now) });
  const created = sane(p.createdAt);
  if (!created) return t("profiles.history.never");
  // Today reads as time ("Created 3 hours ago"), like every other today in Flint; older days as a date.
  const today = new Date(created * 1000).toDateString() === new Date(now * 1000).toDateString();
  return t("profiles.history.created", { date: today ? relativeInSentence(created, now) : shortDate(created) });
}
