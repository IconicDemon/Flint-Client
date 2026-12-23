package com.flintclient.client.ui.widget;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Icon;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * A small control inside one of the main menu's cards, on or under a {@link CardRow}: an icon on its own (an account's
 * remove button, which shows as the pointer comes onto its row), a short label with an optional icon (Remove, Keep,
 * Copy link, Cancel), an outlined button (Cosmetics, Skin layers, an account's Switch) or a quiet link (Add offline account,
 * Manage accounts, Use). It shows only while {@link #shown()}; the screen keeps it out of reach otherwise.
 */
public final class CardChip extends FlintButton {
	/** How the chip looks. */
	public enum Kind {
		/** An icon alone, faint until its row is under the pointer; red on hover (removing). */
		ICON,
		/** A quiet label on the card's surface. */
		NEUTRAL,
		/** A red label: the step that can't be undone. */
		DANGER,
		/** A button with a line round it on a raised surface (the account card's Cosmetics, Skin layers and Switch). */
		OUTLINE,
		/** Words and an icon with no surface, brightening under the pointer (Add offline account, Manage accounts, Use). */
		LINK
	}

	/** Height in GUI units of a labelled chip. */
	public static final int HEIGHT = 11;
	/** Width and height of an icon chip. */
	public static final int ICON_SIZE = 11;
	/** Height of an outlined button (35 px at GUI 2 in the account card's design). */
	public static final int BUTTON_HEIGHT = 18;
	/** Height of a link's hit area. */
	public static final int LINK_HEIGHT = 13;
	private static final float PAD = 3.4F;
	private static final float BUTTON_PAD = 7.5F;
	private static final float RADIUS = 2.0F;
	private static final float BUTTON_RADIUS = 4.0F;
	private static final float GLYPH = 7.0F;
	private static final float GLYPH_GAP = 2.0F;
	private static final float DS_GLYPH = 7.0F;
	private static final float DS_GLYPH_GAP = 4.0F;

	private final Kind kind;
	private final @Nullable Icon icon;
	private final @Nullable DsIcon dsIcon;
	private final @Nullable TextLine label;
	private final @Nullable Supplier<String> labelSource;
	private final BooleanSupplier shown;
	/** For an icon chip or a Switch: its row, whose hover brings it in. */
	private final @Nullable FlintButton row;
	/** For a row's link (Use): how far right of its place its words rest while the row isn't under the pointer, in GUI units. */
	private float slide;

	private CardChip(Component message, Kind kind, @Nullable Icon icon, @Nullable DsIcon dsIcon, @Nullable Supplier<String> label,
		@Nullable FlintButton row, BooleanSupplier shown, Runnable action) {
		super(message, action);
		this.kind = kind;
		this.icon = icon;
		this.dsIcon = dsIcon;
		this.labelSource = label;
		this.label = label == null ? null : new TextLine(kind == Kind.LINK ? DsType.LABEL : DsType.STRONG, label.get());
		this.row = row;
		this.shown = shown;
	}

	/** An icon alone on {@code row}, coming in with the row's hover. */
	public static CardChip icon(Component name, Icon icon, FlintButton row, BooleanSupplier shown, Runnable action) {
		return new CardChip(name, Kind.ICON, icon, null, null, row, shown, action);
	}

	/** A labelled chip ({@code label} read every frame: "Copy link", then "Copied"). */
	public static CardChip label(Kind kind, @Nullable Icon icon, Supplier<String> label, BooleanSupplier shown, Runnable action) {
		return new CardChip(Component.literal(label.get()), kind, icon, null, label, null, shown, action);
	}

	/** An outlined button or a link ({@link Kind#OUTLINE}, {@link Kind#LINK}) with a kit icon before its words. */
	public static CardChip button(Kind kind, @Nullable DsIcon icon, Supplier<String> label, BooleanSupplier shown, Runnable action) {
		return new CardChip(Component.literal(label.get()), kind, null, icon, label, null, shown, action);
	}

	/** An account row's Switch: an outlined button with its word only, coming in with {@code row}'s hover. */
	public static CardChip rowSwitch(Supplier<String> label, FlintButton row, BooleanSupplier shown, Runnable action) {
		return new CardChip(Component.literal(label.get()), Kind.OUTLINE, null, null, label, row, shown, action);
	}

	/**
	 * An account row's quiet word (an offline account's Use), always there: its words end at the right of its box under the
	 * pointer, and rest {@code slide} units further right otherwise (where the row's bin comes in with the hover).
	 */
	public static CardChip rowLink(Supplier<String> label, FlintButton row, float slide, BooleanSupplier shown, Runnable action) {
		CardChip chip = new CardChip(Component.literal(label.get()), Kind.LINK, null, null, label, row, shown, action);
		chip.slide = slide;
		return chip;
	}

	/** Whether it is part of the card now (a removal asked about, a sign-in waiting...). */
	public boolean shown() {
		return shown.getAsBoolean();
	}

	/** The width in GUI units that fits the label (and icon). */
	public int preferredWidth(Canvas c) {
		if (label == null) {
			return ICON_SIZE;
		}
		float text = c.width(label) / c.unitScale();
		boolean kit = dsIcon != null;
		float glyph = kit ? DS_GLYPH + DS_GLYPH_GAP : icon == null ? 0 : GLYPH + GLYPH_GAP;
		float pad = kind == Kind.OUTLINE ? BUTTON_PAD : kind == Kind.LINK ? 2.0F : PAD;
		return Math.round(pad * 2 + text + glyph + 0.5F);
	}

	@Override
	protected void paint(Canvas c) {
		int x = c.px(getX());
		int y = c.px(getY());
		int w = c.px(getWidth());
		int h = c.px(getHeight());
		FlintButton under = row;
		float reveal = Math.max(Math.max(hover, focus), under == null || kind == Kind.LINK ? 1.0F : under.lit());
		if (reveal <= 0.01F) {
			return;
		}
		float opacity = c.opacity();
		c.setOpacity(opacity * reveal);
		try {
			int zoomed = 0;
			if (press > 0.01F) {
				// A press dips the chip a little and lets it back.
				c.pushZoom(1.0F - 0.06F * press, x + w / 2.0F, y + h / 2.0F);
				zoomed = 1;
			}
			float lift = Math.max(hover, focus);
			int radius = kind == Kind.ICON ? Math.min(w, h) / 2 : c.px(kind == Kind.OUTLINE ? BUTTON_RADIUS : RADIUS);
			int fill = switch (kind) {
				case ICON -> DsTheme.alpha(active ? 0x33E07D70 : DsTheme.HOVER, lift);
				case NEUTRAL -> DsTheme.mix(DsTheme.HOVER, DsTheme.SELECTED, lift);
				case DANGER -> DsTheme.mix(0xFF8E2F26, 0xFFA8382D, lift);
				case OUTLINE -> DsTheme.mix(DsTheme.SURFACE_2, DsTheme.SURFACE_3, lift);
				case LINK -> 0;
			};
			if ((fill >>> 24) != 0) {
				c.roundRect(x, y, w, h, radius, fill);
			}
			int line = Math.max(1, Math.round(c.scale() / 4.0F));
			if (kind == Kind.OUTLINE) {
				c.ring(x, y, w, h, radius, line, DsTheme.mix(DsTheme.LINE, DsTheme.LINE_STRONG, lift));
			}
			if (focus > 0.5F) {
				c.ring(x, y, w, h, radius, line, DsTheme.alpha(DsTheme.ACCENT, focus));
			}
			int ink = switch (kind) {
				case ICON -> !active ? DsTheme.alpha(DsTheme.TEXT_3, 0.6F) : DsTheme.mix(DsTheme.TEXT_3, DsTheme.DANGER, lift);
				case NEUTRAL -> DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, lift);
				case DANGER -> 0xFFFFF4F2;
				case OUTLINE -> DsTheme.TEXT;
				case LINK -> DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, lift);
			};
			if (!active && kind != Kind.ICON) {
				ink = DsTheme.alpha(ink, 0.5F);
			}
			TextLine text = label;
			Supplier<String> source = labelSource;
			if (text == null || source == null) {
				int size = c.px(GLYPH);
				if (icon != null) {
					c.icon(icon, x + (w - size) / 2, y + (h - size) / 2, size, ink);
				}
			} else {
				text.set(source.get());
				boolean kit = dsIcon != null;
				int glyph = kit ? c.px(DS_GLYPH) : icon == null ? 0 : c.px(GLYPH);
				int gap = kit ? c.px(DS_GLYPH_GAP) : icon == null ? 0 : c.px(GLYPH_GAP);
				int content = glyph + gap + c.width(text);
				int left = kind == Kind.LINK ? x + c.px(2.0F) : x + (w - content) / 2;
				if (kind == Kind.LINK && under != null) {
					left = x + w - c.px(2.0F) - content + Math.round((1.0F - under.lit()) * c.px(slide));
				}
				int middle = y + h / 2;
				DsIcon kitIcon = dsIcon;
				if (kitIcon != null) {
					DsIcons.drawPx(c, kitIcon, left, middle - glyph / 2, glyph, ink);
				} else if (icon != null) {
					c.icon(icon, left, middle - glyph / 2, glyph, ink);
				}
				c.text(text, left + glyph + gap, c.baselineFor(text, middle), ink);
			}
			if (zoomed > 0) {
				c.popOffset();
			}
		} finally {
			c.setOpacity(opacity);
		}
	}

}
