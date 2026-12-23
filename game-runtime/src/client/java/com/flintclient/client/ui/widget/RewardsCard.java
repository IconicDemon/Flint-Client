package com.flintclient.client.ui.widget;

import com.flintclient.client.control.feature.DailyRewards;
import com.flintclient.client.control.store.RewardDay;
import com.flintclient.client.control.store.RewardsClient;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.MeritIcon;
import com.flintclient.client.render.Palette;
import com.flintclient.client.render.TextLine;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/**
 * The main menu's "Daily rewards" card, above "What's new": today's reward waiting ("Claim 15 Merits", the card edged in
 * the theme's accent, held still), or the time to the next one, with when reward days turn over (4:00 PM Pacific, in the player's
 * own time), the balance and the streak as far as the card's width allows; opens the Daily Rewards window. Its texts are
 * remade only when what they say changes (the countdown once a minute).
 */
public final class RewardsCard extends FlintButton {
	private static final int GOLD = 0xFFE3B23C;

	private final DailyRewards rewards = DailyRewards.get();
	private final TextLine heading;
	private final Fit title = new Fit(com.flintclient.client.ui.kit.ds.DsType.STRONG);
	private final Fit summary = new Fit(com.flintclient.client.ui.kit.ds.DsType.BODY);
	private final TextLine badge = new TextLine(FlintFonts.SMALL, "");
	private String badgeText = "";
	private boolean summaryGold;
	private long resetsForMinute = Long.MIN_VALUE;
	private String resets = "";

	public RewardsCard(Runnable action) {
		super(Component.translatable("flintclient.rewards.open"), action);
		this.heading = new TextLine(FlintFonts.CAPS, Component.translatable("flintclient.rewards.heading").getString().toUpperCase(Locale.ROOT), 0.22F);
	}

	/** Where the Claim button was last drawn, in units (none: NaN). */
	private float claimX = Float.NaN;
	private float claimY;
	private float claimW;
	private float claimH;
	private final TextLine claimText = com.flintclient.client.ui.kit.ds.DsType.line(com.flintclient.client.ui.kit.ds.DsType.LABEL, "");

	/** A press on the Claim button claims today's reward right here (the Store's own claim); anywhere else opens Daily Rewards. */
	@Override
	public void activate() {
		long now = System.currentTimeMillis();
		boolean onClaim = !Float.isNaN(claimX) && pointerX >= claimX && pointerX < claimX + claimW && pointerY >= claimY && pointerY < claimY + claimH;
		if (onClaim && rewards.claimable(now)) {
			rewards.claim(now);
			com.flintclient.client.ui.kit.ds.DsSound.confirm();
			return;
		}
		super.activate();
	}

