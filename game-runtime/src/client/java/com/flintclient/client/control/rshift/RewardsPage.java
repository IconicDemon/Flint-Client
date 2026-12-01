package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.control.feature.DailyRewards;
import com.flintclient.client.control.rshift.MenuStyle.Label;
import com.flintclient.client.control.rshift.MenuStyle.Type;
import com.flintclient.client.control.store.RewardsClient;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.MeritIcon;
import com.flintclient.client.render.Palette;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The Daily Rewards window's content ({@link DailyRewardsScreen}), in the in-game Store's frame and finish
 * ({@link WardrobePage}): the header row (the page's name on the left, the Flint mark and FLINT CLIENT in the middle, the Merit
 * balance as a chip and the close button on the right), then one content block holding
 * <ul>
 * <li>the streak (a flame tile, "3-DAY STREAK", the best streak under it) and what today holds, on the right;</li>
 * <li>the week as seven Store-style tiles: "DAY N", the day's Merit and its "+N" in the Store's price pill. Claimed days carry
 * an accent tick, today's tile is lifted with the accent ring and a TODAY tab on its top edge, the days to come are quiet, and
 * day 7 (the weekly bonus) is wider, in gold, with a crown, a small pile of Merits and a BONUS tab;</li>
 * <li>a track under the tiles that fills to the last claimed day;</li>
 * <li>the Store button and one big accent Claim button ("CLAIM +25"), which once claimed is a quiet block counting down to
 * the next reward (filling as the day passes), or says why a claim was refused.</li>
 * </ul>
 * Without rewards to show, the tiles are ghosts (shimmering while loading) and the row says why.
 *
 * <p>The claim moment (none of it with reduced motion): Flint's chime, today's tile pops and its tick stamps in, "+N" rises
 * from the button, a few Merits fly into the balance and the balance counts up (600 ms). The tiles rise in one after another
 * on opening. Every colour comes from the menu's theme (Ice Cream included); sizes scale with the window as the Store's do,
 * so it is whole from 854 × 480 to 4K, in either font.
 */
final class RewardsPage extends Node {
	private static final int DAYS = 7;
	// The window, in the Store's design pixels (WardrobePage.Frame).
	private static final float WIN_W = 1304;
	private static final float HEAD_H = 64;
	private static final float HEAD_GAP = 24;
	private static final float PAD = 32;
	private static final float TOP_H = 64;
	private static final float TOP_GAP = 36;
	private static final float TILE_H = 236;
	private static final float TILE_GAP = 14;
	private static final float TRACK_GAP = 22;
	private static final float TRACK_H = 6;
	private static final float ACTION_GAP = 30;
	private static final float ACTION_H = 64;
	private static final float CLOSE = 48;
	/** Day 7's tile, as wide as this many of the others. */
	private static final float BONUS_SHARE = 1.5F;
	/** The Merit's gold, for the weekly bonus. */
	static final int GOLD = 0xFFE3B23C;
	/** The same gold, deep enough to read on a light theme. */
	private static final int GOLD_DEEP = 0xFFA87510;
	private static final int WARN = 0xFFD9BD5C;
	private static final long POP_MILLIS = 520;
	private static final long FLIGHT_MILLIS = 560;
	private static final long FLIGHT_STAGGER = 45;
	private static final int SPARKS = 6;
	private static final long RISE_MILLIS = 900;
	private static final long ENTER_MILLIS = 380;
	private static final long ENTER_STAGGER = 40;
	private static final long WAIT_MILLIS = 86_400_000L;
	private static final int XMARK = 0xF00D;

	private final DailyRewards rewards = DailyRewards.get();
	private final Label title = new Label(Type.HEADER_TITLE, "DAILY REWARDS");
	private final Label brand = new Label(Type.HEADER_TITLE, "FLINT CLIENT");
	private final Label balance = new Label(Type.PILL, "0");
	private final Label streak = new Label(Type.HEADER_TITLE, "");
	private final Label best = new Label(Type.PILL_NOTE, "");
	private final Label status = new Label(Type.PILL, "");
	private final Label statusNote = new Label(Type.PILL_NOTE, "");
	private final Label today = new Label(Type.BADGE, "TODAY");
	private final Label bonus = new Label(Type.BADGE, "BONUS");
	private final Label[] dayNames = new Label[DAYS];
	private final Label[] dayRewards = new Label[DAYS];
	private final Label message = new Label(Type.PILL, "");
	private final Label note = new Label(Type.PILL_NOTE, "");
	private final Label plus = new Label(Type.HEADER_TITLE, "");
	private final CloseButton close;
	private final ClaimButton claim;
	private final StoreButton store;
	private long shownBalance = Long.MIN_VALUE;
	private int shownStreak = -1;
	private int shownBest = -1;
	private int shownFirstDay = -1;
	private long shownSeconds = -1;
	private String shownStatus = "";
	// ---------- layout ----------
	private float s = 1;
	private float line;
	private float fx;
	private float fw;
	private float headCY;
	private float blockY;
	private float blockH;
	private float left;
	private float right;
	private float topCY;
	private float topH;
	private float tileY;
	private float tileH;
	private float tileW;
	private float bonusW;
	private float tileGap;
	private float trackY;
	private float actionY;
	private float actionH;
	private float chipIconX;
	private float chipCY;
	private float claimLit = -1;
	// ---------- the claim moment ----------
	private int seenClaims;
	private long momentAt = -1;
	private int momentDay;
	private final long openedAt = Clock.millis();
	private long dataAt = -1;

	RewardsPage(Runnable onClose) {
		for (int i = 0; i < DAYS; i++) {
			dayNames[i] = new Label(Type.PILL_NOTE, "DAY " + (i + 1));
			dayRewards[i] = new Label(Type.PILL, "");
		}
		close = add(new CloseButton(onClose));
		claim = add(new ClaimButton());
		store = add(new StoreButton());
		seenClaims = rewards.claims();
		rewards.update(System.currentTimeMillis());
	}

	/** {@code px} design pixels at the window's scale. */
	private float u(float px) {
		return d(px) * s;
	}

	private static float lineHeight(Canvas c) {
		return MenuStyle.pixelScale() * 9F / Math.max(1, c.scale());
	}

	/** The page's design height at its full size. */
	static float naturalHeight(Canvas m) {
		return d(HEAD_H + HEAD_GAP + bodyDesign());
	}

	private static float bodyDesign() {
		return PAD + TOP_H + TOP_GAP + TILE_H + TRACK_GAP + TRACK_H + ACTION_GAP + ACTION_H + PAD;
	}

