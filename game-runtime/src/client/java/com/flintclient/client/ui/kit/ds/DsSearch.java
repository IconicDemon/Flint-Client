package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import org.jspecify.annotations.Nullable;

/**
 * The search field: the search icon, the placeholder, a clear button once something is typed, and an optional shortcut hint
 * (a key cap such as "Ctrl F") at the right while it is empty and unfocused. Focus never looks like an error.
 */
public class DsSearch extends DsTextField {
	private @Nullable TextLine hint;

	public DsSearch(String placeholder) {
		super(placeholder, 64, DsIcon.SEARCH);
	}

	/** The key that focuses it, shown as a key cap while the field is empty ("Ctrl F"). */
	public DsSearch shortcutHint(@Nullable String keys) {
		this.hint = keys == null || keys.isEmpty() ? null : new TextLine(DsType.CAPTION, keys);
		return this;
	}

	@Override
	protected void paint(Canvas c) {
		super.paint(c);
		if (hint != null && state.isEmpty() && !focused()) {
			float hw = DsPaint.width(c, hint) + Ds.S12;
			float hh = DsChipFace.TAG_HEIGHT;
			float box = Math.min(h, Ds.H_MD);
			float hx = x + w - Ds.S8 - hw;
			float hy = y + (box - hh) / 2;
			DsPaint.surface(c, hx, hy, hw, hh, Ds.rTag(), DsTheme.SURFACE_3, DsTheme.LINE);
			DsPaint.textCentered(c, hint, hx + hw / 2, hy + hh / 2, 0, DsTheme.TEXT_3);
		}
	}
}
