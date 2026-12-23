package com.flintclient.client.ui.widget;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Icon;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.function.IntSupplier;
import net.minecraft.network.chat.Component;

/**
 * A control with an icon, in the kit's look. Labelled ({@link #labelled()}: the main menu's top bar, direction A) it is a ghost
 * item, icon then its name, with a small neutral count pill after it while something waits (Friends); otherwise a square icon
 * button whose name is its tooltip and narration (a page's Back). Nothing is drawn for a count of zero. Silent.
 */
public final class IconButton extends FlintButton implements TopBarItem {
	private final DsIcon icon;
	private final IntSupplier badge;
	private final TextLine name;
	private final TextLine badgeText = DsType.line(DsType.CAPTION, "");
	private int badgeCount;
	private boolean labelled;
	/** Words only (the title screen's top bar, owner 12-20: text labels, no icons). */
	private boolean textOnly;
	/** While true, a small accent dot on the icon's corner (something new behind it: What's new under Utilities). */
	private java.util.function.BooleanSupplier dot = () -> false;
	/** Between a word and its dot's ring, and the extra width a labelled button takes for the dot, in units. */
	private static final float DOT_CLEAR = 2;
	private static final float DOT_ROOM = DOT_CLEAR + 2 * TitleSkin.DOT_RADIUS - Ds.S8 + 2;

	public IconButton(Component name, Icon icon, Runnable action) {
		this(name, icon, () -> 0, action);
	}

	public IconButton(Component name, Icon icon, IntSupplier badge, Runnable action) {
		this(name, TitleSkin.kit(icon), badge, action);
	}

	public IconButton(Component name, DsIcon icon, IntSupplier badge, Runnable action) {
		super(name, action);
		this.icon = icon;
		this.badge = badge;
		this.name = DsType.line(DsType.LABEL, name.getString());
	}

	/** Shows its name beside the icon (the top bar's items: every item labelled). */
	public IconButton labelled() {
		labelled = true;
		return this;
	}

	/** Shows a small accent dot on the icon while {@code unseen} answers true. */
	public IconButton dot(java.util.function.BooleanSupplier unseen) {
		dot = unseen;
		return this;
	}

	/** Shows only its name, no icon (the title screen's top bar). */
	public IconButton textOnly() {
		labelled = true;
		textOnly = true;
		return this;
	}

	public boolean isLabelled() {
		return labelled;
	}

	/** Its width in units when labelled, with room for a count of up to two digits; the square otherwise. */
	@Override
	public int preferredWidth(Canvas c, int square) {
		if (!labelled) {
			return square;
		}
		if (textOnly) {
			float t = Ds.S8 + DsPaint.width(c, name) + Ds.S8 + (badge.getAsInt() > 0 ? Ds.S4 + Ds.S20 : 0)
				+ (dot.getAsBoolean() ? DOT_ROOM : 0);
			return (int) Math.ceil(t);
		}
		float w = Ds.S12 + Ds.ICON_16 + Ds.S8 + DsPaint.width(c, name) + Ds.S12;
		if (badge.getAsInt() > 0) {
			w += Ds.S8 + Ds.S20 + Ds.S4;
		}
		return (int) Math.ceil(w);
	}

	@Override
	protected void paint(Canvas c) {
		float x = getX();
		float y = getY();
		float w = getWidth();
		float h = getHeight();
		float cy = y + h / 2;
		if (textOnly) {
			int ink = TitleSkin.button(c, x, y, w, h, TitleSkin.Kind.GHOST, hover, press, focus, active);
			float left = x + Ds.S8;
			DsPaint.text(c, name, left, cy, 0, ink);
			if (active && dot.getAsBoolean()) {
				// Clear of the word: its ring 2 units (4 px at 1080p, 3 at 720p) after the last letter.
				TitleSkin.dot(c, left + DsPaint.width(c, name) + DOT_CLEAR + TitleSkin.DOT_RADIUS, cy - Ds.S4);
			}
			int count = active ? badge.getAsInt() : 0;
			if (count > 0) {
				syncBadge(count);
				TitleSkin.count(c, badgeText, left + DsPaint.width(c, name) + Ds.S4, cy, DsTheme.TEXT);
			}
			return;
		}
		if (labelled) {
			int ink = TitleSkin.button(c, x, y, w, h, TitleSkin.Kind.GHOST, hover, press, focus, active);
			float left = x + Ds.S12;
			TitleSkin.icon(c, icon, left + Ds.ICON_16 / 2, cy, Ds.ICON_16, ink);
			if (active && dot.getAsBoolean()) {
				TitleSkin.dot(c, left + Ds.ICON_16, cy - Ds.ICON_16 / 2);
			}
			left += Ds.ICON_16 + Ds.S8;
			float room = x + w - Ds.S12 - left;
			int count = active ? badge.getAsInt() : 0;
			if (count > 0) {
				syncBadge(count);
				room -= Ds.S8 + Math.max(Ds.S20, DsPaint.width(c, badgeText) + Ds.S12);
			}
			DsPaint.text(c, name, left, cy, Math.max(1, room), ink);
			if (count > 0) {
				TitleSkin.count(c, badgeText, left + Math.min(DsPaint.width(c, name), room) + Ds.S8, cy, DsTheme.TEXT);
			}
			return;
		}
		int ink = TitleSkin.button(c, x, y, w, h, TitleSkin.Kind.SECONDARY, hover, press, focus, active);
		float size = Math.min(Ds.ICON_16, Math.min(w, h) - Ds.S8);
		TitleSkin.icon(c, icon, x + w / 2, cy, size, ink);
		if (active && dot.getAsBoolean()) {
			TitleSkin.dot(c, x + w / 2 + size / 2, cy - size / 2);
		}
		int count = active ? badge.getAsInt() : 0;
		if (count > 0) {
			syncBadge(count);
			float d = Ds.S12;
			float bw = Math.max(d, DsPaint.width(c, badgeText) + Ds.S4);
			DsPaint.surface(c, x + w - bw + Ds.S4, y - Ds.S4, bw, d, Ds.PILL, DsTheme.SURFACE_4, DsTheme.LINE_STRONG);
			DsPaint.textCentered(c, badgeText, x + w - bw / 2 + Ds.S4, y - Ds.S4 + d / 2, 0, DsTheme.TEXT);
		}
	}

	private void syncBadge(int count) {
		if (count != badgeCount) {
			badgeCount = count;
			badgeText.set(count > 9 ? "9+" : Integer.toString(count));
		}
	}
}
