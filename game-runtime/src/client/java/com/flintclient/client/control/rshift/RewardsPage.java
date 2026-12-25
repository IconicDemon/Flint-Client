package com.flintclient.client.control.rshift;

import com.flintclient.client.control.feature.DailyRewards;
import com.flintclient.client.control.store.RewardDay;
import com.flintclient.client.control.store.RewardsClient;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.MaskAtlas;
import com.flintclient.client.render.MeritIcon;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.Wrap;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsSound;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The Daily Rewards window's content ({@link DailyRewardsScreen}), 1.0.9 v2 (designs 14-rewards-v2 and 15-rewards-states-v2):
 * one glass dialog over the dimmed game or the menu artwork, with
 * <ul>
 * <li>a header: the real Flint mark in the theme's colours (no tile behind it, lost streak or not), "Daily rewards" (or
 * "Start a new streak"), the streak and the best on one line ("Claimed +15 today" once claimed), the Merit balance
 * (a quiet chip with the Merit mark that opens the Flint Store) and the close button;</li>
 * <li>the week as seven tall tiles: the day, the Merit mark (the pixel star, whole multiples of its 23 pixels) and "+N";
 * claimed days recessed in the well with a check on the label's line and secondary words (their stars stay full colour), today bordered in the accent, tomorrow with a firmer 1 px border once
 * today is claimed, day 7 like
 * the others ("+40" says it is the bonus). The tiles alone show the week's progress (no bar). No glows, washes, gold fills or
 * second accent anywhere (owner rules 12-20; the Merit's own art is its only gold): flat neutral surfaces, 1 px lines, the
 * theme's accent only on today;</li>
 * <li>a footer: when reward days turn over in the player's own time ({@link RewardDay}) and the one action, the words
 * "Claim N Merits", or the wait for the next reward in plain words ("Next reward in 21 hr 14 min"), or why a claim was refused.</li>
 * </ul>
 * Amounts are the server's week (5, 5, 10, 15, 20, 25, 40; day 8 starts a new week). Loading shows still blocks in the same
 * places; without rewards (offline, no account, paused, no Store account, not in this version) the body says why and, where
 * trying again can help, offers Retry. A claim plays the confirm cue: the claimed day's tick fades in (160 ms) and the balance
 * counts up (Reduce motion: the swap and the count only); a failed claim plays the error cue.
 * Colours, fonts and icons come from the kit ({@code ui.kit.ds}); sizes are units (1 unit = 2 design px at GUI scale 2) and
 * the dialog narrows to the window (1280 × 720 and 854 × 480 at GUI 2 included).
 */
final class RewardsPage extends Node {
	static final int DAYS = 7;
	// ---------- sizes (units) ----------
	private static final float CARD_MAX_W = 520;
	private static final float EDGE = Ds.S32;
	private static final float PAD = Ds.S32;
	private static final float PAD_TOP = 14;
	private static final float RADIUS = 10;
	/** The header's height (the mark's place), and the Flint mark's height in it. */
	private static final float EMBLEM = 32;
	private static final float MARK_H = 20;
	/** From the header's top to the tiles' top. */
	private static final float HEAD_H = 47;
	private static final float TILE_H = 92;
	private static final float TILE_H_MIN = 70;
	private static final float TILE_GAP = 6;
	private static final float TILE_R = 7;
	/** The Merit mark at 2× its 23 pixels at GUI 2 (46 px). */
	private static final float STAR_UNITS = 23;
	/** A claimed day's tick, in units: big enough to read as a check at 1080 (not a caret), centred on the label's capitals. */
	private static final float CHECK = 9;
	/** From a tile's right edge to its check's, past the corner's curve ({@link #TILE_R}). */
	static final float CHECK_INSET = Ds.S8;
	/** The day label's middle, from the tile's top (the check sits on that line). */
	private static final float LABEL_CY = 12.5F;
	/** From the tiles' bottom to the footer's rule, the rule to the footer's middle, the rule to the dialog's bottom. */
	private static final float RULE_GAP = 18;
	private static final float FOOT_CY = 21;
	private static final float FOOT_H = 44.5F;
	private static final float FOOT_RIGHT = 14.5F;
	private static final float CHIP_H = 18;
	private static final float EMPTY_TEXT_W = 300;
	private static final long RETRY_SHOW_MILLIS = 2500;
	private static final int CHECK_MILLIS = 160;
	/** Where the card sits in the free height: a little above the middle, as the design places it (261 px of 633 at 1080p). */
	private static final float PLACE_Y = 0.41F;

	/** A day tile's surface: a step lighter than the card on the dark themes (#191515 on #151112); the card's own on Ice Cream. */
	private static int tileFill(boolean light) {
		return light ? DsTheme.SURFACE_1 : DsTheme.over(DsTheme.SURFACE_1, DsTheme.alpha(DsTheme.FG, 0.025F));
	}

	private final DailyRewards rewards = DailyRewards.get();
	// ---------- text (made once, set when it changes) ----------
	private final TextLine title = DsType.line(DsType.HEADLINE, "Daily rewards");
	private final TextLine subLead = DsType.line(DsType.STRONG, "");
	private final TextLine subDot = DsType.line(DsType.BODY, "·");
	private final TextLine subTail = DsType.line(DsType.BODY, "");
	private final TextLine resets = DsType.line(DsType.BODY, "");
	/** The empty and error states' words, a step over the kit's TITLE and BODY so three lines don't sit small in the dialog. */
	private static final com.flintclient.client.render.FontFace EMPTY_TITLE =
		com.flintclient.client.render.ScaledFont.exact(com.flintclient.client.render.FlintFonts.KIT_SEMIBOLD, 10.5F);
	private static final com.flintclient.client.render.FontFace EMPTY_BODY =
		com.flintclient.client.render.ScaledFont.exact(com.flintclient.client.render.FlintFonts.KIT_REGULAR, 8.5F);
	private final TextLine emptyTitle = DsType.line(EMPTY_TITLE, "");
	private final Wrap emptyText = new Wrap(EMPTY_BODY, "");
	private final TextLine[] dayNames = new TextLine[DAYS];
	private final TextLine[] dayAmounts = new TextLine[DAYS];
	// ---------- controls ----------
	private final DsIconButton close;
	private final BalanceChip chip;
	private final DsButton claim;
	private final WaitPill wait;
	private final DsButton retry;
	// ---------- what is shown ----------
	private long shownBalance = Long.MIN_VALUE;
	private int shownStreak = Integer.MIN_VALUE;
	private int shownBest = Integer.MIN_VALUE;
	private int shownLost = -1;
	private int shownFirstDay = -1;
	private int shownNextDay = -1;
	/** Today's reward not taken yet (claimable, or a claim refused for now): the week shows "Today" on its day. */
	private boolean shownOpen;
	private long shownSeconds = -1;
	private int shownReward = -1;
	private int shownClaimed = -1;
	private @Nullable String shownRefusal;
	private long resetsForMinute = Long.MIN_VALUE;
	private DailyRewards.@Nullable State shownState;
	private long retriedAt = Long.MIN_VALUE / 2;
	/** The ink of the header's second line after the streak: the best, today's claim, day 7, or why the week restarted. */
	private int tailInk;
	private boolean bonusReady;
	// ---------- the claim moment ----------
	private int seenClaims;
	private int seenFailures;
	private int momentDay = -1;
	private final DsMotion.Tween stamp = new DsMotion.Tween(1);
	// ---------- layout ----------
	private float cardX;
	private float cardY;
	private float cardW;
	private float cardH;
	private float emblemX;
	private float emblemY;
	private float textX;
	private float titleCY;
	private float subCY;
	private float tilesX;
	private float tilesTop;
	private float tileW;
	private float tileH;
	private float ruleY;
	private float footCY;

	RewardsPage(Runnable onClose) {
		for (int i = 0; i < DAYS; i++) {
			dayNames[i] = DsType.line(DsType.LABEL, "Day " + (i + 1));
			dayAmounts[i] = DsType.line(DsType.TITLE, "");
		}
		close = add(new DsIconButton(DsIcon.X, "Close", onClose));
		chip = add(new BalanceChip());
		claim = add(new DsButton("Claim", DsButton.Kind.PRIMARY, this::claimNow).size(DsButton.Size.LG));
		claim.name("Claim daily reward");
		wait = add(new WaitPill());
		retry = add(new DsButton("Retry", DsButton.Kind.PRIMARY, this::retryNow));
		seenClaims = rewards.claims();
		rewards.update(System.currentTimeMillis());
		refresh(System.currentTimeMillis());
	}

	private void claimNow() {
		rewards.claim(System.currentTimeMillis());
	}

	private void retryNow() {
		retriedAt = Clock.millis();
		rewards.retry(System.currentTimeMillis());
	}

	// ---------- layout ----------

	@Override
	protected void layout() {
		Canvas m = measure();
		cardW = Math.max(1, Math.min(CARD_MAX_W, w - 2 * EDGE));
		// A short window gives the tiles less height first, never the header or the footer.
		float fixed = PAD_TOP + HEAD_H + RULE_GAP + FOOT_H;
		tileH = Math.max(TILE_H_MIN, Math.min(TILE_H, h - EDGE - fixed));
		cardH = fixed + tileH;
		cardX = x + (w - cardW) / 2;
		cardY = y + Math.max(EDGE / 2, (h - cardH) * PLACE_Y);

		emblemX = cardX + PAD;
		emblemY = cardY + PAD_TOP;
		textX = emblemX + MaskAtlas.markWidth(m.px(MARK_H)) / (float) m.unitScale() + Ds.S12;
		titleCY = emblemY + 10.5F;
		subCY = emblemY + 24;

		float rowW = cardW - 2 * PAD;
		tilesX = cardX + PAD;
		tileW = Math.max(1, (rowW - (DAYS - 1) * TILE_GAP) / DAYS);
		tilesTop = emblemY + HEAD_H;
		float tilesBottom = tilesTop + tileH;
		ruleY = tilesBottom + RULE_GAP;
		footCY = ruleY + FOOT_CY;

		float headCY = emblemY + EMBLEM / 2;
		float cs = close.prefWidth();
		close.setBounds(cardX + cardW - PAD - cs + Ds.S8, headCY - cs / 2, cs, cs);
		float chipW = chip.prefWidth();
		// A pill as tall as the design's, taller only where its Merit is 46 px (from 2560x1440 up) with room around it.
		float chipH = Math.max(CHIP_H, chip.meritUnits(measure()) + Ds.S4);
		chip.setBounds(close.x() - Ds.S12 - chipW, headCY - chipH / 2, chipW, chipH);

		float right = cardX + cardW - FOOT_RIGHT;
		float bw = Math.min(rowW * 0.6F, claim.prefWidth());
		claim.setBounds(right - bw, footCY - Ds.H_LG / 2, bw, Ds.H_LG);
		float ww = Math.min(rowW * 0.6F, wait.prefWidth());
		wait.setBounds(right - ww, footCY - Ds.H_LG / 2, ww, Ds.H_LG);

		float inner = cardW - 2 * PAD;
		float emptyH = emptyHeight(m, inner);
		float emptyTop = tilesTop + (ruleY - tilesTop - emptyH) / 2;
		float rw = retry.prefWidth();
		retry.setBounds(cardX + cardW / 2 - rw / 2, emptyTop + emptyH - Ds.H_MD, rw, Ds.H_MD);
	}

	private float emptyHeight(Canvas c, float inner) {
		return DsType.lineHeight(EMPTY_TITLE) + Ds.S4 + emptyText.height(c, Math.min(EMPTY_TEXT_W, inner)) + Ds.S16 + Ds.H_MD;
	}

	private float tileX(int i) {
		return tilesX + i * (tileW + TILE_GAP);
	}

	/** The middle of a tile's star, from the tile's height (48.5 of its 92 units in the design). */
	private float starCY() {
		return tilesTop + tileH * 0.527F;
	}

	// ---------- state ----------

	/** Remakes the texts whose numbers changed, shows the controls the state has, and notices a claim's outcome. */
	private void refresh(long now) {
		RewardsClient.Rewards data = rewards.rewards();
		DailyRewards.State state = rewards.state();
		boolean can = data != null && rewards.claimable(now);
		boolean busy = data != null && rewards.claiming();
		String refusal = data == null ? null : rewards.refusal(now);

		// The claim's outcome: the confirm cue once its Merits are in, the error cue when it came back without them.
		int claims = rewards.claims();
		if (claims != seenClaims) {
			seenClaims = claims;
			momentDay = rewards.claimedDay();
			if (DsMotion.reduced()) {
				stamp.snap(1);
			} else {
				stamp.snap(0);
				stamp.to(1, CHECK_MILLIS);
			}
			DsSound.confirm();
		}
		// Only a claim that came back without Merits (refused, or no answer); "already claimed" is no error.
		int failures = rewards.claimFailures();
		if (failures != seenFailures) {
			seenFailures = failures;
			DsSound.error();
		}

		if (state != shownState) {
			shownState = state;
			sayWithout(state);
		}
		long value = data == null ? -1 : rewards.shownBalance(now);
		if (value != shownBalance) {
			shownBalance = value;
			chip.amount.set(String.format(Locale.ROOT, "%,d", Math.max(0, value)));
			chip.word.set(merits(Math.max(0, value)));
			invalidate();
		}
		chip.setVisible(data != null);
		claim.setVisible(data != null && (can || busy));
		claim.loading(busy);
		wait.setVisible(data != null && !(can || busy));
		retry.setVisible(data == null && retryable(state));
		retry.loading(Clock.millis() - retriedAt < RETRY_SHOW_MILLIS);
		if (data == null) {
			return;
		}

		List<RewardsClient.Day> track = data.track();
		int first = track.isEmpty() ? 1 : track.get(0).day();
		// While a claim is refused for now, today's reward is still today's (not taken): its day keeps "Today" and the accent.
		boolean open = can || refusal != null;
		if (first != shownFirstDay || data.nextDay() != shownNextDay || open != shownOpen) {
			shownFirstDay = first;
			shownNextDay = data.nextDay();
			shownOpen = open;
			for (int i = 0; i < DAYS; i++) {
				RewardsClient.Day day = i < track.size() ? track.get(i) : null;
				dayNames[i].set(day == null ? "" : dayLabel(day.day(), data.nextDay(), open));
				dayAmounts[i].set(day == null ? "" : "+" + day.reward());
			}
			invalidate();
		}
		bonusReady = can && weekDay(data.nextDay()) == DAYS;
		boolean lost = streakLost(data.streak(), data.best(), can);
		boolean justNow = rewards.claims() > 0 && rewards.claimedDay() == data.streak();
		int claimed = can || refusal != null ? 0 : claimedToday(data, justNow ? rewards.claimedReward() : 0);
		int lostKey = (lost ? 1 : 0) | (bonusReady ? 2 : 0);
		if (data.streak() != shownStreak || data.best() != shownBest || lostKey != shownLost || claimed != shownClaimed) {
			shownStreak = data.streak();
			shownBest = data.best();
			shownLost = lostKey;
			shownClaimed = claimed;
			title.set(lost ? "Start a new streak" : "Daily rewards");
			subLead.set(lost ? "" : streakHeadline(data.streak()));
			if (lost) {
				subTail.set("You missed a day, so the week starts again · " + bestText(data.best()));
				tailInk = DsTheme.TEXT_2;
			} else if (claimed > 0) {
				subTail.set("Claimed +" + claimed + " today");
				tailInk = DsTheme.TEXT_2;
			} else if (bonusReady) {
				subTail.set("The week's big reward is ready");
				tailInk = DsTheme.TEXT_2;
			} else if (data.best() <= 0) {
				subTail.set("Claim today for day 1");
				tailInk = DsTheme.TEXT_2;
			} else {
				subTail.set(bestText(data.best()));
				tailInk = DsTheme.TEXT_2;
			}
			invalidate();
		}
		if (data.nextReward() != shownReward) {
			shownReward = data.nextReward();
			claim.setLabel(claimLabel(data.nextReward()));
			invalidate();
		}
		if (refusal != null) {
			if (!refusal.equals(shownRefusal)) {
				shownRefusal = refusal;
				shownSeconds = -1;
				wait.icon = DsIcon.INFO_CIRCLE;
				wait.text.set(refusalShort(refusal));
				wait.tooltip(refusalText(refusal));
				invalidate();
			}
		} else {
			if (shownRefusal != null) {
				shownRefusal = null;
				wait.icon = DsIcon.CLOCK;
				wait.tooltip(WaitPill.WAITING);
				invalidate();
			}
			long seconds = rewards.untilNext(now) / 1000;
			if (seconds != shownSeconds) {
				// Its width only changes when the hours gain or lose a digit.
				boolean wider = shownSeconds < 0 || Long.toString(seconds / 3600).length() != Long.toString(shownSeconds / 3600).length();
				shownSeconds = seconds;
				wait.text.set(waitText(seconds * 1000));
				if (wider) {
					invalidate();
				}
			}
		}
		if (now / 60_000 != resetsForMinute) {
			resetsForMinute = now / 60_000;
			resets.set(resetsText(RewardDay.resetTime(data == null ? null : data.rewardDate(), now)));
		}
	}

	/** Why there are no rewards to show: the empty state's title and line. */
	private void sayWithout(DailyRewards.State state) {
		String what;
		String why;
		switch (state) {
			case NO_ACCOUNT -> {
				what = "Rewards need a Microsoft account";
				why = "Sign in with Microsoft in the Flint app, then play with that account.";
			}
			case OFFLINE -> {
				what = "Can't reach Flint right now";
				why = "Check your connection. Flint also tries again by itself.";
			}
			case PAUSED -> {
				String reason = rewards.closedReason();
				if ("locked".equals(reason)) {
					what = "Rewards are on hold for this account";
					why = "Contact Flint support if you think this is a mistake.";
				} else if ("account_too_new".equals(reason)) {
					what = "Rewards open a little later for new accounts";
					why = "Keep playing and check back in a few days.";
				} else {
					what = "Daily rewards are paused";
					why = "They'll be back soon. Try again in a little while.";
				}
			}
			case STORE_ACCOUNT -> {
				what = "Sign in to the Flint Store first";
				why = "Sign in once on the Store page in the Flint app, then check again.";
			}
			case UNAVAILABLE -> {
				what = "Daily rewards aren't in this version";
				why = "Update Flint to collect Merits every day.";
			}
			default -> {
				what = "";
				why = "";
			}
		}
		emptyTitle.set(what);
		emptyText.set(why);
		retry.setLabel(state == DailyRewards.State.STORE_ACCOUNT ? "Check again" : "Retry");
		invalidate();
	}

	/** Whether asking again can help in {@code state} (Retry is offered). */
	static boolean retryable(DailyRewards.State state) {
		return state == DailyRewards.State.OFFLINE || state == DailyRewards.State.PAUSED || state == DailyRewards.State.STORE_ACCOUNT;
	}

	// ---------- drawing ----------

	@Override
	protected void paint(Canvas c) {
		long now = System.currentTimeMillis();
		rewards.update(now);
		refresh(now);
		RewardsClient.Rewards data = rewards.rewards();

		// The dialog: glass over the game.
		DsPaint.elevation(c, cardX, cardY, cardW, cardH, RADIUS, 3);
		DsPaint.surface(c, cardX, cardY, cardW, cardH, RADIUS, DsTheme.alpha(DsTheme.SURFACE_1, 0.97F), DsTheme.LINE);

		paintHeader(c, data);
		if (data != null) {
			paintWeek(c, data);
			paintFooter(c);
		} else if (rewards.state() == DailyRewards.State.LOADING) {
			paintLoading(c);
		} else {
			paintWithout(c);
		}
	}

	/** The header: the Flint mark, the title, the streak line (the Merit chip and the close button are children). */
	private void paintHeader(Canvas c, RewardsClient.@Nullable Rewards data) {
		// The real Flint mark in the theme's colours on the card itself: no tile, no outline, never greyed (owner 12-20).
		int markH = c.px(MARK_H);
		c.mark(c.px(emblemX), c.px(emblemY + EMBLEM / 2) - markH / 2, markH, 1);

		float right = (chip.visible() ? chip.x() : close.x()) - Ds.S16;
		float room = Math.max(0, right - textX);
		DsPaint.text(c, title, textX, titleCY, room, DsTheme.TEXT);
		if (data == null) {
			return;
		}
		float tx = textX;
		if (!subLead.text().isEmpty()) {
			float lw = Math.min(room, DsPaint.width(c, subLead));
			DsPaint.text(c, subLead, tx, subCY, room, DsTheme.TEXT_2);
			tx += lw + Ds.S8;
			DsPaint.text(c, subDot, tx, subCY, Math.max(0, right - tx), DsTheme.TEXT_4);
			tx += DsPaint.width(c, subDot) + Ds.S8;
		}
		DsPaint.text(c, subTail, tx, subCY, Math.max(0, right - tx), tailInk);
	}

	/** The week: seven tiles (they alone show the progress: no bar). */
	private void paintWeek(Canvas c, RewardsClient.Rewards data) {
		List<RewardsClient.Day> track = data.track();
		int count = Math.min(DAYS, track.size());
		boolean can = shownOpen;
		for (int i = 0; i < count; i++) {
			paintTile(c, data, track.get(i), i, can);
		}
	}

	private void paintTile(Canvas c, RewardsClient.Rewards data, RewardsClient.Day day, int i, boolean can) {
		boolean done = data.streak() > 0 && day.day() <= data.streak();
		boolean today = can && day.day() == data.nextDay();
		boolean next = !can && day.day() == data.nextDay();
		boolean light = DsTheme.light();
		float tx = tileX(i);
		float ty = tilesTop;
		float cx = tx + tileW / 2;
		int x0 = c.px(tx);
		int y0 = c.px(ty);
		int pw = c.px(tx + tileW) - x0;
		int ph = c.px(ty + tileH) - y0;
		int r = Math.min(c.px(TILE_R), Math.min(pw, ph) / 2);
		if (today) {
			DsPaint.surface(c, tx, ty, tileW, tileH, TILE_R, tileFill(light), 0);
		} else {
			// A claimed day sits recessed in the kit's well (muted, a step below the days to come), without touching its star.
			DsPaint.surface(c, tx, ty, tileW, tileH, TILE_R, done ? DsTheme.WELL : tileFill(light), next ? DsTheme.LINE_STRONG : DsTheme.LINE);
		}
		if (today) {
			// Today (its state): a 1.5 px accent border on the flat tile, nothing around it.
			int b = Math.max(1, Math.round(c.unitScale() * 0.75F));
			c.ring(x0, y0, pw, ph, r, b, DsTheme.ACCENT);
		}

		// The day, at the top.
		int labelInk = today ? DsTheme.ACCENT_TEXT : DsTheme.TEXT_2;
		DsPaint.textCentered(c, dayNames[i], cx, ty + LABEL_CY, tileW - Ds.S8, labelInk);

		// The Merit mark, the owner's pixel star pixel for pixel in its own colours on every day (never dimmed or tinted).
		MeritIcon.draw(c, c.px(cx), c.px(starCY()), MeritIcon.crispStar(c.px(starUnits())), 0xFFFFFFFF);

		// The amount, at the bottom: secondary ink once claimed.
		int amountInk = done ? DsTheme.TEXT_2 : today ? DsTheme.ACCENT_TEXT : DsTheme.TEXT;
		DsPaint.textCentered(c, dayAmounts[i], cx, ty + tileH - 9, tileW - Ds.S8, amountInk);

		// A claimed day's tick on the label's line, inset from the corner, in secondary ink (it fades in at the claim, with a small scale).
		if (done) {
			float in = day.day() == momentDay ? Math.clamp(stamp.value(), 0, 1) : 1;
			float before = c.opacity();
			c.setOpacity(before * in);
			float size = CHECK * (0.85F + 0.15F * in);
			// On the day label's line, well inside the tile's rounded corner (8 units in from its right edge) at every size.
			DsIcons.drawCentered(c, DsIcon.CHECK, tx + tileW - CHECK_INSET - CHECK / 2, ty + LABEL_CY, size, DsTheme.TEXT_2);
			c.setOpacity(before);
		}
	}

	/** The mark's size here: 2× at GUI 2 (whole multiples only). */
	private float starUnits() {
		return STAR_UNITS;
	}

	/** The footer: the rule, when rewards reset, and the action (a child: Claim, or the wait). */
	private void paintFooter(Canvas c) {
		int y0 = c.px(ruleY);
		c.fill(c.px(cardX), y0, c.px(cardX + cardW), y0 + Math.max(1, DsPaint.hairline(c)), DsTheme.LINE);
		if (resets.text().isEmpty()) {
			return;
		}
		float tx = cardX + PAD;
		float room = Math.max(0, (claim.visible() ? claim.x() : wait.x()) - Ds.S16 - tx);
		DsPaint.text(c, resets, tx, footCY, room, DsTheme.TEXT_2);
	}

	/** Loading: still blocks where the streak line, the week and the action go. */
	private void paintLoading(Canvas c) {
		float line = DsType.lineHeight(DsType.BODY);
		stillBlock(c, textX, subCY - line / 2, 90, line, Ds.rTag());
		for (int i = 0; i < DAYS; i++) {
			stillBlock(c, tileX(i), tilesTop, tileW, tileH, TILE_R);
		}
		int y0 = c.px(ruleY);
		c.fill(c.px(cardX), y0, c.px(cardX + cardW), y0 + Math.max(1, DsPaint.hairline(c)), DsTheme.LINE);
		stillBlock(c, cardX + PAD, footCY - line / 2, 150, line, Ds.rTag());
		stillBlock(c, cardX + cardW - FOOT_RIGHT - 94, footCY - Ds.H_LG / 2, 94, Ds.H_LG, Ds.rControl());
	}

	/** A loading place holder: a still block in the card's raised ink (no shimmer: the owner's no-loops rule). */
	private static void stillBlock(Canvas c, float x, float y, float w, float h, float radius) {
		DsPaint.surface(c, x, y, w, h, radius, DsTheme.over(DsTheme.SURFACE_1, DsTheme.alpha(DsTheme.FG, 0.06F)), 0);
	}

	/** Without rewards: why, what to do, and Retry where it can help (words only). */
	private void paintWithout(Canvas c) {
		float inner = cardW - 2 * PAD;
		float tw = Math.min(EMPTY_TEXT_W, inner);
		float emptyH = emptyHeight(c, inner);
		float top = tilesTop + (ruleY - tilesTop - emptyH) / 2;
		if (!retry.visible()) {
			top += (Ds.S16 + Ds.H_MD) / 2;
		}
		float cx = cardX + cardW / 2;
		float ty = top + DsType.lineHeight(EMPTY_TITLE) / 2;
		DsPaint.textCentered(c, emptyTitle, cx, ty, inner, DsTheme.TEXT);
		float textTop = ty + DsType.lineHeight(EMPTY_TITLE) / 2 + Ds.S4;
		List<TextLine> lines = emptyText.lines(c, Math.max(1, c.px(tw)));
		float pitch = emptyText.lineHeight();
		for (int i = 0; i < lines.size(); i++) {
			DsPaint.textCentered(c, lines.get(i), cx, textTop + pitch * i + pitch / 2, inner, DsTheme.TEXT_2);
		}
	}


	// ---------- words ----------

	/** What a refused claim means for the player, by the server's code. */
	static String refusalText(String code) {
		return switch (code) {
			case "ip_daily_limit" -> "This network already collected today's rewards. Come back after the daily reset.";
			case "daily_cap_reached" -> "Today's rewards are all handed out. Come back after the daily reset.";
			case "disabled" -> "Daily rewards were just switched off. This window updates by itself.";
			case "store_account_required" -> "Sign in to the Flint Store once with this account first.";
			case DailyRewards.NO_ANSWER -> "Flint's servers didn't answer, so nothing was claimed. Claim comes back in a moment.";
			default -> "Flint couldn't give this reward right now. Try again a little later.";
		};
	}

	/** {@link #refusalText} in a few words, for the footer. */
	static String refusalShort(String code) {
		return switch (code) {
			case "ip_daily_limit" -> "Already collected on this network";
			case "daily_cap_reached" -> "Today's rewards are handed out";
			case "disabled" -> "Daily rewards were switched off";
			case "store_account_required" -> "Sign in to the Flint Store first";
			case DailyRewards.NO_ANSWER -> "Couldn't reach Flint";
			default -> "Couldn't claim right now";
		};
	}

	/** The streak as the header says it ("3-day streak"). */
	static String streakHeadline(int days) {
		return days <= 0 ? "Start your streak" : days + "-day streak";
	}

	/** The best streak as the header says it ("Best 7 days"). */
	static String bestText(int days) {
		int d = Math.max(0, days);
		return "Best " + d + (d == 1 ? " day" : " days");
	}

	/** The Claim button's words ("Claim 15 Merits"): Merit is the currency, Merits when counting, as the main menu's card. */
	static String claimLabel(int reward) {
		return "Claim " + reward + " " + merits(reward);
	}

	/** The word after a number of Merit: "Merit" for one, "Merits" for any other count. */
	static String merits(long count) {
		return count == 1 ? "Merit" : "Merits";
	}

	/** The wait for the next reward, as the footer says it in hours and minutes ("Next reward in 21 hr 14 min"). */
	static String waitText(long millis) {
		long minutes = Math.max(1, millis / 60_000);
		long h = minutes / 60;
		long m = minutes % 60;
		return "Next reward in " + (h == 0 ? m + " min" : m == 0 ? h + " hr" : h + " hr " + m + " min");
	}

	/** When reward days turn over, in the player's own time ("New rewards every day at 4:00 PM."). */
	static String resetsText(String time) {
		return "New rewards every day at " + time + ".";
	}

	/** The day's place in its week, 1 to 7 (the server counts on: day 8 starts the next week). */
	static int weekDay(int day) {
		return day <= 0 ? day : (day - 1) % DAYS + 1;
	}


	/** A day's name over its tile: "Today" while its reward waits, "Tomorrow" for the next one once claimed, else "Day N" of its week. */
	static String dayLabel(int day, int nextDay, boolean claimable) {
		if (day == nextDay) {
			return claimable ? "Today" : "Tomorrow";
		}
		return "Day " + weekDay(day);
	}

	/** A streak that was there and is gone: nothing running, a best of at least a day, and today's reward waiting. */
	static boolean streakLost(int streak, int best, boolean claimable) {
		return streak <= 0 && best > 0 && claimable;
	}

	/** What today's claim gave: this session's claim when there was one, else the track's day for the streak (0: none). */
	static int claimedToday(RewardsClient.Rewards data, int justClaimed) {
		if (justClaimed > 0) {
			return justClaimed;
		}
		for (RewardsClient.Day day : data.track()) {
			if (day.day() == data.streak()) {
				return day.reward();
			}
		}
		return 0;
	}

	// ---------- the footer's wait ----------

	/**
	 * Once today is claimed (or a claim was refused), the footer's action is plain muted words where Claim stood (no box: it is
	 * not a button): the wait for the next reward in hours and minutes, or why, with the full reason as its tooltip.
	 */
	private static final class WaitPill extends Node {
		static final String WAITING = "Today's reward is claimed. The next one opens when the countdown ends.";
		final TextLine text = DsType.line(DsType.BODY, "");
		/** The widest wait, so the words fit before their first update (and never jump as the numbers change). */
		final TextLine widest = DsType.line(DsType.BODY, "Next reward in 23 hr 59 min");
		DsIcon icon = DsIcon.CLOCK;

		WaitPill() {
			tooltip(WAITING);
		}

		@Override
		public float prefWidth() {
			Canvas m = measure();
			int textPx = icon == DsIcon.CLOCK ? Math.max(m.width(text), m.width(widest)) : m.width(text);
			return (float) Math.ceil(textPx / (float) m.unitScale());
		}

		@Override
		public String narration() {
			return text.text();
		}

		@Override
		protected void paint(Canvas c) {
			// Plain words, right-aligned where Claim stands: no box (it is not a button).
			float tw = DsPaint.width(c, text);
			DsPaint.text(c, text, Math.max(x, x + w - tw), y + h / 2, w, DsTheme.TEXT_2);
		}
	}

	// ---------- the balance ----------

	/**
	 * The Merit balance in the header: the Merit mark, the amount and "Merits" in a quiet pill (the card's own fill on Ice Cream). It opens the Flint Store
	 * (the old window's "Spend Merits"); hover lightens it, nothing moves.
	 */
	private final class BalanceChip extends Pressable {
		final TextLine amount = DsType.line(DsType.STRONG, "0");
		final TextLine word = DsType.line(DsType.LABEL, "Merits");

		BalanceChip() {
			super(null);
			setAction(this::open);
			name("Merit balance, open the Flint Store");
			tooltip("Spend your Merits in the Flint Store");
		}

		/** The Merit's size here, in units: 23 px, 46 px from 2560x1440 up so it never looks smaller than the amount. */
		float meritUnits(Canvas c) {
			return MeritIcon.textStar(c.unitScale()) / c.unitScale();
		}

		@Override
		public float prefWidth() {
			Canvas m = measure();
			return (float) Math.ceil(Ds.S8 + meritUnits(m) + Ds.S8 + m.width(amount) / (float) m.unitScale() + 3
				+ m.width(word) / (float) m.unitScale() + Ds.S12);
		}

		private void open() {
			KitScreen screen = screen();
			if (screen == null) {
				return;
			}
			try {
				com.flintclient.client.ui.FlintScreens.openStore(screen);
			} catch (RuntimeException | LinkageError e) {
				com.flintclient.client.FlintLog.LOGGER.warn("Flint: couldn't open the Flint Store", e);
			}
		}

		@Override
		protected void paint(Canvas c) {
			float r = Ds.rControl();
			int base = DsTheme.light() ? DsTheme.SURFACE_1 : DsTheme.WELL;
			int fill = DsTheme.mix(base, DsTheme.over(base, DsTheme.HOVER), hover);
			DsPaint.surface(c, x, y, w, h, r, fill, hover > 0.01F ? DsTheme.LINE_STRONG : DsTheme.LINE);
			float cy = y + h / 2;
			float mu = meritUnits(c);
			MeritIcon.draw(c, c.px(x + Ds.S8 + mu / 2), c.px(cy), c.px(mu), 0xFFFFFFFF);
			float tx = x + Ds.S8 + mu + Ds.S8;
			DsPaint.text(c, amount, tx, cy, 0, DsTheme.TEXT);
			tx += DsPaint.width(c, amount) + 3;
			DsPaint.text(c, word, tx, cy, 0, DsTheme.TEXT_2);
			DsPaint.focusRing(c, x, y, w, h, r, focus);
		}
	}
}
