package com.flintclient.client.control.rshift;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;

/**
 * An installed row's ⋯, drawn as Discover's row ⋯ is: Flint's pixel "more" (three square dots on whole pixels, crisp at every
 * scale) in the text colour, on the control's ghost face (a fill only on hover), the same height as Install.
 */
final class LibraryMoreButton extends DsIconButton {
	LibraryMoreButton(String name, Runnable action) {
		super(DsIcon.DOTS, name, action);
		size(DsButton.Size.SM);
		kind(DsButton.Kind.GHOST);
	}

	@Override
	protected void paint(Canvas c) {
		boolean on = enabled();
		float hv = on ? hover : 0;
		int fill = DsTheme.mix(DsTheme.alpha(DsTheme.HOVER, 0), DsTheme.HOVER, hv);
		if (on && press > 0) {
			fill = DsTheme.mix(fill, DsTheme.PRESS, press);
		}
		float r = Ds.rControl();
		DsPaint.surface(c, x, y, w, h, r, fill, 0);
		int ink = !on ? DsTheme.TEXT_4 : DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, Math.max(hv, focus));
		// Each dot 2 units square (whole pixels, at least 2), a dot apart: 10 units across, centred.
		int dot = Math.max(2, c.px(2));
		int span = 5 * dot;
		int x0 = c.px(x + w / 2) - span / 2;
		int y0 = c.px(y + h / 2) - dot / 2;
		for (int i = 0; i < 3; i++) {
			int dx = x0 + i * 2 * dot;
			c.fill(dx, y0, dx + dot, y0 + dot, ink);
		}
		DsPaint.focusRing(c, x, y, w, h, r, focus);
	}
}