	@Override
	protected void layout() {
		Canvas m = measure();
		line = lineHeight(m);
		float edge = Math.min(d(24), Math.min(w, h) * 0.03F);
		float availW = Math.max(1, w - 2 * edge);
		float availH = Math.max(1, h - 2 * edge);
		float full = HEAD_H + HEAD_GAP + bodyDesign();
		s = Math.min(1.1F, Math.min(availW / d(WIN_W), availH / d(full)));
		fw = d(WIN_W) * s;
		fx = x + (w - fw) / 2;
		float top = y + (h - d(full) * s) / 2;
		float headH = Math.max(u(HEAD_H), line + d(12));
		headCY = top + headH / 2;
		blockY = top + headH + u(HEAD_GAP);
		blockH = Math.min(Math.max(0, y + h - edge - blockY), u(bodyDesign()));
		left = fx + u(PAD);
		right = fx + fw - u(PAD);
		topH = Math.max(u(TOP_H), 2 * line + d(10));
		topCY = blockY + u(PAD) + topH / 2;
		actionH = Math.max(u(ACTION_H), line + d(20));
		actionY = blockY + blockH - u(PAD) - actionH;
		trackY = actionY - u(ACTION_GAP) - u(TRACK_H);
		tileY = blockY + u(PAD) + topH + u(TOP_GAP);
		tileH = Math.max(d(40), trackY - u(TRACK_GAP) - tileY);
		tileGap = u(TILE_GAP);
		tileW = (right - left - (DAYS - 1) * tileGap) / (DAYS - 1 + BONUS_SHARE);
		bonusW = tileW * BONUS_SHARE;

		float cs = Math.max(d(22), u(CLOSE));
		close.setBounds(fx + fw - cs, headCY - cs / 2, cs, cs);
		float bw = Math.min((right - left) * 0.55F, Math.max(u(420), claim.preferredWidth(m)));
		claim.setBounds(right - bw, actionY, bw, actionH);
		float sw = store.preferredWidth(m);
		store.setBounds(left, actionY, sw, actionH);
		store.setVisible(left + sw + u(24) <= right - bw);
	}

	private float tileX(int i) {
		return left + i * (tileW + tileGap);
	}

	private float tileWidth(int i) {
		return i == DAYS - 1 ? bonusW : tileW;
	}

	// ---------- colours (from the menu's theme) ----------

	private static boolean light() {
		int bg = MenuStyle.BG;
		return ((bg >> 16 & 255) + (bg >> 8 & 255) + (bg & 255)) > 3 * 128;
	}

	private static int muted() {
		return Palette.lerp(MenuStyle.NEUTRAL, MenuStyle.TEXT, 0.3F);
	}

	private static int gold() {
		return light() ? GOLD_DEEP : GOLD;
	}

	private static int accentText() {
		return light() ? Palette.lerp(MenuStyle.ACCENT, 0xFF000000, 0.2F) : Palette.lerp(MenuStyle.ACCENT, 0xFFFFFFFF, 0.2F);
	}

	/** The ink on an accent fill: dark on a light accent (Flint's orange, as the Store's buttons), light on a deep one. */
	static int onAccent() {
		int a = MenuStyle.ACCENT;
		float lum = 0.2126F * channel(a >> 16) + 0.7152F * channel(a >> 8) + 0.0722F * channel(a);
		return lum > 0.18F ? Palette.lerp(a, 0xFF000000, 0.86F) : MenuStyle.TEXT;
	}

	private static float channel(int v) {
		float c = (v & 0xFF) / 255.0F;
		return c <= 0.04045F ? c / 12.92F : (float) Math.pow((c + 0.055F) / 1.055F, 2.4);
	}

	// ---------- drawing ----------

	@Override
	protected void paint(Canvas c) {
		long now = System.currentTimeMillis();
		rewards.update(now);
		RewardsClient.Rewards data = rewards.rewards();
		noticeClaim(data);
		if (data != null && dataAt < 0) {
			dataAt = Clock.millis();
		}
		refreshLabels(data, now);
		boolean can = data != null && rewards.claimable(now);
		boolean busy = data != null && rewards.claiming();
		claimLit = MenuStyle.ease(claimLit, can || busy);
		if (claim.visible() != (data != null)) {
			claim.setVisible(data != null);
		}

		// The Store's backdrop: the theme's background, deepest at the top, fading to what is behind.
		int x0 = c.px(x);
		int x1 = c.px(x + w);
		int top = c.px(y);
		int bottom = c.px(y + h);
		int band = top + Math.round((bottom - top) * 0.14F);
		float k = light() ? 0.7F : 1;
		c.gradient(x0, top, x1, band, Palette.withAlpha(MenuStyle.BG, 0.94F * k), Palette.withAlpha(MenuStyle.BG, 0.8F * k));
		c.gradient(x0, band, x1, bottom, Palette.withAlpha(MenuStyle.BG, 0.8F * k), Palette.withAlpha(MenuStyle.BG, 0.55F * k));

		paintHeader(c);
		float rad = MenuStyle.radius();
		WardrobePage.softShadow(c, fx, blockY, fw, blockH, rad);
		MenuStyle.block(c, fx, blockY, fw, blockH, rad, 0, 0);

		float in = enter(0);
		float before = entering(c, in);
		try {
			if (data == null) {
				paintWithoutTop(c);
			} else {
				paintTop(c, data, can);
			}
		} finally {
			entered(c, in, before);
		}
		paintWeek(c, data, can || busy);
		in = enter(DAYS + 1);
		before = entering(c, in);
		try {
			if (data == null) {
				paintWithout(c);
			}
		} finally {
			entered(c, in, before);
		}
	}

	@Override
	protected void paintChildren(Canvas c) {
		paintChild(c, close);
		MenuStyle.appearing(c, store, enter(DAYS + 1), d(10), (canvas, node) -> paintChild(canvas, node));
		MenuStyle.appearing(c, claim, enter(DAYS + 1), d(10), (canvas, node) -> paintChild(canvas, node));
	}

