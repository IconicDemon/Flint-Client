package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.TextField;
import com.flintclient.client.ui.kit.Wrap;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A text field in a well. The kit's editing (selection, clipboard, IME, scrolling) with the 1.0.9 look: focus is a neutral
 * stronger border with a soft ring, never a red or accent outline that reads as an error; an error is the danger border plus a
 * message with an icon under the field (the field then asks for that room). Typing is silent.
 */
public class DsTextField extends TextField {
	private final @Nullable DsIcon leading;
	private int lookVersion = -1;
	/**
	 * The well colour the look was made with: Glass and Menu transparency make the theme's WELL see-through only while a screen draws
	 * (DsTheme.glassOn), so a look made outside that (the menu readied out of sight on 1.8.9) kept the solid well: an opaque black
	 * search box over the see-through page (review 12-22, round 3). Made again when the well differs.
	 */
	private int lookWell;
	private @Nullable String error;
	private final TextLine errorLine = new TextLine(DsType.BODY, "");
	/** The error, wrapped under the field (never cut short). */
	private final Wrap errorWrap = new Wrap(DsType.BODY, "");
	private float ring;

	public DsTextField(String placeholder, int maxLength) {
		this(placeholder, maxLength, null);
	}

	/** A field with an icon before the text (and a clear button once something is typed). */
	protected DsTextField(String placeholder, int maxLength, @Nullable DsIcon leading) {
		super(placeholder, maxLength, leading != null);
		this.leading = leading;
		this.h = Ds.H_MD;
		restyle();
	}

	/** Shows {@code message} under the field with the danger border; null clears it. */
	public DsTextField error(@Nullable String message) {
		String next = message == null || message.isEmpty() ? null : message;
		if (next == null ? error != null : !next.equals(error)) {
			error = next;
			errorLine.set(next == null ? "" : next);
			errorWrap.set(next == null ? "" : next);
			invalidate();
		}
		return this;
	}

	public @Nullable String errorText() {
		return error;
	}

	private void restyle() {
		lookVersion = DsTheme.version();
		lookWell = DsTheme.WELL;
		look(new Look(DsType.BODY, DsTheme.WELL, DsTheme.LINE_STRONG, DsTheme.LINE_FOCUS, DsTheme.LINE_FOCUS, Ds.rControl(), Ds.S12,
			Ds.ICON_SM, Ds.S8, DsTheme.TEXT, DsTheme.TEXT_3, 0));
	}

	@Override
	public float prefHeight(float width) {
		if (error == null) {
			return Ds.H_MD;
		}
		Canvas c = measure();
		int lines = errorWrap.lines(c, Math.max(1, c.px(width - Ds.ICON_SM - Ds.S8))).size();
		return Ds.H_MD + Ds.S24 + Math.max(0, lines - 1) * DsType.lineHeight(DsType.BODY);
	}

	@Override
	public String narration() {
		return super.narration() + (error != null ? ". Error: " + error : "");
	}

	@Override
	protected void paint(Canvas c) {
		if (lookVersion != DsTheme.version() || lookWell != DsTheme.WELL) {
			restyle();
		}
		float full = h;
		h = Math.min(full, Ds.H_MD);
		boolean active = focused() && enabled();
		ring = DsMotion.hover(ring, active);
		try {
			super.paint(c);
		} finally {
			h = full;
		}
		float box = Math.min(full, Ds.H_MD);
		float r = Ds.rControl();
		if (error != null) {
			int x0 = c.px(x);
			int y0 = c.px(y);
			c.ring(x0, y0, c.px(x + w) - x0, c.px(y + box) - y0, c.px(r), DsPaint.hairline(c), DsTheme.DANGER);
			float my = y + box + Ds.S12;
			DsIcons.drawCentered(c, DsIcon.ALERT_CIRCLE, x + Ds.ICON_SM / 2, my, Ds.ICON_SM, DsTheme.DANGER);
			float textW = w - Ds.ICON_SM - Ds.S8;
			List<TextLine> lines = errorWrap.lines(c, Math.max(1, c.px(textW)));
			float pitch = DsType.lineHeight(DsType.BODY);
			for (int i = 0; i < lines.size(); i++) {
				DsPaint.text(c, lines.get(i), x + Ds.ICON_SM + Ds.S8, my + i * pitch, 0, DsTheme.DANGER);
			}
		} else if (ring > 0.01F) {
			// The soft ring around a focused field: the ink at a whisper, never the accent.
			float g = 1.5F;
			int x0 = c.px(x - g);
			int y0 = c.px(y - g);
			c.ring(x0, y0, c.px(x + w + g) - x0, c.px(y + box + g) - y0, c.px(r + g), Math.max(1, c.px(g)),
				DsTheme.alpha(DsTheme.LINE_STRONG, ring));
		}
		if (leading != null) {
			int ink = !enabled() ? DsTheme.TEXT_4 : active ? DsTheme.TEXT_2 : DsTheme.TEXT_3;
			DsIcons.drawCentered(c, leading, x + Ds.S12 + Ds.ICON_SM / 2, y + box / 2, Ds.ICON_SM, ink);
		}
	}
}
