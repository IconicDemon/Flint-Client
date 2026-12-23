package com.flintclient.client.ui.widget;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Icon;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import net.minecraft.network.chat.Component;

/**
 * A main-menu button (direction A): the icon at the left, the label centred, in the kit's button kinds. NEUTRAL is the kit's
 * secondary button (Singleplayer, Multiplayer, ...), ACCENT the view's highlighted one (Store: a secondary face with its icon in
 * the accent, never a solid accent fill, owner 12-20), DANGER a quiet ghost link
 * (Quit game: leaving is never the loud choice). Sentence case, Poppins, Tabler icons, silent.
 */
public final class MenuButton extends FlintButton {
	public enum Style {
		NEUTRAL,
		ACCENT,
		DANGER,
		/** The title screen's centred buttons (owner 12-20): words only, the vanilla-shaped face ({@link TitleSkin#titleButton}). */
		TITLE,
		/** The title screen's main action (Multiplayer): the same face filled with the theme's accent ({@link TitleSkin#tile}). */
		TITLE_ACCENT,
		/** The title screen's text links (Options · Quit): words only in the secondary ink, brightening on hover. */
		LINK,
		/** The title screen's seasonal event (r6): the season's orange face, a pixel icon before the words, a small NEW chip. */
		EVENT
	}

	/** A Flint pixel icon (navicons) before the words, and a small chip on the top-right corner (the event button). */
	private @org.jspecify.annotations.Nullable String pixelIcon;
	private final TextLine chip = new TextLine(TitleSkin.CHIP_TEXT, "", 0.04F);
	private boolean chipShown;

	/**
	 * A Flint pixel icon ({@code textures/gui/navicons/<name>.png}) before the words (the event button's gift), or in the icon's
	 * place on the other faces (Utilities' rows); the {@link DsIcon} stays the stand-in if the picture can't be read.
	 */
	public MenuButton pixelIcon(String name) {
		this.pixelIcon = name;
		return this;
	}

	/** A small chip on the top-right corner ("NEW"). */
	public MenuButton chip(String words) {
		return chip(words, () -> true);
	}

	/** {@link #chip(String)} while {@code shown} says so (NEW until the event is opened). */
	public MenuButton chip(String words, java.util.function.BooleanSupplier shown) {
		chip.set(words);
		chipShown = !words.isEmpty();
		chipWhen = shown;
		return this;
	}

	private java.util.function.BooleanSupplier chipWhen = () -> true;

	/** Kept for the pages that size their controls with it (menu units). */
	public static final float RADIUS = 4.0F;

	private final Style style;
	private final @org.jspecify.annotations.Nullable DsIcon icon;
	private final TextLine label;
	private java.util.function.IntSupplier count = () -> 0;
	private final TextLine countText = DsType.line(DsType.CAPTION, "");
	private int shownCount;
	/** While true, a small accent dot at the right end (something new behind it: What's new). */
	private java.util.function.BooleanSupplier dot = () -> false;

	public MenuButton(Component message, @org.jspecify.annotations.Nullable Icon icon, Style style, Runnable action) {
		this(message, TitleSkin.kit(icon), style, action);
	}

	public MenuButton(Component message, @org.jspecify.annotations.Nullable DsIcon icon, Style style, Runnable action) {
		super(message, action);
		this.style = style;
		this.icon = style == Style.DANGER && icon == null ? DsIcon.POWER : icon;
		this.label = DsType.line(style == Style.TITLE || style == Style.TITLE_ACCENT || style == Style.EVENT ? TitleSkin.BUTTON_TEXT : style == Style.LINK ? TitleSkin.LINK_TEXT
			: style == Style.ACCENT ? DsType.STRONG : DsType.LABEL, style == Style.LINK ? linkWords(message.getString()) : message.getString());
	}

	/** A link's words: without a trailing ellipsis ("Options...", Minecraft's button, reads as cut off in a link). Pure. */
	static String linkWords(String words) {
		String s = words.strip();
		if (s.endsWith("...")) {
			s = s.substring(0, s.length() - 3);
		} else if (s.endsWith("\u2026")) {
			s = s.substring(0, s.length() - 1);
		}
		return s.strip();
	}

	/** The title's buttons answer the pointer quicker (owner 12-21, 11:05 PM: hover and press ease in about 90 ms). */
	@Override
	protected float hoverMillis() {
		return style == Style.TITLE || style == Style.TITLE_ACCENT || style == Style.LINK ? TitleSkin.HOVER_MILLIS : super.hoverMillis();
	}