	/** The Store's header row: the page's name, the mark and FLINT CLIENT centred, the Merit chip before the close button. */
	private void paintHeader(Canvas c) {
		float zoom = 1.5F;
		// The balance chip, as the Store's.
		float ch = Math.max(d(24), Math.min(u(56), close.height() + u(8)));
		float icon = Math.max(d(12), u(26));
		float pulse = momentPulse();
		float cw = u(18) + icon + u(12) + balance.width(c) + u(20);
		float cx = close.x() - u(14) - cw;
		chipCY = headCY;
		MenuStyle.block(c, cx, headCY - ch / 2, cw, ch, MenuStyle.radius(), 0, 0);
		if (pulse > 0.001F) {
			MenuStyle.ring(c, cx, headCY - ch / 2, cw, ch, MenuStyle.radius(), Math.max(1, c.px(d(2))), Palette.withAlpha(MenuStyle.ACCENT, 0.8F * pulse));
		}
		chipIconX = cx + u(18) + icon / 2;
		int ip = Math.max(4, c.px(icon * (1 + 0.18F * pulse)));
		if (pulse > 0.001F) {
			MeritIcon.drawMoving(c, c.px(chipIconX), c.px(headCY), ip, 0xFFFFFFFF);
		} else {
			MeritIcon.draw(c, c.px(chipIconX), c.px(headCY), ip, 0xFFFFFFFF);
		}
		MenuStyle.text(c, balance, cx + u(18) + icon + u(12), headCY, MenuStyle.TEXT);

		// The mark and the name, centred (left out when the title and the chip leave no room for them).
		int markH = Math.max(4, c.px(u(56)));
		float markW = com.flintclient.client.render.MaskAtlas.markWidth(markH) * (u(56) / markH);
		float gap = u(18);
		float bw = 1.25F * brand.width(c);
		float lx = fx + (fw - (markW + gap + bw)) / 2;
		float titleRoom = Math.max(0, lx - u(24) - fx);
		boolean centre = lx + markW + gap + bw + u(24) <= cx && title.width(c) <= titleRoom;
		if (centre) {
			c.mark(c.px(lx), c.px(headCY) - markH / 2, markH, 1.0F);
			c.pushZoom(1.25F, c.px(lx + markW + gap), c.px(headCY));
			try {
				MenuStyle.text(c, brand, lx + markW + gap, headCY, MenuStyle.WORDMARK);
			} finally {
				c.popOffset();
			}
		} else {
			titleRoom = Math.max(0, cx - u(24) - fx);
		}
		float z = title.width(c) * zoom <= titleRoom ? zoom : 1;
		c.pushZoom(z, c.px(fx), c.px(headCY));
		try {
			MenuStyle.fitted(c, title, fx, headCY, MenuStyle.WORDMARK, titleRoom / z);
		} finally {
			c.popOffset();
		}
	}

	/** The streak at the left (a flame tile, the streak big, the best under it), today's news at the right. */
	private void paintTop(Canvas c, RewardsClient.Rewards data, boolean can) {
		float th = topH;
		float rad = MenuStyle.radius();
		boolean lit = data.streak() > 0;
		MenuStyle.block(c, left, topCY - th / 2, th, th, rad, 0, 0);
		if (lit) {
			MenuStyle.box(c, left, topCY - th / 2, th, th, rad, Palette.withAlpha(MenuStyle.ACCENT, 0.14F));
			MenuStyle.ring(c, left, topCY - th / 2, th, th, rad, Math.max(1, c.px(d(1))), Palette.withAlpha(MenuStyle.ACCENT, 0.45F));
		}
		float flick = lit && !Kit.reduced() ? 1 + 0.05F * (float) Math.sin((Clock.millis() - openedAt) / 260.0) : 1;
		Glyph.FIRE.draw(c, left + th / 2, topCY, th * 0.5F * flick, lit ? MenuStyle.ACCENT : MenuStyle.NEUTRAL);
		float sx = left + th + u(18);
		float half = (right - left) / 2;
		float rowA = topCY - th * 0.22F;
		float rowB = topCY + th * 0.27F;
		float room = half - (sx - left);
		float zoom = streak.width(c) * 1.25F <= room ? 1.25F : 1;
		c.pushZoom(zoom, c.px(sx), c.px(rowA));
		try {
			MenuStyle.fitted(c, streak, sx, rowA, MenuStyle.TEXT, room / zoom);
		} finally {
			c.popOffset();
		}
		float gs = line * 0.8F;
		Glyph.TROPHY.draw(c, sx + gs / 2, rowB, gs, gold());
		MenuStyle.fitted(c, best, sx + gs + d(8), rowB, muted(), room - gs - d(8));

		// Today's news, right-aligned: the reward waiting (a pulsing dot), or what tomorrow brings.
		float maxW = half - u(20);
		float sw = Math.min(maxW, status.width(c));
		float nw = Math.min(maxW, statusNote.width(c));
		float dot = d(7);
		if (can) {
			float pulse = Kit.reduced() ? 1 : 0.6F + 0.4F * (float) Math.sin((Clock.millis() - openedAt) / 400.0);
			float dx = right - sw - d(14) - dot / 2;
			MenuStyle.box(c, dx - dot * 1.2F, rowA - dot * 1.2F, dot * 2.4F, dot * 2.4F, dot * 1.2F, Palette.withAlpha(MenuStyle.ACCENT, 0.22F * pulse));
			MenuStyle.box(c, dx - dot / 2, rowA - dot / 2, dot, dot, dot / 2, MenuStyle.ACCENT);
		} else {
			Glyph.CHECK.draw(c, right - sw - d(14) - dot / 2, rowA, line * 0.8F, MenuStyle.SUCCESS_TEXT);
		}
		MenuStyle.fitted(c, status, right - sw, rowA, can ? accentText() : MenuStyle.TEXT, maxW);
		MenuStyle.fitted(c, statusNote, right - nw, rowB, muted(), maxW);
	}

	/** Without rewards: a quiet gift tile and what the page is about. */
	private void paintWithoutTop(Canvas c) {
		float th = topH;
		float rad = MenuStyle.radius();
		MenuStyle.block(c, left, topCY - th / 2, th, th, rad, 0, 0);
		Glyph.GIFT.draw(c, left + th / 2, topCY, th * 0.48F, MenuStyle.NEUTRAL);
		float sx = left + th + u(18);
		float rowA = topCY - th * 0.22F;
		float rowB = topCY + th * 0.27F;
		if (!streak.text().equals("MERITS EVERY DAY")) {
			streak.set("MERITS EVERY DAY");
		}
		MenuStyle.fitted(c, streak, sx, rowA, MenuStyle.TEXT, right - sx);
		String about = "Come back daily: the rewards grow through the week, and day 7 is the bonus.";
		if (!best.text().equals(about)) {
			best.set(about);
		}
		MenuStyle.fitted(c, best, sx, rowB, muted(), right - sx);
		shownStreak = -1;
		shownBest = -1;
	}

