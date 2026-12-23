package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Wrap;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.jspecify.annotations.Nullable;

/**
 * A settings or list row: an optional icon (or a {@link #leading} picture), the title with an optional description under it,
 * an optional {@link #note} under that, and the control on the right (24 px in from the edge), 56 px tall (64 with a
 * description). Text never cuts: the title, description, note and unavailable reason wrap, and the row grows to fit them
 * ({@link #prefHeight}). The control is clamped to half the row. The reset arrow sits before the control while the value
 * differs from its default. An unavailable row dims its label and control and says why under the title. A row with
 * {@link #onClick} is itself a control (a link to a page: a chevron shows when it has no control).
 */
public class DsListRow extends Node {
	/** The changed-from-default dot, in units (4 px). */
	private static final float CHANGED_DOT = 2;
	private final TextLine title;
	private final @Nullable TextLine description;
	private @Nullable DsIcon icon;
	private @Nullable Node control;
	private @Nullable DsReset reset;
	private @Nullable Runnable action;
	private @Nullable String unavailable;
	private final TextLine reason = new TextLine(DsType.BODY, "");
	private boolean divider = true;
	/** The wrapped texts (lines cached per width and scale: nothing is allocated per frame). */
	private final Wrap titleWrap;
	private final @Nullable Wrap descriptionWrap;
	private final Wrap reasonWrap = new Wrap(DsType.BODY, "");
	private final Wrap noteWrap = new Wrap(DsType.BODY, "");
	private @Nullable Node leading;
	/** A leading picture's box, in units (32 px). */
	private static final float LEADING = 16;
	/** The space above and below the text block, in units (13 px: one line plus a description is an 84 px row, {@link Ds#ROW_DESC}). */
	private static final float V_PAD = 6.5F;

	public DsListRow(String title, @Nullable String description) {
		this.title = new TextLine(DsType.LABEL, title);
		this.description = description == null || description.isEmpty() ? null : new TextLine(DsType.BODY, description);
		this.titleWrap = new Wrap(DsType.LABEL, title);
		this.descriptionWrap = this.description == null ? null : new Wrap(DsType.BODY, description);
		this.h = this.description == null ? Ds.ROW : Ds.ROW_DESC;
		name(title);
	}

	public DsListRow icon(@Nullable DsIcon icon) {
		this.icon = icon;
		return this;
	}

	/**
	 * A picture where the icon goes (an item, a skin head, a pack thumbnail): {@code node} gets a 32 px box, centred on the
	 * first line block; null removes it. Replaces the icon.
	 */
	public DsListRow leading(@Nullable Node node) {
		if (leading != null) {
			remove(leading);
		}
		leading = node;
		if (node != null) {
			add(node);
		}
		invalidate();
		return this;
	}

	/**
	 * A line under the description that can change at run time (null hides it), in the warning ink: "Also used by Zoom", "Needs
	 * a restart". It wraps like the rest; the row grows.
	 */
	public DsListRow note(@Nullable String text) {
		String value = text == null ? "" : text;
		if (!value.equals(noteWrap.text())) {
			noteWrap.set(value);
			invalidate();
		}
		return this;
	}

	/** The control on the right (a toggle, slider, dropdown, button, key bind ...); its accessible name becomes the title. */
	public DsListRow control(@Nullable Node node) {
		if (control != null) {
			remove(control);
		}
		control = node;
		if (node != null) {
			if (!node.hasName()) {
				node.name(title.text());
			}
			add(node);
		}
		return this;
	}

	public @Nullable Node control() {
		return control;
	}

	/** Shows the reset arrow while {@code isDefault} is false; {@code reset} puts the default back. */
	public DsListRow reset(BooleanSupplier isDefault, Runnable resetAction) {
		if (reset != null) {
			remove(reset);
		}
		reset = add(new DsReset(isDefault, resetAction));
		return this;
	}

	/** Makes the whole row a control (opens a page). */
	public DsListRow onClick(@Nullable Runnable action) {
		this.action = action;
		return this;
	}

	/** Greys the row out and shows {@code why} (null makes it available again). */
	public DsListRow unavailable(@Nullable String why) {
		this.unavailable = why;
		reason.set(why == null ? "" : why);
		reasonWrap.set(why == null ? "" : why);
		invalidate();
		if (control != null) {
			if (why == null) {
				control.setEnabled(true);
			} else {
				control.setDisabled(why);
			}
		}
		return this;
	}

	public DsListRow divider(boolean on) {
		this.divider = on;
		return this;
	}

	@Override
	public boolean interactive() {
		return action != null;
	}