	/**
	 * Draws {@code words} on the face instead of the button's name: a shorter word where the name can't fit every window (the
	 * title's "Partners" for Partnered Servers, owner 12-22: no cut label on the main screen). The name stays the button's
	 * message, so it is still what is read aloud and what QA finds it by.
	 */
	public MenuButton face(Component words) {
		face = words.getString();
		label.set(face);
		return this;
	}

	/** See {@link #face}; null: the message. */
	private @org.jspecify.annotations.Nullable String face;

	/** Its words' width in units at {@code c}'s scale (a text link is sized to them). */
	public int labelWidth(Canvas c) {
		return (int) Math.ceil(DsPaint.width(c, label));
	}

	/** Shows {@code count} in a small neutral pill at the button's right, when it is above 0. */
	public MenuButton count(java.util.function.IntSupplier count) {
		this.count = count;
		return this;
	}

	/** Shows a small accent dot at the button's right end while {@code unseen} answers true. */
	public MenuButton dot(java.util.function.BooleanSupplier unseen) {
		this.dot = unseen;
		return this;
	}

	/** A short status at the row's right end, before the dot ("Ready"); empty for none. Plain words: no pill, no glow. */
	public MenuButton status(java.util.function.Supplier<String> words) {
		this.status = words;
		return this;
	}

	private java.util.function.Supplier<String> status = () -> "";
	private final TextLine statusText = DsType.line(DsType.CAPTION, "");

	@Override
	public void setMessage(Component message) {
		super.setMessage(message);
		if (label != null) {
			label.set(face != null ? face : message.getString());
		}
	}