	/** The week: the track under the tiles, then each tile rising in after the one before. */
	private void paintWeek(Canvas c, RewardsClient.@Nullable Rewards data, boolean open) {
		List<RewardsClient.Day> track = data == null ? List.of() : data.track();
		int count = data == null ? DAYS : Math.min(DAYS, track.size());
		if (count <= 0) {
			return;
		}
		int claimed = 0;
		if (data != null) {
			for (int i = 0; i < count; i++) {
				if (data.streak() > 0 && track.get(i).day() <= data.streak()) {
					claimed++;
				}
			}
		}
		float in = enter(1);
		float before = entering(c, in);
		try {
			paintTrack(c, data == null ? 0 : progress(claimed), count);
		} finally {
			entered(c, in, before);
		}
		boolean loading = data == null && rewards.state() == DailyRewards.State.LOADING;
		for (int i = 0; i < count; i++) {
			in = enter(1 + i);
			before = entering(c, in);
			try {
				if (data == null) {
					paintGhost(c, i, loading);
				} else {
					paintTile(c, i, track.get(i), data, open);
				}
			} finally {
				entered(c, in, before);
			}
		}
	}

	/** How many days the track shows claimed (fractional while it fills): on opening from none, after a claim from the day before. */
	private float progress(int claimed) {
		if (claimed <= 0 || Kit.reduced()) {
			return claimed;
		}
		if (momentAt >= 0 && momentDay - Math.max(1, shownFirstDay) + 1 == claimed) {
			return claimed - 1 + MenuStyle.appear(momentAt + 120, 480);
		}
		return claimed * (dataAt < 0 ? 0 : MenuStyle.appear(dataAt + 200, 640));
	}

	/** How full the stretch of track from day {@code link + 1} to the next is, with {@code progress} days claimed. */
	static float linkFill(float progress, int link) {
		return Math.clamp(progress - (link + 1), 0, 1);
	}

	/** The track: a quiet rail under the tiles with a stop under each, the accent filling it to the last claimed day. */
	private void paintTrack(Canvas c, float progress, int count) {
		float th = Math.max(d(3), u(TRACK_H));
		float ty = trackY;
		float x0 = tileX(0) + tileWidth(0) / 2;
		float x1 = tileX(count - 1) + tileWidth(count - 1) / 2;
		MenuStyle.box(c, x0, ty, Math.max(th, x1 - x0), th, th / 2, Palette.withAlpha(MenuStyle.TEXT, 0.08F));
		float fillTo = x0;
		for (int i = 0; i + 1 < count; i++) {
			float a = tileX(i) + tileWidth(i) / 2;
			float b = tileX(i + 1) + tileWidth(i + 1) / 2;
			float f = linkFill(progress, i);
			if (f > 0) {
				fillTo = a + (b - a) * f;
			}
		}
		if (fillTo > x0 + 0.5F) {
			MenuStyle.box(c, x0, ty, fillTo - x0, th, th / 2, MenuStyle.ACCENT);
		}
		float stop = th * 2.2F;
		for (int i = 0; i < count; i++) {
			float cx = tileX(i) + tileWidth(i) / 2;
			boolean on = progress >= i + 1 - 0.001F;
			int ink = on ? MenuStyle.ACCENT : Palette.lerp(MenuStyle.BG, MenuStyle.TEXT, 0.18F);
			MenuStyle.box(c, cx - stop / 2, ty + th / 2 - stop / 2, stop, stop, stop / 2, ink);
		}
	}

