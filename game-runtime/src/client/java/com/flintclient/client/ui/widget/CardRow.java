package com.flintclient.client.ui.widget;

import com.flintclient.client.module.account.AccountSkin;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Icon;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/**
 * One row of the main menu's account card (design 52): a player's head on the left, the name with a line under it (Microsoft's
 * logo and "Microsoft", "· Playing now" in the theme's accent on the game's own account, or "Offline account"), and on the
 * right an accent tick for the account being played or a spinner while it works. Hover fades a soft surface in under the row; a press dips
 * it. The sign-in row is Microsoft's own dark "Sign in with Microsoft" button, its four-colour logo on the left.
 */
public final class CardRow extends FlintButton {
	/** What the row shows on the left. */
	public enum Lead {
		FACE,
		ICON,
		/** Microsoft's logo: the sign-in. */
		MICROSOFT
	}

	/** What the row shows on the right. */
	public enum Trail {
		NONE,
		CHECK,
		SPINNER
	}

	/** What stands before an account's second line: the kind of account. */
	public enum Mark {
		NONE,
		/** Microsoft's logo, small: a Microsoft account. */
		MICROSOFT,
		/** A crossed-out signal: an offline account. */
		OFFLINE
	}

	/** Row heights in GUI units: an account (56 px at GUI 2 in the design), and a row with or without a second line. */
	public static final int ACCOUNT = 28;
	public static final int TALL = 19;
	public static final int SHORT = 14;
	/** Microsoft's sign-in button: 44 px at GUI 2, and with a second line while a sign-in waits. */
	public static final int SIGN_IN = 22;
	public static final int SIGN_IN_TALL = 26;
	/** Corner radius of a row's surface (the cards around rows are a step rounder). */
	public static final float RADIUS = 5.0F;
	private static final float BUTTON_RADIUS = 4.0F;
	private static final float PAD = 6.0F;
	/** An account's head: 36 px at GUI 2 in the design, drawn at the nearest whole multiple of the skin's 8 face pixels. */
	private static final float HEAD = 18.0F;
	/** Microsoft's logo colours (its sign-in branding): red, green, blue, yellow, in reading order. */
	public static final int MS_RED = 0xFFF25022;
	public static final int MS_GREEN = 0xFF7FBA00;
	public static final int MS_BLUE = 0xFF00A4EF;
	public static final int MS_YELLOW = 0xFFFFB900;
	/** Microsoft's dark sign-in button: its fill, and a step lighter under the pointer. */
	private static final int MS_FILL = 0xFF2F2F2F;
	private static final int MS_FILL_HOVER = 0xFF3B3B3B;

	private final Lead lead;
	private final @Nullable String account;
	private final @Nullable Icon icon;
	private final TextLine title;
	private final @Nullable TextLine detail;
	private final Supplier<Trail> trail;
	private Mark mark = Mark.NONE;
	/** After the second line, in the theme's accent (the card's one status colour): "Playing now" on the game's own account. */
	private @Nullable TextLine tail;
	private final TextLine dot = new TextLine(DsType.CAPTION, " · ");
	/** A second line that changes with the card's state (an account's "Remove from Flint?"), or null for the fixed one. */
	private @Nullable Supplier<String> detailSource;
	/** Whether the second line is a warning (drawn in red, without the mark and the tail). */
	private BooleanSupplier warn = () -> false;
	/** Room kept free at the right for chips laid over the row, in GUI units. */
	private float trailRoom;
	/** The card's fill under the row, which the picture's rounded corners blend into. */
	private int surface = 0xFF111216;

	private CardRow(Component message, Lead lead, @Nullable String account, @Nullable Icon icon, String title,
		@Nullable String detail, Supplier<Trail> trail, Runnable action) {
		super(message, action);
		this.lead = lead;
		this.account = account;
		this.icon = icon;
		this.title = new TextLine(DsType.STRONG, title);
		this.detail = detail == null ? null : new TextLine(DsType.CAPTION, detail);
		this.trail = trail;
	}

	/** An account: its face (from {@code uuid}), its name and a line under it. */
	public static CardRow account(String uuid, String name, String detail, Supplier<Trail> trail, Runnable action) {
		return new CardRow(Component.literal(name + ", " + detail), Lead.FACE, uuid, null, name, detail, trail, action);
	}

	/** An action with an icon in a plain round badge. */
	public static CardRow action(Icon icon, String title, @Nullable String detail, Supplier<Trail> trail, Runnable action) {
		return new CardRow(Component.literal(detail == null ? title : title + ", " + detail), Lead.ICON, null, icon, title, detail,
			trail, action);
	}