	@Override
	protected void paint(Canvas c) {
		long now = System.currentTimeMillis();
		rewards.update(now);
		boolean waiting = rewards.claimable(now);
		refresh(now, waiting);
		float x = getX();
		float y = getY();
		float w = getWidth();
		float h = getHeight();
		TitleSkin.card(c, x, y, w, h, hover, focus, 1);
		float pad = com.flintclient.client.ui.kit.ds.Ds.S8;
		// The flame in a well at the left (Merit gold while a reward waits).
		float well = h - 2 * pad;
		com.flintclient.client.ui.kit.ds.DsPaint.surface(c, x + pad, y + pad, well, well, com.flintclient.client.ui.kit.ds.Ds.rControl(),
			com.flintclient.client.ui.kit.ds.DsTheme.WELL, 0);
		// The streak: Flint's own flame mark (owner 12-20: not a fire glyph), in the accent while a reward waits.
		TitleSkin.icon(c, com.flintclient.client.ui.kit.ds.DsIcon.FLINT, x + pad + well / 2, y + h / 2, com.flintclient.client.ui.kit.ds.Ds.ICON_16,
			waiting ? com.flintclient.client.ui.kit.ds.DsTheme.ACCENT_MARK : com.flintclient.client.ui.kit.ds.DsTheme.TEXT_3);
		float left = x + pad + well + com.flintclient.client.ui.kit.ds.Ds.S12;
		float right = x + w - pad;
		claimX = Float.NaN;
		if (waiting && !badgeText.isEmpty()) {
			// Claim +5: the card's own secondary button (the Store's claim, right here).
			claimText.set("Claim " + badgeText);
			float bh = com.flintclient.client.ui.kit.ds.Ds.H_SM;
			float bw = com.flintclient.client.ui.kit.ds.DsPaint.width(c, claimText) + com.flintclient.client.ui.kit.ds.Ds.ICON_16
				+ com.flintclient.client.ui.kit.ds.Ds.S8 + 2 * com.flintclient.client.ui.kit.ds.Ds.S12;
			if (right - bw - left > 70) {
				claimX = right - bw;
				claimY = y + (h - bh) / 2;
				claimW = bw;
				claimH = bh;
				boolean over = pointerX >= claimX && pointerX < claimX + claimW && pointerY >= claimY && pointerY < claimY + claimH;
				int ink = TitleSkin.button(c, claimX, claimY, claimW, claimH, TitleSkin.Kind.SECONDARY, over ? hover : 0, over ? press : 0, 0, true);
				// The Merit mark (TitleSkin.merit: the real Merit icon goes there when the design team has it).
				TitleSkin.merit(c, claimX + com.flintclient.client.ui.kit.ds.Ds.S12 + com.flintclient.client.ui.kit.ds.Ds.ICON_16 / 2, claimY + bh / 2, com.flintclient.client.ui.kit.ds.Ds.ICON_16);
				com.flintclient.client.ui.kit.ds.DsPaint.text(c, claimText, claimX + com.flintclient.client.ui.kit.ds.Ds.S12 + com.flintclient.client.ui.kit.ds.Ds.ICON_16
					+ com.flintclient.client.ui.kit.ds.Ds.S8, claimY + bh / 2, 0, ink);
				right = claimX - com.flintclient.client.ui.kit.ds.Ds.S8;
			}
		}
		float inner = right - left;
		int innerPx = c.px(right) - c.px(left);
		float cy = y + h / 2;
		float half = com.flintclient.client.ui.kit.ds.DsType.lineHeight(com.flintclient.client.ui.kit.ds.DsType.BODY) / 2;
		com.flintclient.client.ui.kit.ds.DsPaint.text(c, title.fit(c, innerPx), left, cy - half, inner, com.flintclient.client.ui.kit.ds.DsTheme.TEXT);
		com.flintclient.client.ui.kit.ds.DsPaint.text(c, summary.fit(c, innerPx), left, cy + half, inner,
			summaryGold ? com.flintclient.client.ui.kit.ds.DsTheme.SUCCESS : com.flintclient.client.ui.kit.ds.DsTheme.TEXT_2);
		paintWeek(c, c.px(left), c.px(right), c.px(y + h - 4), waiting);
	}

	/** The ink on an accent fill: dark on a light accent (Flint's orange), light on a deep one. */
	private static int onAccent() {
		int a = Palette.ACCENT;
		float lum = (0.2126F * (a >> 16 & 255) + 0.7152F * (a >> 8 & 255) + 0.0722F * (a & 255)) / 255F;
		return lum > 0.5F ? 0xFF1A1008 : 0xFFFFFFFF;
	}

	/**
	 * The week as the Daily Rewards window shows it, in small: a bar of seven segments from {@code left} to {@code right} along
	 * the card's foot (its bottom at {@code bottom}), the claimed days in the accent, today's in white while it
	 * waits, day 7 a wider segment in gold.
	 */
	private void paintWeek(Canvas c, int left, int right, int bottom, boolean waiting) {
		RewardsClient.Rewards data = rewards.rewards();
		if (data == null || data.track().isEmpty()) {
			return;
		}
		int n = Math.min(7, data.track().size());
		int gap = Math.max(1, c.px(1.0F));
		int pip = Math.max(2, c.px(1.3F));
		float unit = (right - left - (n - 1) * gap) / (n - 1 + 1.5F);
		if (unit < 2) {
			return;
		}
		int top = bottom - pip;
		float at = left;
		for (int i = 0; i < n; i++) {
			RewardsClient.Day day = data.track().get(i);
			boolean bonus = day.day() % 7 == 0;
			boolean claimed = data.streak() > 0 && day.day() <= data.streak();
			boolean today = waiting && day.day() == data.nextDay();
			float sw = bonus ? unit * 1.5F : unit;
			int ink = claimed ? com.flintclient.client.ui.kit.ds.DsTheme.ACCENT_MARK
				: today ? com.flintclient.client.ui.kit.ds.DsTheme.TEXT_2
				: bonus ? com.flintclient.client.ui.kit.ds.DsTheme.alpha(com.flintclient.client.ui.kit.ds.DsTheme.MERIT, 0.4F) : com.flintclient.client.ui.kit.ds.DsTheme.LINE_STRONG;
			int x0 = Math.round(at);
			c.roundRect(x0, top, Math.max(1, Math.round(at + sw) - x0), pip, Math.max(1, pip / 2), ink);
			at += sw + gap;
		}
	}