	/** One day's tile in the Store's finish. */
	private void paintTile(Canvas c, int i, RewardsClient.Day day, RewardsClient.Rewards data, boolean open) {
		float tx = tileX(i);
		float tw = tileWidth(i);
		boolean bonusDay = day.day() % DAYS == 0;
		boolean claimedDay = data.streak() > 0 && day.day() <= data.streak();
		boolean current = !claimedDay && day.day() == data.nextDay();
		float lit = Math.clamp(claimLit, 0, 1);
		float ready = current && open ? lit : 0;
		long millis = Clock.millis();
		float rad = MenuStyle.radius();
		// Lifted while its reward waits; popping as it is claimed.
		float lift = ready * u(6);
		float pop = 0;
		if (momentAt >= 0 && day.day() == momentDay && !Kit.reduced()) {
			float t = Math.clamp((millis - momentAt) / (float) POP_MILLIS, 0, 1);
			pop = (float) Math.sin(Math.PI * t) * (1 - t * 0.3F);
		}
		float ty = tileY - lift;
		float cx = tx + tw / 2;
		boolean zoomed = pop > 0.001F;
		if (zoomed) {
			c.pushZoom(1 + 0.07F * pop, c.px(cx), c.px(ty + tileH / 2));
		}
		try {
			if (ready > 0.01F) {
				// A soft accent light around today's tile.
				for (int k = 1; k <= 4; k++) {
					float g = u(3) * k;
					MenuStyle.box(c, tx - g, ty - g, tw + 2 * g, tileH + 2 * g, rad + g, Palette.withAlpha(MenuStyle.ACCENT, 0.05F * ready));
				}
			} else {
				WardrobePage.softShadow(c, tx, ty, tw, tileH, rad);
			}
			MenuStyle.block(c, tx, ty, tw, tileH, rad, 0, 0);
			if (bonusDay) {
				int x0 = c.px(tx);
				int y0 = c.px(ty);
				c.roundGradient(x0, y0, c.px(tx + tw) - x0, c.px(ty + tileH * 0.6F) - y0, c.px(rad), Palette.withAlpha(GOLD, 0.16F),
					Palette.withAlpha(GOLD, 0));
			}
			if (claimedDay) {
				MenuStyle.box(c, tx, ty, tw, tileH, rad, Palette.withAlpha(MenuStyle.ACCENT, 0.07F));
			}
			if (ready > 0.01F) {
				MenuStyle.box(c, tx, ty, tw, tileH, rad, Palette.withAlpha(MenuStyle.ACCENT, 0.10F * ready));
				MenuStyle.chosen(c, tx, ty, tw, tileH, rad, ready);
			} else if (bonusDay) {
				MenuStyle.ring(c, tx, ty, tw, tileH, rad, Math.max(1, c.px(d(2))), Palette.withAlpha(GOLD, claimedDay ? 0.75F : 0.45F));
			} else if (claimedDay) {
				MenuStyle.ring(c, tx, ty, tw, tileH, rad, Math.max(1, c.px(d(1))), Palette.withAlpha(MenuStyle.ACCENT, 0.35F));
			}

			// "DAY N" at the top.
			float pad = Math.max(d(8), u(16));
			float nameY = ty + pad + line / 2 + (ready > 0.5F || bonusDay && !claimedDay ? d(4) : 0);
			int nameInk = ready > 0.5F ? accentText() : bonusDay ? gold() : claimedDay ? MenuStyle.TEXT : muted();
			MenuStyle.centered(c, dayNames[i], cx, nameY, nameInk, tw - 2 * d(6));

			// The price pill at the bottom: the Merit and "+N".
			float pillH = Math.max(line + d(6), u(30));
			float pillY = ty + tileH - pad - pillH;
			float is = Math.max(d(8), line * 0.9F);
			float pw = Math.min(tw - 2 * d(6), u(10) + is + u(6) + dayRewards[i].width(c) + u(12));
			float px = cx - pw / 2;
			int pillFill;
			int pillEdge;
			int pillInk;
			if (ready > 0.5F) {
				pillFill = MenuStyle.ACCENT;
				pillEdge = MenuStyle.ACCENT;
				pillInk = onAccent();
			} else if (bonusDay) {
				pillFill = Palette.withAlpha(GOLD, 0.16F);
				pillEdge = Palette.withAlpha(GOLD, 0.5F);
				pillInk = gold();
			} else {
				pillFill = Palette.withAlpha(MenuStyle.TEXT, 0.07F);
				pillEdge = Palette.withAlpha(MenuStyle.TEXT, 0.10F);
				pillInk = claimedDay || current ? MenuStyle.TEXT : muted();
			}
			MenuStyle.box(c, px, pillY, pw, pillH, pillH / 2, pillFill);
			MenuStyle.ring(c, px, pillY, pw, pillH, pillH / 2, Math.max(1, c.px(d(1))), pillEdge);
			MeritIcon.draw(c, c.px(px + u(10) + is / 2), c.px(pillY + pillH / 2), Math.max(4, c.px(is)), 0xFFFFFFFF);
			MenuStyle.fitted(c, dayRewards[i], px + u(10) + is + u(6), pillY + pillH / 2, pillInk, Math.max(d(4), pw - (u(10) + is + u(6)) - d(4)));

			// The Merit in the middle (a small pile on the bonus day, under its crown).
			float spaceTop = nameY + line / 2 + d(6);
			float spaceLow = pillY - d(6);
			float room = Math.max(d(10), spaceLow - spaceTop);
			float crown = bonusDay ? Math.min(room * 0.24F, u(28)) : 0;
			float star = Math.max(d(10), Math.min(Math.min(tileW - 2 * pad, room - crown), u(96)));
			float sy = spaceTop + crown + (room - crown) / 2;
			float bob = ready > 0.5F && !Kit.reduced() ? (float) Math.sin((millis - openedAt) / 600.0) * u(3) : 0;
			int tint = claimedDay || ready > 0.5F ? 0xFFFFFFFF : current ? 0xCCFFFFFF : bonusDay ? 0xB3FFFFFF : 0x66FFFFFF;
			int size = MeritIcon.crispSize(Math.max(4, c.px(star)));
			float drawn = size / (float) Math.max(1, c.scale());
			if (bonusDay) {
				int small = MeritIcon.crispSize(Math.max(4, c.px(star * 0.62F)));
				int side = Palette.withAlpha(tint, ((tint >>> 24) / 255F) * 0.7F);
				MeritIcon.draw(c, c.px(cx - drawn * 0.55F), c.px(sy + bob + drawn * 0.14F), small, side);
				MeritIcon.draw(c, c.px(cx + drawn * 0.55F), c.px(sy + bob + drawn * 0.14F), small, side);
				Glyph.CROWN.draw(c, cx, sy + bob - drawn / 2 - crown * 0.45F, crown, Palette.withAlpha(gold(), claimedDay || ready > 0.5F ? 1 : 0.85F));
			}
			MeritIcon.draw(c, c.px(cx), c.px(sy + bob), size, tint);

			// The tab on the top edge: TODAY (the accent), else BONUS on day 7.
			Label tab = ready > 0.5F ? today : bonusDay && !claimedDay ? bonus : null;
			if (tab != null) {
				float bh = Math.max(line + d(4), u(24));
				float bw2 = Math.min(tw - d(8), tab.width(c) + u(22));
				float bx = cx - bw2 / 2;
				float by = ty - bh / 2;
				boolean isToday = tab == today;
				MenuStyle.box(c, bx, by, bw2, bh, bh / 2, isToday ? MenuStyle.ACCENT : GOLD);
				MenuStyle.centered(c, tab, cx, by + bh / 2, isToday ? onAccent() : 0xFF241703, bw2 - d(6));
			}
			// The tick in the top-right corner once claimed (stamped in on the claim).
			if (claimedDay) {
				float stamp = 1;
				if (momentAt >= 0 && day.day() == momentDay && !Kit.reduced()) {
					stamp = Math.clamp((millis - momentAt - 120) / 260.0F, 0, 1);
				}
				if (stamp > 0.01F) {
					float base = Math.max(d(7), u(13));
					float r = base * (1 + 0.6F * (1 - stamp));
					float bx = tx + tw - pad * 0.5F - base;
					float by = ty + pad * 0.5F + base;
					float before = c.opacity();
					c.setOpacity(before * stamp);
					MenuStyle.box(c, bx - r, by - r, 2 * r, 2 * r, r, MenuStyle.ACCENT);
					Glyph.CHECK.draw(c, bx, by, r * 1.1F, onAccent());
					c.setOpacity(before);
				}
			}
		} finally {
			if (zoomed) {
				c.popOffset();
			}
		}
	}

	/** A tile while there are none to show: quiet, its Merit faint, shimmering while the rewards load. */
	private void paintGhost(Canvas c, int i, boolean loading) {
		float tx = tileX(i);
		float tw = tileWidth(i);
		float cx = tx + tw / 2;
		float rad = MenuStyle.radius();
		MenuStyle.block(c, tx, tileY, tw, tileH, rad, 0, 0);
		if (i == DAYS - 1) {
			// The weekly bonus keeps its gold edge even without rewards to show.
			MenuStyle.ring(c, tx, tileY, tw, tileH, rad, Math.max(1, c.px(d(2))), Palette.withAlpha(GOLD, 0.25F));
		}
		float wave = Kit.reduced() || !loading ? 0 : (float) Math.sin((Clock.millis() - openedAt) / 300.0 - i * 0.5);
		if (loading) {
			MenuStyle.box(c, tx, tileY, tw, tileH, rad, Palette.withAlpha(MenuStyle.TEXT, 0.02F + 0.02F * wave));
		}
		float alpha = loading ? 0.26F + 0.1F * wave : 0.2F;
		float pad = Math.max(d(8), u(16));
		MenuStyle.centered(c, dayNames[i], cx, tileY + pad + line / 2, Palette.withAlpha(muted(), 0.6F), tw - d(8));
		float star = Math.max(d(10), Math.min(tileW - 2 * pad, Math.min(u(80), tileH - 4 * line)));
		MeritIcon.draw(c, c.px(cx), c.px(tileY + tileH / 2), MeritIcon.crispSize(Math.max(4, c.px(star))), Palette.withAlpha(0xFFFFFFFF, alpha));
	}

