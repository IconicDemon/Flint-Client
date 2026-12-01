package com.flintclient.client.ui.widget;

import com.flintclient.client.control.feature.DailyRewards;
import com.flintclient.client.control.store.RewardsClient;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.MeritIcon;
import com.flintclient.client.render.Palette;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/**
 * The main menu's "Daily rewards" card, above "What's new": today's reward waiting ("Claim 15 Merits", the card breathing in
 * the Merit's gold), or the time to the next one, with the streak and the balance; opens the Daily Rewards window.
 * Its texts are remade only when what they say changes (the countdown once a minute).
 */
public final class RewardsCard extends FlintButton {
	private static final int GOLD = 0xFFE3B23C;
	private static final int GOLD_LIGHT = 0xFFFCE7A1;

	private final DailyRewards rewards = DailyRewards.get();
	private final TextLine heading;
	private final Fit title = new Fit(FlintFonts.STRONG);
	private final Fit summary = new Fit(FlintFonts.STRONG);
	private final TextLine badge = new TextLine(FlintFonts.SMALL, "");
	private String badgeText = "";
	private boolean summaryGold;
	private final long shownAt = Clock.millis();

	public RewardsCard(Runnable action) {
		super(Component.translatable("flintclient.rewards.open"), action);
		this.heading = new TextLine(FlintFonts.CAPS, Component.translatable("flintclient.rewards.heading").getString().toUpperCase(Locale.ROOT), 0.22F);
	}

	@Override
	protected void paint(Canvas c) {
		long now = System.currentTimeMillis();
		rewards.update(now);
		boolean waiting = rewards.claimable(now);
		refresh(now, waiting);

		int x = c.px(getX());
		int y = c.px(getY());
		int w = c.px(getWidth());
		int h = c.px(getHeight());
		int borderPx = Math.max(1, Math.round(c.scale() / 4.0F));
		int fill = Palette.lerp(Palette.SURFACE, Palette.SURFACE_HOVER, hover * 0.7F);
		int border = Palette.lerp(Palette.BORDER, Palette.BORDER_HOVER, hover);
		float breathe = 0;
		if (waiting) {
			breathe = Kit.reduced() ? 0.7F : 0.55F + 0.45F * (float) Math.sin((Clock.millis() - shownAt) / 520.0);
			border = Palette.lerp(border, GOLD, 0.55F + 0.35F * breathe);
		}
		border = Palette.lerp(border, Palette.ACCENT, focus * 0.85F);
		c.panel(x, y, w, h, c.px(3.2F), borderPx + (focus > 0.5F ? borderPx : 0), border, fill);
		if (waiting) {
			// A soft gold light from the top of the card.
			c.roundGradient(x + borderPx, y + borderPx, w - 2 * borderPx, (h - 2 * borderPx) / 2, Math.max(0, c.px(3.2F) - borderPx),
				Palette.withAlpha(GOLD, 0.10F + 0.06F * breathe), Palette.withAlpha(GOLD, 0));
		}

		// The Merit on the left, floating gently while a reward waits, its "+15" at its top right.
		int pad = c.px(NewsCard.PAD_X);
		int icon = MeritIcon.crispSize(Math.max(1, h - 2 * c.px(7.5F)));
		int iconCx = x + pad + icon / 2;
		float bob = waiting && !Kit.reduced() ? (float) Math.sin((Clock.millis() - shownAt) / 700.0) * c.px(0.6F) : 0;
		MeritIcon.draw(c, iconCx, y + h / 2 + Math.round(bob), icon, waiting ? 0xFFFFFFFF : 0xB3FFFFFF);
		if (waiting && !badgeText.isEmpty()) {
			int bw = c.width(badge) + c.px(3);
			int bh = c.px(6.5F);
			int bx = iconCx + icon / 2 - bw + c.px(1);
			int by = y + c.px(3.5F);
			c.roundRect(bx, by, bw, bh, bh / 2, 0xE6140B04);
			c.text(badge, bx + c.px(1.5F), c.baselineFor(badge, by + bh / 2), GOLD_LIGHT);
		}
		int left = iconCx + icon / 2 + c.px(6);
		int inner = x + w - pad - left;
		c.text(heading, left, y + c.px(8.6F), waiting ? GOLD_LIGHT : Palette.ACCENT_TEXT);
		paintWeek(c, left, x + w - pad, y + h - c.px(3.4F), waiting);
		c.text(title.fit(c, inner), left, y + c.px(17.2F), Palette.TEXT, inner);
		c.text(summary.fit(c, inner), left, y + c.px(25.6F), summaryGold ? GOLD_LIGHT : Palette.lerp(Palette.MUTED, Palette.TEXT_DIM, hover), inner);
	}

	/**
	 * The week as the Daily Rewards window shows it, in small: a bar of seven segments from {@code left} to {@code right} along
	 * the card's foot (its bottom at {@code bottom}), the claimed days in the accent, today's in gold (breathing while it
	 * waits), day 7 a wider segment in gold.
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
		float breathe = Kit.reduced() ? 1 : 0.6F + 0.4F * (float) Math.sin((Clock.millis() - shownAt) / 520.0);
		for (int i = 0; i < n; i++) {
			RewardsClient.Day day = data.track().get(i);
			boolean bonus = day.day() % 7 == 0;
			boolean claimed = data.streak() > 0 && day.day() <= data.streak();
			boolean today = waiting && day.day() == data.nextDay();
			float sw = bonus ? unit * 1.5F : unit;
			int ink = claimed ? Palette.ACCENT
				: today ? Palette.withAlpha(GOLD, breathe)
				: bonus ? Palette.withAlpha(GOLD, 0.4F) : Palette.withAlpha(Palette.TEXT, 0.14F);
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
		if (data != null) {
			if (waiting) {
				t = "Check in now";
				t2 = "Check in";
				s = "for " + data.nextReward() + " Merits!";
				s2 = "+" + data.nextReward() + " Merits";
			} else {
				long minutes = (rewards.untilNext(now) + 59_999) / 60_000;
				t = minutes >= 60 ? "Back in " + minutes / 60 + "h " + minutes % 60 + "m" : "Back in " + Math.max(1, minutes) + "m";
				t2 = minutes >= 60 ? minutes / 60 + "h " + minutes % 60 + "m" : Math.max(1, minutes) + "m";
				String balance = String.format(Locale.ROOT, "%,d", rewards.shownBalance(now)) + " Merits";
				s = (data.streak() > 0 ? data.streak() + " day streak · " : "") + balance;
				s2 = balance;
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
			t2 = "Daily Merits";
		}
		title.say(t, t2);
		summary.say(s, s2);
	}

	/**
	 * One of the card's lines, said in its longer or its shorter wording: the longer while it fits the card's width, else the
	 * shorter. Measured again only when the wording, the width or the scale changes.
	 */
	private static final class Fit {
		private final TextLine line;
		private String longer = "";
		private String shorter = "";
		private String shown = "";
		private int forWidth = -1;
		private int forScale = -1;

		Fit(FlintFonts face) {
			this.line = new TextLine(face, "");
		}

		void say(String longer, String shorter) {
			if (!longer.equals(this.longer) || !shorter.equals(this.shorter)) {
				this.longer = longer;
				this.shorter = shorter;
				forWidth = -1;
			}
		}

		TextLine fit(Canvas c, int maxPx) {
			if (maxPx != forWidth || c.scale() != forScale) {
				forWidth = maxPx;
				forScale = c.scale();
				show(longer);
				if (c.width(line) > maxPx) {
					show(shorter);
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
