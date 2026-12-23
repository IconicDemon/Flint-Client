import assert from "node:assert/strict";
import { test } from "node:test";
import { dailyWeek } from "./dailyWeek.ts";
import { rewardDay, rewardDayAt, rewardDayLabel, rewardDayStart, rewardResetTime, shiftRewardDay } from "./rewardDay.ts";

// Intl may put a narrow no-break space before "PM"; the tests compare plain spaces.
const plain = (text: string) => text.replace(/\s/g, " ");
const localDate = (iso: string, timeZone: string) =>
  new Intl.DateTimeFormat("en-US", { month: "short", day: "numeric", timeZone }).format(new Date(iso));

test("claims at 3:59 PM and 4:01 PM Pacific on one local date are two reward days, labelled apart", () => {
  // Dec 13, 2026 in California (PST, UTC-8): 3:59 PM is still reward day Dec 13, 4:01 PM is already Dec 14.
  const before = { delta: 5, balanceAfter: 5, reason: "daily_reward", createdAt: "2026-12-13T23:59:00Z" };
  const after = { delta: 5, balanceAfter: 10, reason: "daily_reward", createdAt: "2026-12-14T00:01:00Z" };
  // The same local date there (what the history showed: two "Dec 13" rows)...
  assert.equal(localDate(before.createdAt, "America/Los_Angeles"), "Dec 13");
  assert.equal(localDate(after.createdAt, "America/Los_Angeles"), "Dec 13");
  // ...but two reward days, so two different labels.
  assert.equal(rewardDay(before), "2026-12-13");
  assert.equal(rewardDay(after), "2026-12-14");
  assert.equal(rewardDayLabel(rewardDay(before)!, "en-US"), "Dec 13, 2026");
  assert.equal(rewardDayLabel(rewardDay(after)!, "en-US"), "Dec 14, 2026");
  // And the week counts them as two days in a row: a 2-day streak, today's collected, the next at 4:00 PM Pacific.
  const w = dailyWeek([after, before], new Date("2026-12-14T00:30:00Z"));
  assert.equal(w.streak, 2);
  assert.equal(w.today, true);
  assert.deepEqual(w.days.slice(0, 3).map((d) => d.state), ["claimed", "claimed", "next"]);
  assert.equal(w.nextAt, Date.UTC(2026, 11, 15, 0, 0, 0));
});

test("a reward day is the Store's reward_date when it sends one, else the reward day open when the claim was made", () => {
  assert.equal(rewardDay({ rewardDate: "2026-12-13", createdAt: "2026-12-14T00:01:00Z" }), "2026-12-13");
  assert.equal(rewardDay({ rewardDate: "13/12/2026", createdAt: "2026-12-14T00:01:00Z" }), "2026-12-14");
  assert.equal(rewardDay({ createdAt: "2026-12-14T08:01:00+09:00" }), "2026-12-13");
  assert.equal(rewardDay({ createdAt: "not a date" }), null);
  assert.equal(rewardDay({}), null);
  assert.equal(shiftRewardDay("2026-03-01", -1), "2026-02-28");
  assert.equal(shiftRewardDay("2026-12-31", 1), "2027-01-01");
});

test("the daily reset is the next 4:00 PM Pacific, shown in the player's own time", () => {
  const now = Date.UTC(2026, 11, 14, 1, 0, 0);
  assert.equal(plain(rewardResetTime("en-US", now, "America/Los_Angeles")), "4:00 PM");
  assert.equal(plain(rewardResetTime("en-US", now, "America/New_York")), "7:00 PM");
  assert.equal(plain(rewardResetTime("en-GB", now, "Europe/London")), "00:00");
  assert.equal(plain(rewardResetTime("de-DE", now, "Europe/Berlin")), "01:00");
  // In summer it is still 4:00 PM in California (PDT, UTC-7): 23:00 UTC, so midnight in London (BST) and 1:00 in Berlin.
  const summer = Date.UTC(2026, 6, 1, 12, 0, 0);
  assert.equal(plain(rewardResetTime("en-US", summer, "America/Los_Angeles")), "4:00 PM");
  assert.equal(plain(rewardResetTime("en-GB", summer, "Europe/London")), "00:00");
  assert.equal(plain(rewardResetTime("de-DE", summer, "Europe/Berlin")), "01:00");
  assert.equal(plain(rewardResetTime("ja-JP", summer, "Asia/Tokyo")), "08:00");
  // Just before the turn it is the one coming up; just after, the next day's.
  assert.equal(plain(rewardResetTime("en-US", Date.UTC(2026, 6, 1, 22, 59), "America/Los_Angeles")), "4:00 PM");
  assert.equal(plain(rewardResetTime("en-US", Date.UTC(2026, 6, 1, 23, 1), "America/Los_Angeles")), "4:00 PM");
});

test("winter: a reward day runs 4:00 PM to 4:00 PM Pacific (PST, 00:00 UTC)", () => {
  assert.equal(rewardDayAt(Date.UTC(2026, 0, 15, 23, 59, 59)), "2026-01-15");
  assert.equal(rewardDayAt(Date.UTC(2026, 0, 16, 0, 0, 0)), "2026-01-16");
  assert.equal(rewardDayStart("2026-01-16"), Date.UTC(2026, 0, 16, 0, 0, 0));
  // A morning claim in California belongs to the day that opened the afternoon before.
  assert.equal(rewardDay({ createdAt: "2026-01-16T09:00:00-08:00" }), "2026-01-16");
});