	@Override
	public boolean focusable() {
		return action != null;
	}

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		return action != null && button == Kit.LEFT_BUTTON;
	}

	@Override
	public void mouseUp(float mx, float my, int button) {
		if (button == Kit.LEFT_BUTTON && containsPoint(mx, my)) {
			activate();
		}
	}

	@Override
	public void activate() {
		if (action != null && enabled() && unavailable == null) {
			action.run();
		}
	}

	@Override
	public float prefHeight(float width) {
		float base = description == null && unavailable == null && noteWrap.text().isEmpty() ? Ds.ROW : Ds.ROW_DESC;
		return Math.max(base, textBlock(measure(), textWidth(width)) + 2 * V_PAD);
	}

	/** The text column's width in a row {@code width} wide (the reset arrow's room is kept so text never rewraps on a change). */
	private float textWidth(float width) {
		float used = Ds.S24 + leadWidth() + Ds.S24;
		if (control != null) {
			used += Math.min(control.prefWidth(), width * 0.5F) + Ds.S16;
		} else if (action != null) {
			used += Ds.ICON_SM + Ds.S8;
		}
		if (reset != null) {
			used += Ds.H_SM + Ds.S8;
		}
		return Math.max(Ds.S24, width - used);
	}

	private float leadWidth() {
		return leading != null ? LEADING + Ds.S12 : icon != null ? Ds.ICON_MD + Ds.S16 : 0;
	}

	/** The wrapped text that shows under the title (the reason while unavailable, else the description). */
	private @Nullable Wrap sub() {
		return unavailable != null ? reasonWrap : descriptionWrap;
	}

	/** The height of the title, description or reason, and note, wrapped to {@code widthUnits}. */
	private float textBlock(Canvas c, float widthUnits) {
		int px = Math.max(1, c.px(widthUnits));
		float total = titleWrap.lines(c, px).size() * DsType.lineHeight(DsType.LABEL);
		Wrap sub = sub();
		if (sub != null && !sub.text().isEmpty()) {
			total += sub.lines(c, px).size() * DsType.lineHeight(DsType.BODY);
		}
		if (!noteWrap.text().isEmpty()) {
			total += noteWrap.lines(c, px).size() * DsType.lineHeight(DsType.BODY);
		}
		return total;
	}

	@Override
	protected void layout() {
		float right = x + w - Ds.S24;
		if (control != null) {
			float cw = Math.min(control.prefWidth(), w * 0.5F);
			float ch = control.prefHeight(cw);
			control.setBounds(right - cw, y + (h - ch) / 2, cw, ch);
			right -= cw + Ds.S8;
		}
		if (reset != null) {
			float s = Ds.H_SM;
			reset.setBounds(right - s, y + (h - s) / 2, s, s);
		}
		if (leading != null) {
			leading.setBounds(x + Ds.S24, y + (h - LEADING) / 2, LEADING, LEADING);
		}
	}

	private float textLeft() {
		return x + Ds.S24 + leadWidth();
	}

	private float textRight() {
		return textLeft() + textWidth(w);
	}

	/** Draws {@code wrap}'s lines from {@code top}, {@code pitch} apart; returns the y under them. */
	private static float lines(Canvas c, Wrap wrap, float left, float top, float widthUnits, float pitch, int argb) {
		List<TextLine> shown = wrap.lines(c, Math.max(1, c.px(widthUnits)));
		for (int i = 0; i < shown.size(); i++) {
			DsPaint.text(c, shown.get(i), left, top + pitch * i + pitch / 2, 0, argb);
		}
		return top + pitch * shown.size();
	}

	@Override
	protected void paint(Canvas c) {
		boolean off = unavailable != null || !enabled();
		if (action != null && !off && hover > 0.01F) {
			DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.alpha(DsTheme.HOVER, hover), 0);
		} else if (hover > 0.01F && control != null && !off) {
			DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.alpha(DsTheme.HOVER, hover * 0.6F), 0);
		}
		float left = textLeft();
		float maxW = Math.max(0, textRight() - left);
		if (icon != null && leading == null) {
			DsIcons.drawCentered(c, icon, x + Ds.S24 + Ds.ICON_MD / 2, y + h / 2, Ds.ICON_MD, off ? DsTheme.TEXT_4 : DsTheme.TEXT_2);
		}
		int titleInk = off ? DsTheme.TEXT_4 : DsTheme.TEXT;
		float lhTitle = DsType.lineHeight(DsType.LABEL);
		float lhBody = DsType.lineHeight(DsType.BODY);
		float top = y + (h - textBlock(c, maxW)) / 2;
		float titleY = top + lhTitle / 2;
		float under = lines(c, titleWrap, left, top, maxW, lhTitle, titleInk);
		Wrap sub = sub();
		if (sub != null && !sub.text().isEmpty()) {
			under = lines(c, sub, left, under, maxW, lhBody, off ? DsTheme.TEXT_4 : DsTheme.TEXT_3);
		}
		if (!noteWrap.text().isEmpty()) {
			lines(c, noteWrap, left, under, maxW, lhBody, off ? DsTheme.TEXT_4 : DsTheme.WARNING);
		}
		if (reset != null && reset.active() && !off) {
			// Changed from the default (direction A): a small accent dot before the label, with the reset arrow by the control.
			int d = Math.max(2, c.px(CHANGED_DOT));
			int dx = c.px(left - Ds.S8 - CHANGED_DOT / 2) - d / 2;
			int dy = c.px(titleY) - d / 2;
			c.roundRect(dx, dy, d, d, d / 2, DsTheme.ACCENT_MARK);
		}
		if (action != null && control == null) {
			DsIcons.drawCentered(c, DsIcon.CHEVRON_RIGHT, x + w - Ds.S24 - Ds.ICON_SM / 2, y + h / 2, Ds.ICON_SM, DsTheme.TEXT_3);
		}
		if (divider) {
			DsPaint.divider(c, x + Ds.S24, y + h - 0.5F, w - 2 * Ds.S24, DsTheme.LINE);
		}
	}

	@Override
	protected void paintOver(Canvas c) {
		if (action != null) {
			DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
		}
	}

	/** The title's full text (for tooltips on cut-short titles and QA). */
	public String title() {
		return title.text();
	}

	@Override
	public String narration() {
		String text = title.text() + (description != null ? ", " + description.text() : "");
		return unavailable != null ? text + ". Unavailable: " + unavailable : withReason(text);
	}
}