	/** Why there are no rewards to show, in the action row: what is happening over what to do. */
	private void paintWithout(Canvas c) {
		DailyRewards.State state = rewards.state();
		switch (state) {
			case LOADING -> say("Getting your rewards…", "One moment while Flint checks your account.");
			case NO_ACCOUNT -> say("Rewards need a Microsoft account", "Sign in with Microsoft in the Flint app, then play with it.");
			case OFFLINE -> say("Can't reach Flint right now", "Check your connection. Flint tries again by itself.");
			case PAUSED -> {
				String why = rewards.closedReason();
				if ("locked".equals(why)) {
					say("Rewards are on hold for this account", "Contact Flint support if you think this is a mistake.");
				} else if ("account_too_new".equals(why)) {
					say("Rewards open a little later for new accounts", "Keep playing and check back in a few days.");
				} else {
					say("Daily rewards are paused", "This page updates by itself when they're back.");
				}
			}
			case STORE_ACCOUNT -> say("Sign in to the Flint Store first", "Sign in once on the Store page in the Flint app.");
			default -> say("Daily rewards aren't in this build", "Update Flint to collect Merits every day.");
		}
		float rad = MenuStyle.radius();
		float bx = store.visible() ? store.x() + store.width() + u(16) : left;
		float bw = right - bx;
		MenuStyle.box(c, bx, actionY, bw, actionH, rad, Palette.withAlpha(MenuStyle.TEXT, 0.04F));
		MenuStyle.ring(c, bx, actionY, bw, actionH, rad, Math.max(1, c.px(d(1))), Palette.withAlpha(MenuStyle.TEXT, 0.10F));
		float gs = line * 1.1F;
		float cy = actionY + actionH / 2;
		float gx = bx + u(22) + gs / 2;
		boolean loading = state == DailyRewards.State.LOADING;
		(loading ? Glyph.HOURGLASS : Glyph.INFO).draw(c, gx, cy, gs, loading ? MenuStyle.NEUTRAL : WARN);
		float tx = gx + gs / 2 + u(16);
		float maxW = Math.max(0, bx + bw - u(22) - tx);
		if (actionH >= 2 * line + d(10)) {
			MenuStyle.fitted(c, message, tx, cy - line / 2 - d(3), MenuStyle.TEXT, maxW);
			MenuStyle.fitted(c, note, tx, cy + line / 2 + d(3), muted(), maxW);
		} else {
			MenuStyle.fitted(c, message, tx, cy, MenuStyle.TEXT, maxW);
		}
	}

	private void say(String what, String why) {
		if (!message.text().equals(what)) {
			message.set(what);
		}
		if (!note.text().equals(why)) {
			note.set(why);
		}
	}

	/** What a refused claim means for the player, by the server's code. */
	static String refusalText(String code) {
		return switch (code) {
			case "ip_daily_limit" -> "This network already collected today's rewards. Come back after the daily reset.";
			case "daily_cap_reached" -> "Today's rewards are all handed out. Come back after the daily reset.";
			case "disabled" -> "Daily rewards were just switched off. This page updates by itself.";
			case "store_account_required" -> "Sign in to the Flint Store once with this account first.";
			default -> "Flint couldn't give this reward right now. Try again a little later.";
		};
	}

	/** {@link #refusalText} in a few words, for the button. */
	static String refusalShort(String code) {
		return switch (code) {
			case "ip_daily_limit" -> "Already collected on this network today.";
			case "daily_cap_reached" -> "Today's rewards are all handed out.";
			case "disabled" -> "Daily rewards were just switched off.";
			case "store_account_required" -> "Sign in to the Flint Store first.";
			default -> "Flint couldn't give this reward right now.";
		};
	}

	/** The streak as the page says it. */
	static String streakText(int days) {
		return days <= 0 ? "No streak yet" : "Streak: " + days + (days == 1 ? " day" : " days");
	}

	/** The streak as the page's big line says it. */
	static String streakHeadline(int days) {
		return days <= 0 ? "START YOUR STREAK" : days + "-DAY STREAK";
	}

	/** The best streak as the page says it. */
	static String bestText(int days) {
		return "Best: " + Math.max(0, days) + (days == 1 ? " day" : " days");
	}

	/** The wait for the next reward, as hours, minutes and seconds ("19:57:05"). */
	static String countdown(long millis) {
		long seconds = Math.max(0, millis) / 1000;
		return String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
	}

	/** How far the 24 hours between claims have come (0 just after a claim, 1 at the unlock), from the time still to wait. */
	static float waitProgress(long untilMillis) {
		return Math.clamp(1 - untilMillis / (float) WAIT_MILLIS, 0, 1);
	}

	/** Remakes the texts whose numbers changed. */
	private void refreshLabels(RewardsClient.@Nullable Rewards data, long now) {
		long value = data == null ? -2 : rewards.shownBalance(now);
		if (value != shownBalance) {
			shownBalance = value;
			balance.set(data == null ? "–" : String.format(Locale.ROOT, "%,d", value));
		}
		if (data == null) {
			return;
		}
		List<RewardsClient.Day> track = data.track();
		int first = track.isEmpty() ? 1 : track.get(0).day();
		if (first != shownFirstDay) {
			shownFirstDay = first;
			for (int i = 0; i < DAYS; i++) {
				RewardsClient.Day day = i < track.size() ? track.get(i) : null;
				dayNames[i].set(day == null ? "" : "DAY " + day.day());
				dayRewards[i].set(day == null ? "" : "+" + day.reward());
			}
		}
		if (data.streak() != shownStreak) {
			shownStreak = data.streak();
			streak.set(streakHeadline(data.streak()));
		}
		if (data.best() != shownBest) {
			shownBest = data.best();
			best.set("Best streak: " + Math.max(0, data.best()) + (data.best() == 1 ? " day" : " days"));
		}
		boolean can = rewards.claimable(now);
		boolean bonusNext = data.nextDay() % DAYS == 0;
		String st = can ? (bonusNext ? "Your weekly bonus is ready" : "Today's reward is ready") : "Claimed today";
		String sn = can ? "+" + data.nextReward() + " Merits for day " + data.nextDay()
			: "Next: +" + data.nextReward() + " Merits" + (bonusNext ? ", the weekly bonus" : "");
		if (!st.equals(shownStatus) || !sn.equals(statusNote.text())) {
			shownStatus = st;
			status.set(st);
			statusNote.set(sn);
		}
		long seconds = rewards.untilNext(now) / 1000;
		if (seconds != shownSeconds) {
			shownSeconds = seconds;
			claim.time.set(countdown(seconds * 1000));
		}
		String amount = "+" + data.nextReward();
		if (!amount.equals(claim.amount.text())) {
			claim.amount.set(amount);
		}
	}