test("summer: still 4:00 PM Pacific (PDT, 23:00 UTC), not 00:00 UTC", () => {
  assert.equal(rewardDayAt(Date.UTC(2026, 6, 1, 22, 59, 59)), "2026-07-01");
  assert.equal(rewardDayAt(Date.UTC(2026, 6, 1, 23, 0, 0)), "2026-07-02");
  assert.equal(rewardDayStart("2026-07-02"), Date.UTC(2026, 6, 1, 23, 0, 0));
  // 23:30 UTC is the next reward day already, though it is the same UTC date.
  assert.equal(rewardDay({ createdAt: "2026-07-01T23:30:00Z" }), "2026-07-02");
});

test("the spring change day (Mar 8, 2026): the day that opens on it is 23 hours long", () => {
  // Reward day Mar 8 opens Mar 7, 4:00 PM PST (00:00 UTC Mar 8); Mar 9 opens Mar 8, 4:00 PM PDT (23:00 UTC Mar 8).
  assert.equal(rewardDayStart("2026-03-08"), Date.UTC(2026, 2, 8, 0, 0, 0));
  assert.equal(rewardDayStart("2026-03-09"), Date.UTC(2026, 2, 8, 23, 0, 0));
  assert.equal(rewardDayStart("2026-03-09") - rewardDayStart("2026-03-08"), 23 * 3_600_000);
  assert.equal(rewardDayAt(Date.UTC(2026, 2, 8, 9, 30)), "2026-03-08"); // 1:30 AM PST, before the clocks jump
  assert.equal(rewardDayAt(Date.UTC(2026, 2, 8, 22, 59)), "2026-03-08"); // 3:59 PM PDT
  assert.equal(rewardDayAt(Date.UTC(2026, 2, 8, 23, 0)), "2026-03-09"); // 4:00 PM PDT
  assert.equal(plain(rewardResetTime("en-US", Date.UTC(2026, 2, 8, 12, 0), "America/Los_Angeles")), "4:00 PM");
});

test("the autumn change day (Nov 1, 2026): the day that opens on it is 25 hours long", () => {
  // Reward day Nov 1 opens Oct 31, 4:00 PM PDT (23:00 UTC); Nov 2 opens Nov 1, 4:00 PM PST (00:00 UTC Nov 2).
  assert.equal(rewardDayStart("2026-11-01"), Date.UTC(2026, 9, 31, 23, 0, 0));
  assert.equal(rewardDayStart("2026-11-02"), Date.UTC(2026, 10, 2, 0, 0, 0));
  assert.equal(rewardDayStart("2026-11-02") - rewardDayStart("2026-11-01"), 25 * 3_600_000);
  assert.equal(rewardDayAt(Date.UTC(2026, 10, 1, 8, 30)), "2026-11-01"); // 1:30 AM PDT, the first one
  assert.equal(rewardDayAt(Date.UTC(2026, 10, 1, 9, 30)), "2026-11-01"); // 1:30 AM PST, the second one
  assert.equal(rewardDayAt(Date.UTC(2026, 10, 1, 23, 59)), "2026-11-01"); // 3:59 PM PST
  assert.equal(rewardDayAt(Date.UTC(2026, 10, 2, 0, 0)), "2026-11-02"); // 4:00 PM PST
  assert.equal(plain(rewardResetTime("en-US", Date.UTC(2026, 10, 1, 12, 0), "America/Los_Angeles")), "4:00 PM");
});

test("claims at 3 PM and 5 PM Pacific on one calendar date are two reward days, in winter and in summer", () => {
  // Dec 13 (PST): the owner's duplicate "Dec 13" rows.
  const decAt3 = { createdAt: "2026-12-13T15:00:00-08:00" };
  const decAt5 = { createdAt: "2026-12-13T17:00:00-08:00" };
  assert.equal(rewardDay(decAt3), "2026-12-13");
  assert.equal(rewardDay(decAt5), "2026-12-14");
  assert.notEqual(rewardDayLabel(rewardDay(decAt3)!, "en-US"), rewardDayLabel(rewardDay(decAt5)!, "en-US"));
  // Jul 10 (PDT): 5 PM is 00:00 UTC Jul 11, 3 PM is 22:00 UTC Jul 10. Under a UTC-day rule 4:30 PM would have been Jul 10.
  assert.equal(rewardDay({ createdAt: "2026-07-10T15:00:00-07:00" }), "2026-07-10");
  assert.equal(rewardDay({ createdAt: "2026-07-10T16:30:00-07:00" }), "2026-07-11");
  assert.equal(rewardDay({ createdAt: "2026-07-10T17:00:00-07:00" }), "2026-07-11");
  // The Store's reward_date still wins when it is sent.
  assert.equal(rewardDay({ rewardDate: "2026-07-10", createdAt: "2026-07-10T17:00:00-07:00" }), "2026-07-10");
});