	/** Microsoft's sign-in: its logo and {@code title} on Microsoft's dark sign-in button. */
	public static CardRow microsoft(Component narration, String title, @Nullable String detail, Supplier<Trail> trail, Runnable action) {
		return new CardRow(narration, Lead.MICROSOFT, null, null, title, detail, trail, action);
	}

	public CardRow surface(int argb) {
		this.surface = argb;
		return this;
	}

	/** The kind of account before the second line, and {@code tail} after it in green ("Playing now"), or none. */
	public CardRow kind(Mark mark, @Nullable String tail) {
		this.mark = mark;
		this.tail = tail == null ? null : new TextLine(DsType.CAPTION, tail);
		return this;
	}

	/** The second line follows {@code source} (and is red while {@code warn}). */
	public CardRow detailFrom(Supplier<String> source, BooleanSupplier warn) {
		this.detailSource = source;
		this.warn = warn;
		return this;
	}

	/** Keeps {@code units} free at the row's right for chips laid over it (the text ends before them). */
	public CardRow trailRoom(float units) {
		this.trailRoom = units;
		return this;
	}

	@Override
	protected void paint(Canvas c) {
		int x = c.px(getX());
		int y = c.px(getY());
		int w = c.px(getWidth());
		int h = c.px(getHeight());
		Trail state = trail.get();
		float lift = Math.max(hover, focus);
		boolean button = lead == Lead.MICROSOFT;
		int radius = c.px(button ? BUTTON_RADIUS : RADIUS);
		int line = Math.max(1, Math.round(c.scale() / 4.0F));
		boolean zoomed = press > 0.01F;
		if (zoomed) {
			// A press dips the row by a hair and lets it back: felt more than seen.
			c.pushZoom(1.0F - 0.018F * press, x + w / 2.0F, y + h / 2.0F);
		}
		if (button) {
			int fill = DsTheme.mix(DsTheme.mix(MS_FILL, MS_FILL_HOVER, lift), 0xFF262626, press);
			c.roundRect(x, y, w, h, radius, fill);
			c.ring(x, y, w, h, radius, line, DsTheme.mix(0x1AFFFFFF, 0x30FFFFFF, lift));
		} else if (lift > 0.005F || press > 0.005F) {
			c.roundRect(x, y, w, h, radius, DsTheme.alpha(DsTheme.HOVER, Math.min(1.0F, lift + press * 0.5F)));
		}
		if (focus > 0.5F) {
			c.ring(x, y, w, h, radius, line, DsTheme.alpha(DsTheme.ACCENT, focus));
		}
		float dim = active ? 1.0F : 0.5F;
		int pad = c.px(button ? 7.5F : PAD);
		int center = y + h / 2;
		int pictureX = x + pad;
		int picture = paintLead(c, pictureX, center, dim);

		int textX = pictureX + picture + c.px(button ? 6.0F : 5.5F);
		int trailW = state == Trail.NONE ? 0 : c.px(10.0F);
		int textMax = x + w - pad - Math.max(trailW, c.px(trailRoom)) - textX;
		int titleInk = button ? DsTheme.alpha(0xFFFFFFFF, dim) : DsTheme.alpha(DsTheme.TEXT, dim);
		TextLine second = detail;
		Supplier<String> source = detailSource;
		if (second != null && source != null) {
			second.set(source.get());
		}
		if (second == null) {
			c.text(title, textX, c.baselineFor(title, center), titleInk, textMax);
		} else {
			boolean warning = warn.getAsBoolean();
			c.text(title, textX, c.baselineFor(title, center - c.px(button ? 3.2F : 4.6F)), titleInk, textMax);
			int lineY = center + c.px(button ? 4.2F : 5.0F);
			int detailInk = warning ? DsTheme.DANGER : button ? 0xFFB8B8B8 : DsTheme.TEXT_2;
			int dx = textX;
			// Microsoft's own logo before a Microsoft account's words; an offline account in words only (no decorative mark).
			if (!warning && !button && mark == Mark.MICROSOFT) {
				microsoftLogo(c, dx, lineY, c.px(5.0F), dim);
				dx += c.px(5.5F) + c.px(2.5F);
			}
			int room = Math.max(0, textX + textMax - dx);
			c.text(second, dx, c.baselineFor(second, lineY), DsTheme.alpha(detailInk, dim), room);
			TextLine status = tail;
			if (!warning && !button && status != null) {
				int after = dx + c.width(second);
				c.text(dot, after, c.baselineFor(dot, lineY), DsTheme.alpha(DsTheme.TEXT_2, dim), Math.max(0, textX + textMax - after));
				after += c.width(dot);
				c.text(status, after, c.baselineFor(status, lineY), DsTheme.alpha(DsTheme.ACCENT_TEXT, dim), Math.max(0, textX + textMax - after));
			}
		}

		// The tick at the design's size (about 14 px at 1080p); the sign-in spinner keeps its own.
		int trailSize = c.px(9.0F);
		int trailX = x + w - pad - trailSize;
		if (state == Trail.CHECK) {
			DsIcons.drawPx(c, DsIcon.CHECK, trailX, center - trailSize / 2, trailSize, DsTheme.alpha(DsTheme.ACCENT_TEXT, dim));
		} else if (state == Trail.SPINNER) {
			spinner(c, trailX + trailSize / 2, center, c.px(6.0F) / 2);
		}
		if (zoomed) {
			c.popOffset();
		}
	}