	private float enter(int step) {
		if (Kit.reduced()) {
			return 1;
		}
		boolean days = step > 0 && step <= DAYS;
		long base = days && dataAt >= 0 ? Math.max(dataAt, openedAt) : openedAt;
		return MenuStyle.appear(base + step * ENTER_STAGGER, ENTER_MILLIS);
	}

	private static float entering(Canvas c, float in) {
		float before = c.opacity();
		if (in < 1) {
			c.pushOffset(0, Math.round((1 - in) * d(10) * c.scale()));
			c.setOpacity(before * in);
		}
		return before;
	}

	private static void entered(Canvas c, float in, float before) {
		if (in < 1) {
			c.setOpacity(before);
			c.popOffset();
		}
	}

	// ---------- the claim moment ----------

	private void noticeClaim(RewardsClient.@Nullable Rewards data) {
		int claims = rewards.claims();
		if (claims == seenClaims) {
			return;
		}
		seenClaims = claims;
		if (data == null) {
			return;
		}
		momentAt = Clock.millis();
		momentDay = rewards.claimedDay();
		plus.set("+" + rewards.claimedReward());
		try {
			MenuHost.playClaimSound();
		} catch (RuntimeException | LinkageError ignored) {
			// No sound on this game: the moment is still shown.
		}
	}

	/** How lit the balance is while it counts up (0 to 1 and back). */
	private float momentPulse() {
		if (momentAt < 0) {
			return 0;
		}
		float t = (Clock.millis() - momentAt - DailyRewards.COUNT_DELAY_MILLIS) / (float) (DailyRewards.COUNT_MILLIS + 200);
		return t <= 0 || t >= 1 ? 0 : (float) Math.sin(Math.PI * t);
	}

	/** The Merits flying from today's tile into the balance, and "+N" rising from the button. */
	@Override
	protected void paintOver(Canvas c) {
		if (momentAt < 0) {
			return;
		}
		long since = Clock.millis() - momentAt;
		if (since > Math.max(RISE_MILLIS, FLIGHT_MILLIS + SPARKS * FLIGHT_STAGGER + DailyRewards.COUNT_MILLIS + 300)) {
			momentAt = -1;
			return;
		}
		if (Kit.reduced()) {
			return;
		}
		// "+N" rising from the button and fading.
		float rt = Math.clamp(since / (float) RISE_MILLIS, 0, 1);
		if (rt < 1) {
			float e = 1 - (1 - rt) * (1 - rt) * (1 - rt);
			float a = rt < 0.15F ? rt / 0.15F : rt > 0.6F ? (1 - rt) / 0.4F : 1;
			float py = claim.y() - u(10) - e * u(56);
			float pxc = claim.x() + claim.width() / 2;
			float before = c.opacity();
			c.setOpacity(before * a);
			c.pushZoom(1.25F, c.px(pxc), c.px(py));
			try {
				MenuStyle.centered(c, plus, pxc, py, accentText(), claim.width());
			} finally {
				c.popOffset();
				c.setOpacity(before);
			}
		}
		int idx = Math.clamp(momentDay - Math.max(1, shownFirstDay), 0, DAYS - 1);
		float sx = tileX(idx) + tileWidth(idx) / 2;
		float sy = tileY + tileH / 2;
		float ex = chipIconX;
		float ey = chipCY;
		for (int i = 0; i < SPARKS; i++) {
			float t = (since - i * FLIGHT_STAGGER) / (float) FLIGHT_MILLIS;
			if (t <= 0 || t >= 1) {
				continue;
			}
			float e = t < 0.5F ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2;
			float spread = u(40 + 22 * (i % 3)) * (i % 2 == 0 ? 1 : -1);
			float cx1 = (sx + ex) / 2 + spread;
			float cy1 = Math.min(sy, ey) - u(30 + 10 * (i % 2));
			float v = 1 - e;
			float px = v * v * sx + 2 * v * e * cx1 + e * e * ex;
			float py = v * v * sy + 2 * v * e * cy1 + e * e * ey;
			float size = u(22) * (1 - 0.35F * e);
			float alpha = Math.min(1, t * 6) * (t > 0.85F ? (1 - t) / 0.15F : 1);
			MeritIcon.drawMoving(c, c.px(px), c.px(py), Math.max(2, c.px(size)), Palette.withAlpha(0xFFFFFFFF, alpha));
		}
	}

	// ---------- the buttons ----------

	/**
	 * Claim, the page's big accent button (the Store's primary: the accent, dark ink, its halo breathing, lighter under the
	 * pointer, a pixel lower while held): "CLAIM" with the Merit and "+N". Once claimed it is a quiet block counting down to
	 * the next reward, filling as the day passes, or saying why the claim was refused. The two cross-fade.
	 */
	private final class ClaimButton extends Pressable {
		private final Label ready = new Label(Type.HUB_BUTTON, "CLAIM");
		final Label amount = new Label(Type.HUB_BUTTON, "+0");
		private final Label working = new Label(Type.HUB_BUTTON, "CLAIMING…");
		private final Label nextIn = new Label(Type.BUTTON, "NEXT REWARD IN");
		final Label time = new Label(Type.HUB_BUTTON, "00:00:00");
		private final Label refused = new Label(Type.BUTTON, "");
		private @Nullable String shownRefusal;

		ClaimButton() {
			super(null);
			setAction(() -> rewards.claim(System.currentTimeMillis()));
			name("Claim daily reward");
		}

		float preferredWidth(Canvas m) {
			float gs = lineHeight(m) * 1.1F;
			float a = ready.width(m) + d(16) + gs + d(6) + amount.width(m);
			float b = gs + d(10) + nextIn.width(m) + d(10) + time.width(m);
			return Math.max(a, b) + 2 * d(32);
		}

		private boolean open() {
			return rewards.claimable(System.currentTimeMillis()) && !rewards.claiming();
		}

		@Override
		public boolean interactive() {
			return visible() && open();
		}

		@Override
		public boolean focusable() {
			return interactive();
		}

		@Override
		public String narration() {
			RewardsClient.Rewards data = rewards.rewards();
			return open() && data != null ? "Claim " + data.nextReward() + " Merits" : "Daily reward claimed";
		}