	@Override
	protected void paint(Canvas c) {
		float x = getX();
		float y = getY();
		float w = getWidth();
		float h = getHeight();
		if (style == Style.LINK) {
			// On the quiet bar the screen draws under both links (TitleSkin.linkBar): the theme's text (#E9E5E0 on dark, ink on
			// Ice Cream); hover or keyboard focus turns the words the accent with a one-pixel underline. No face of its own, no glow.
			int ink = active ? DsTheme.mix(DsTheme.light() ? DsTheme.TEXT : 0xFFE9E5E0, DsTheme.ACCENT_TEXT, Math.max(hover, focus))
				: DsTheme.TEXT_4;
			float ty = TitleSkin.titleTextY(y, h, press);
			DsPaint.textCentered(c, label, x + w / 2, ty, w, ink);
			if (active && Math.max(hover, focus) > 0.5F) {
				int tw = c.px(DsPaint.width(c, label));
				int lx = c.px(x + w / 2) - tw / 2;
				int ly = c.px(ty + 6.0F);
				c.fill(lx, ly, lx + tw, ly + Math.max(1, c.px(0.5F)), ink);
			}
			return;
		}
		if (style == Style.EVENT) {
			int ink = TitleSkin.event(c, x, y, w, h, hover, press, focus, active);
			float ty = TitleSkin.titleTextY(y, h, press);
			com.flintclient.client.platform.Texture gift = pixelIcon == null ? null : com.flintclient.client.render.NavIcons.get(pixelIcon);
			// The icon at a whole multiple of 16 px (32 at 1080p), centred with the words as one group.
			int size = Math.max(16, Math.round(c.px(h) * 0.6F / 16.0F) * 16);
			int gap = c.px(Ds.S4 + 1);
			// The words fit the face (a long event name or translation is cut short with an ellipsis, as the other buttons').
			int room = Math.max(1, c.px(x + w - Ds.S12) - c.px(x + Ds.S12) - (gift == null ? 0 : size + gap));
			int textW = Math.min(room, c.px(DsPaint.width(c, label)));
			int group = (gift == null ? 0 : size + gap) + textW;
			int left = c.px(x + w / 2) - group / 2;
			if (gift != null) {
				c.texture(gift, left, c.px(ty) - size / 2, size, size, 16, 16, active ? 0xFFFFFFFF : 0x80FFFFFF);
				left += size + gap;
			}
			c.text(label, left, c.baselineFor(label, c.px(ty)), ink, room);
			if (chipShown && chipWhen.getAsBoolean()) {
				// NEW: a solid white tab with SemiBold ink capitals (11 px at 1080p, 3.5 px of air above and below, 8 px at the
				// sides), inset from the button's right end and centred on its top edge: never past the button's side.
				float ph = Ds.S16 + 1;
				float pw = DsPaint.width(c, chip) + Ds.S12 + Ds.S4;
				float bx = x + w - pw - Ds.S8;
				float by = y - ph / 2;
				int px0 = c.px(bx);
				int py0 = c.px(by);
				c.panel(px0, py0, c.px(bx + pw) - px0, c.px(by + ph) - py0, Math.max(1, c.px(2.0F)), 0, 0, 0xFFFFFFFF);
				DsPaint.textCentered(c, chip, bx + pw / 2, by + ph / 2, 0, 0xFF221A1C);
			}
			return;
		}
		if (style == Style.TITLE || style == Style.TITLE_ACCENT) {
			int ink = TitleSkin.tile(c, x, y, w, h, hover, press, focus, active, style == Style.TITLE_ACCENT);
			float ty = TitleSkin.titleTextY(y, h, press);
			if (active && dot.getAsBoolean()) {
				TitleSkin.dot(c, x + w - Ds.S12, ty);
			}
			DsPaint.textCentered(c, label, x + w / 2, ty, w - 2 * Ds.S8, ink);
			return;
		}
		TitleSkin.Kind kind = switch (style) {
			case DANGER -> TitleSkin.Kind.GHOST;
			default -> TitleSkin.Kind.SECONDARY;
		};
		int ink = TitleSkin.button(c, x, y, w, h, kind, hover, press, focus, active);
		if (style == Style.DANGER && active) {
			// The quiet link: grey words that brighten on hover.
			ink = DsTheme.mix(DsTheme.TEXT_3, DsTheme.TEXT, Math.max(hover, focus));
		}
		float cy = y + h / 2;
		float iconSize = Ds.ICON_16;
		if (style == Style.DANGER) {
			// A link: icon and words centred together.
			float textW = DsPaint.width(c, label);
			float group = (icon == null ? 0 : iconSize + Ds.S8) + textW;
			float left = x + (w - group) / 2;
			if (icon != null) {
				TitleSkin.icon(c, icon, left + iconSize / 2, cy, iconSize, ink);
				left += iconSize + Ds.S8;
			}
			DsPaint.text(c, label, left, cy, 0, ink);
			return;
		}
		float pad = h >= Ds.H_LG ? Ds.S24 : Ds.S16;
		com.flintclient.client.platform.Texture pixel = pixelIcon == null ? null : com.flintclient.client.render.NavIcons.get(pixelIcon);
		if (pixel != null) {
			// Flint's pixel icon in the icon's place, at a whole multiple of 16 px (16 at 720p and under, 32 at 1080p).
			int size = Math.max(16, Math.round(c.px(iconSize) / 16.0F) * 16);
			c.texture(pixel, c.px(x + pad + iconSize / 2) - size / 2, c.px(cy) - size / 2, size, size, 16, 16,
				active ? 0xFFFFFFFF : 0x80FFFFFF);
		} else if (icon != null) {
			int iconInk = style == Style.ACCENT && active ? DsTheme.ACCENT_MARK : ink;
			TitleSkin.icon(c, icon, x + pad + iconSize / 2, cy, iconSize, iconInk);
		}
		boolean dotted = active && dot.getAsBoolean();
		if (dotted) {
			TitleSkin.dot(c, x + w - pad - Ds.S4, cy);
		}
		String words = status.get();
		if (!words.isEmpty()) {
			if (!words.equals(statusText.text())) {
				statusText.set(words);
			}
			float right = x + w - pad - (dotted ? Ds.S12 + Ds.S4 : 0);
			float sw = DsPaint.width(c, statusText);
			DsPaint.text(c, statusText, right - sw, cy, 0, active ? DsTheme.TEXT_2 : DsTheme.TEXT_4);
		}
		// Words alone take the whole face but a small pad each side (the Menu sizes presets).
		float room = w - 2 * (icon == null ? Ds.S8 : pad + iconSize + Ds.S8);
		DsPaint.textCentered(c, label, x + w / 2, cy, room, ink);
		int n = count.getAsInt();
		if (n > 0) {
			if (n != shownCount) {
				shownCount = n;
				countText.set(n > 999 ? "999+" : Integer.toString(n));
			}
			float pw = Math.max(Ds.S20, DsPaint.width(c, countText) + Ds.S12);
			TitleSkin.count(c, countText, x + w - pad - pw, cy, DsTheme.TEXT_2);
		}
	}
}