	/** The picture; returns its width in pixels. */
	private int paintLead(Canvas c, int x, int center, float dim) {
		int size;
		switch (lead) {
			case FACE -> {
				// Skin pixels stay sharp only at whole multiples of the 8-pixel face.
				size = Math.max(8, Math.round(c.px(HEAD) / 8.0F) * 8);
				int y = center - size / 2;
				PlayerFaceExtractor.extractRenderState(c.frame().graphics(), AccountSkin.of(account), x, y, size);
				float opacity = c.opacity();
				c.setOpacity(1.0F);
				// Minecraft draws the face at full strength: while the card fades, the card's colour over it fades it too.
				if (opacity < 1.0F || dim < 1.0F) {
					c.fill(x, y, x + size, y + size, DsTheme.alpha(surface, 1.0F - opacity * dim));
				}
				c.roundCorners(x, y, size, size, c.px(2.0F), surfaceUnder());
				c.setOpacity(opacity);
			}
			case ICON -> {
				size = c.px(detail == null ? 8.0F : 11.0F);
				int y = center - size / 2;
				c.roundRect(x, y, size, size, size / 2, DsTheme.alpha(DsTheme.SELECTED, dim));
				int iconPx = Math.round(size * 0.52F);
				int ink = DsTheme.alpha(DsTheme.TEXT_2, dim);
				if (icon != null) {
					c.icon(icon, x + (size - iconPx) / 2, y + (size - iconPx) / 2, iconPx, ink);
				}
			}
			default -> size = microsoftLogo(c, x, center, c.px(10.0F), dim);
		}
		return size;
	}

	/**
	 * Microsoft's logo as its sign-in branding draws it: four squares (red, green, blue, yellow) with a gap of a tenth of a
	 * square between them, each square a whole number of pixels so every edge is crisp. Returns its width.
	 */
	public static int microsoftLogo(Canvas c, int x, int center, int sizePx, float dim) {
		int gap = Math.max(1, Math.round(sizePx / 21.0F));
		int square = Math.max(2, (sizePx - gap) / 2);
		int total = square * 2 + gap;
		int y = center - total / 2;
		c.fill(x, y, x + square, y + square, DsTheme.alpha(MS_RED, dim));
		c.fill(x + square + gap, y, x + total, y + square, DsTheme.alpha(MS_GREEN, dim));
		c.fill(x, y + square + gap, x + square, y + total, DsTheme.alpha(MS_BLUE, dim));
		c.fill(x + square + gap, y + square + gap, x + total, y + total, DsTheme.alpha(MS_YELLOW, dim));
		return total;
	}

	/** The colour around the picture: the card with the row's hover on it. */
	private int surfaceUnder() {
		return DsTheme.over(surface, DsTheme.alpha(DsTheme.HOVER, Math.min(1.0F, Math.max(hover, focus) + press * 0.5F)));
	}

	/** Eight dots round a circle, the brightest one turning (one turn a second). */
	private static void spinner(Canvas c, int cx, int cy, int radius) {
		int dot = Math.max(2, Math.round(radius * 0.42F));
		float turn = (Util.getMillis() % 960L) / 960.0F;
		for (int i = 0; i < 8; i++) {
			double angle = Math.PI * 2 * i / 8.0;
			int dx = (int) Math.round(Math.cos(angle) * (radius - dot / 2.0));
			int dy = (int) Math.round(Math.sin(angle) * (radius - dot / 2.0));
			float behind = ((turn * 8 - i) % 8 + 8) % 8 / 8.0F;
			c.roundRect(cx + dx - dot / 2, cy + dy - dot / 2, dot, dot, dot / 2, DsTheme.alpha(DsTheme.ACCENT_TEXT, 1.0F - behind * 0.8F));
		}
	}
}