		@Override
		protected void paint(Canvas c) {
			if (rewards.rewards() == null) {
				return;
			}
			long now = System.currentTimeMillis();
			boolean busy = rewards.claiming();
			float lit = Math.clamp(claimLit, 0, 1);
			float rad = MenuStyle.radius();
			int drop = Math.round(press * Math.max(1, c.px(d(1.5F))));
			c.pushOffset(0, drop);
			try {
				float before = c.opacity();
				if (lit > 0.01F) {
					c.setOpacity(before * lit);
					float breathe = busy || Kit.reduced() ? 0 : 0.5F + 0.5F * (float) Math.sin((Clock.millis() - openedAt) / 520.0);
					MenuStyle.halo(c, x, y, w, h, rad, Math.max(hover, 0.35F + 0.4F * breathe), Palette.withAlpha(MenuStyle.ACCENT, 0.30F));
					int fill = Palette.lerp(MenuStyle.ACCENT, MenuStyle.ACCENT_HOVER, busy ? 0 : hover);
					fill = Palette.lerp(fill, MenuStyle.ACCENT_PRESS, press);
					MenuStyle.box(c, x, y, w, h, rad, busy ? Palette.withAlpha(fill, 0.75F) : fill);
					// The top light, as the Store's blocks have.
					int x0 = c.px(x);
					int y0 = c.px(y);
					c.roundGradient(x0, y0, c.px(x + w) - x0, Math.max(1, c.px(h * 0.5F)), c.px(rad),
						Palette.withAlpha(0xFFFFFFFF, 0.14F + 0.06F * hover), Palette.withAlpha(0xFFFFFFFF, 0));
					int ink = onAccent();
					float cy = y + h / 2;
					if (busy) {
						MenuStyle.centered(c, working, x + w / 2, cy, ink, w - d(16));
					} else {
						float is = line * 1.1F;
						float total = ready.width(c) + d(16) + is + d(6) + amount.width(c);
						float at = x + (w - total) / 2;
						MenuStyle.text(c, ready, at, cy, ink);
						at += ready.width(c) + d(16);
						MeritIcon.draw(c, c.px(at + is / 2), c.px(cy), Math.max(4, c.px(is)), 0xFFFFFFFF);
						at += is + d(6);
						MenuStyle.text(c, amount, at, cy, ink);
					}
					c.setOpacity(before);
				}
				if (lit < 0.99F) {
					c.setOpacity(before * (1 - lit));
					String code = rewards.refusal(now);
					MenuStyle.block(c, x, y, w, h, rad, 0, 0);
					MenuStyle.ring(c, x, y, w, h, rad, Math.max(1, c.px(d(1))), Palette.withAlpha(MenuStyle.TEXT, 0.12F));
					if (code != null) {
						paintRefused(c, code);
					} else {
						float k = waitProgress(rewards.untilNext(now));
						if (k * w > rad * 2) {
							MenuStyle.box(c, x, y, w * k, h, rad, Palette.withAlpha(MenuStyle.ACCENT, 0.10F));
						}
						paintWait(c);
					}
					c.setOpacity(before);
				}
				MenuStyle.focusRing(c, x, y, w, h, rad, focus);
			} finally {
				c.popOffset();
			}
		}

		private void paintWait(Canvas c) {
			float gs = line * 0.9F;
			float cy = y + h / 2;
			boolean words = gs + d(10) + nextIn.width(c) + d(10) + time.width(c) <= w - d(24);
			float total = gs + d(10) + (words ? nextIn.width(c) + d(10) : 0) + time.width(c);
			float at = x + (w - total) / 2;
			Glyph.CLOCK.draw(c, at + gs / 2, cy, gs, muted());
			at += gs + d(10);
			if (words) {
				MenuStyle.text(c, nextIn, at, cy, muted());
				at += nextIn.width(c) + d(10);
			}
			MenuStyle.text(c, time, at, cy, MenuStyle.TEXT);
		}

		private void paintRefused(Canvas c, String code) {
			if (!code.equals(shownRefusal)) {
				shownRefusal = code;
				refused.set(refusalShort(code));
			}
			float gs = line * 0.85F;
			float room = w - 2 * d(18) - gs - d(10);
			float total = gs + d(10) + Math.min(room, refused.width(c));
			float at = x + (w - total) / 2;
			float cy = y + h / 2;
			Glyph.INFO.draw(c, at + gs / 2, cy, gs, WARN);
			MenuStyle.fitted(c, refused, at + gs + d(10), cy, muted(), room);
		}
	}

	/** The close button, as the Store's: a block with a fine ring and the X. */
	private final class CloseButton extends Pressable {
		CloseButton(Runnable onClose) {
			super(null);
			setAction(onClose);
			name("Close");
			tooltip("Close");
		}

		@Override
		protected void paint(Canvas c) {
			float rad = MenuStyle.radius();
			MenuStyle.block(c, x, y, w, h, rad, hover, 0);
			MenuStyle.pressed(c, x, y, w, h, rad, press);
			MenuStyle.ring(c, x, y, w, h, rad, Math.max(1, c.px(d(1))), Palette.withAlpha(MenuStyle.TEXT, 0.28F + 0.4F * hover));
			WardrobePage.glyph(c, XMARK, x + w / 2, y + h / 2, h * 0.46F, Palette.lerp(MenuStyle.SENTENCE_TEXT, MenuStyle.TEXT, hover));
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}

	/** The Flint Store, as the Store's own button (a block, the gem in the accent): opens the in-game Store. */
	private final class StoreButton extends Pressable {
		private final Label label = new Label(Type.BUTTON, "SPEND MERITS");

		StoreButton() {
			super(null);
			setAction(this::open);
			name("Flint Store");
			tooltip("Spend your Merits in the Flint Store");
		}

		float preferredWidth(Canvas m) {
			return 2 * d(22) + lineHeight(m) + d(12) + label.width(m);
		}

		private void open() {
			com.flintclient.client.ui.kit.KitScreen screen = screen();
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
			float rad = MenuStyle.radius();
			MenuStyle.block(c, x, y, w, h, rad, hover, 0);
			MenuStyle.ring(c, x, y, w, h, rad, Math.max(1, c.px(d(1))), Palette.withAlpha(MenuStyle.TEXT, 0.12F + 0.2F * hover));
			MenuStyle.pressed(c, x, y, w, h, rad, press);
			int ink = Palette.lerp(MenuStyle.SENTENCE_TEXT, MenuStyle.TEXT, hover);
			float icon = line;
			float ix = x + d(22);
			Glyph.GEM.draw(c, ix + icon / 2, y + h / 2, icon * 0.9F, Palette.lerp(MenuStyle.ACCENT, MenuStyle.ACCENT_HOVER, hover));
			float lx = ix + icon + d(12);
			MenuStyle.fitted(c, label, lx, y + h / 2, ink, Math.max(d(8), x + w - d(16) - lx));
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}
	}
}