	/** What the card says now. */
	private void refresh(long now, boolean waiting) {
		RewardsClient.Rewards data = rewards.rewards();
		// Each line from its longest wording to its shortest: the card shows the longest that fits its width (Fit), so a
		// message is never cut off in the middle.
		String t;
		String t2;
		String s;
		String s2;
		String[] more = {};
		if (data != null) {
			if (waiting) {
				t = "Check in now";
				t2 = "Check in";
				s = "for " + data.nextReward() + (data.nextReward() == 1 ? " Merit" : " Merits");
				s2 = "+" + data.nextReward() + (data.nextReward() == 1 ? " Merit" : " Merits");
			} else {
				long minutes = (rewards.untilNext(now) + 59_999) / 60_000;
				t = minutes >= 60 ? "Back in " + minutes / 60 + "h " + minutes % 60 + "m" : "Back in " + Math.max(1, minutes) + "m";
				t2 = minutes >= 60 ? minutes / 60 + "h " + minutes % 60 + "m" : Math.max(1, minutes) + "m";
				long balanceNow = rewards.shownBalance(now);
				String balance = String.format(Locale.ROOT, "%,d", balanceNow) + (balanceNow == 1 ? " Merit" : " Merits");
				// Reward days run 4 PM to 4 PM Pacific (RewardDay): the next opens at 4:00 PM there, said in the player's own time, with the
				// balance and the streak as far as the card's width allows. Where no wording with the time fits, the balance
				// alone (1.0.8's line, which fits the card); never a cut-off time. The window always says when it resets.
				String time = resetTime(now);
				s = (data.streak() > 0 ? data.streak() + " day streak · " : "") + balance + " · resets " + time;
				s2 = balance + " · resets " + time;
				more = new String[] {"Resets daily at " + time, "Resets at " + time, "Resets " + time, balance};
			}
			summaryGold = waiting;
			String b = "+" + data.nextReward();
			if (!b.equals(badgeText)) {
				badgeText = b;
				badge.set(b);
			}
		} else {
			summaryGold = false;
			switch (rewards.state()) {
				case NO_ACCOUNT -> {
					s = "Needs a Microsoft account";
					s2 = "Sign in needed";
				}
				case OFFLINE -> {
					s = "Can't reach Flint right now";
					s2 = "Offline";
				}
				case UNAVAILABLE, PAUSED -> {
					s = "Coming soon to Flint";
					s2 = "Coming soon";
				}
				case STORE_ACCOUNT -> {
					s = "Sign in to the Flint Store first";
					s2 = "Sign in first";
				}
				default -> {
					s = "Getting your rewards…";
					s2 = "Loading…";
				}
			}
			t = "Merits every day";
			t2 = "Daily rewards";
		}
		title.say(t, t2);
		String[] words = new String[2 + more.length];
		words[0] = s;
		words[1] = s2;
		System.arraycopy(more, 0, words, 2, more.length);
		summary.say(words);
	}

	/** When the next reward day opens, in the player's own time; worked out once a minute. */
	private String resetTime(long now) {
		long minute = now / 60_000;
		if (minute != resetsForMinute) {
			resetsForMinute = minute;
			RewardsClient.Rewards data = rewards.rewards();
			resets = RewardDay.resetTime(data == null ? null : data.rewardDate(), now);
		}
		return resets;
	}

	/**
	 * One of the card's lines, said in the first of its wordings that fits the card's width (the last when none does).
	 * Measured again only when the wordings, the width or the scale change.
	 */
	private static final class Fit {
		private final TextLine line;
		private String[] wordings = {""};
		private String shown = "";
		private int forWidth = -1;
		private int forScale = -1;

		Fit(com.flintclient.client.render.FontFace face) {
			this.line = new TextLine(face, "");
		}

		void say(String... wordings) {
			if (!Arrays.equals(wordings, this.wordings)) {
				this.wordings = wordings;
				forWidth = -1;
			}
		}

		TextLine fit(Canvas c, int maxPx) {
			if (maxPx != forWidth || c.scale() != forScale) {
				forWidth = maxPx;
				forScale = c.scale();
				for (int i = 0; i < wordings.length; i++) {
					show(wordings[i]);
					if (c.width(line) <= maxPx) {
						break;
					}
				}
			}
			return line;
		}

		private void show(String text) {
			if (!text.equals(shown)) {
				shown = text;
				line.set(text);
			}
		}
	}
}
