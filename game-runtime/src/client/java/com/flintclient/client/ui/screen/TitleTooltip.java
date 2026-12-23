package com.flintclient.client.ui.screen;

import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.FlintTooltip;
import com.flintclient.client.ui.kit.TipPlace;
import com.flintclient.client.ui.kit.ds.DsType;
import com.flintclient.client.ui.widget.TitleSkin;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.jspecify.annotations.Nullable;

/**
 * The title screen's tooltips (review 12-20): at the buttons' label size, in the menu's own units and through the same text path
 * as the labels, and never over the row below. A control in the button stack (the column and the squares) shows its tip above
 * itself, as wide as the stack at most and kept inside it; one elsewhere (the top bar) below, or above when below has no room,
 * as Flint's other tooltips.
 */
final class TitleTooltip {
	/** Padding and gap to the control, in units (the corner is the menu switch's). */
	private static final float PAD_X = 6;
	private static final float PAD_Y = 4;
	private static final float GAP = 3;
	/** Outside the stack, at most this wide (units: 360 px at 1080p). */
	private static final float MAX_W = 180;
	/** Kept this far inside the screen's edges (units: 24 px at 1080p, the top bar's own margin), so a tip under the top bar's
	 * right end lines up with its edge. */
	private static final float EDGE = 12;

	private static @Nullable List<TextLine> source;
	private static int wrapWidth = -1;
	private static float wrapScale = -1;
	private static final List<TextLine> LINES = new ArrayList<>();
	private static final List<TextLine> ROWS = new ArrayList<>();
	private static int titleRows;

	private TitleTooltip() {
	}

	/**
	 * Draws the pending tooltip, if any, and clears it. {@code stackLeft}/{@code stackRight}/{@code stackTop}/{@code stackBottom}:
	 * the button stack's bounds in GUI units (right ≤ left: none).
	 */
	static void draw(GuiGraphicsExtractor graphics, int screenW, int screenH, int stackLeft, int stackRight, int stackTop,
		int stackBottom) {
		draw(graphics, screenW, screenH, stackLeft, stackRight, stackTop, stackBottom, MenuLayout.pixels());
	}

	/**
	 * As {@link #draw(GuiGraphicsExtractor, int, int, int, int, int, int)}, in units of {@code px} pixels: Flint's parts on
	 * Minecraft's own title (VanillaTitleExtras) draw their tips with it, at Flint's size whatever the game's GUI scale is
	 * (review 12-22, N4).
	 */
	static void draw(GuiGraphicsExtractor graphics, int screenW, int screenH, int stackLeft, int stackRight, int stackTop,
		int stackBottom, float px) {
		List<TextLine> lines = FlintTooltip.pendingLines();
		ScreenRectangle near = FlintTooltip.pendingAnchor();
		FlintTooltip.clearPending();
		if (lines == null || lines.isEmpty() || near == null) {
			return;
		}
		graphics.nextStratum();
		Canvas c = Canvas.beginAtGuiScale(Frame.of(graphics), px);
		try {
			boolean inStack = stackRight > stackLeft && near.right() > stackLeft && near.left() < stackRight
				&& near.top() >= stackTop && near.bottom() <= stackBottom;
			int padX = c.px(PAD_X);
			int padY = c.px(PAD_Y);
			int gap = c.px(GAP);
			int sw = c.px(screenW);
			int sh = c.px(screenH);
			int boundL = inStack ? c.px(stackLeft) : 0;
			int boundR = inStack ? c.px(stackRight) : sw;
			int maxText = Math.max(c.px(40), Math.min(inStack ? boundR - boundL : Math.min(c.px(MAX_W), sw), sw) - 2 * padX);
			List<TextLine> rows = wrap(c, lines, maxText);
			int lineH = c.px(DsType.lineHeight(TitleSkin.LINK_TEXT));
			int textW = 0;
			for (TextLine row : rows) {
				textW = Math.max(textW, c.width(row));
			}
			textW = Math.min(textW, maxText);
			int w = textW + 2 * padX;
			int h = rows.size() * lineH + 2 * padY;
			int left = c.px(near.left());
			int top = c.px(near.top());
			int right = c.px(near.right());
			int bottom = c.px(near.bottom());
			int x;
			int y;
			if (inStack && top - gap - h >= 0) {
				y = top - gap - h;
				x = Math.clamp((left + right) / 2 - w / 2, boundL, Math.max(boundL, boundR - w));
			} else {
				long at = TipPlace.place(left, top, right - left, bottom - top, w, h, sw, sh, gap, false);
				x = TipPlace.x(at);
				y = TipPlace.y(at);
			}
			int edge = Math.min(c.px(EDGE), Math.max(0, (sw - w) / 2));
			x = Math.clamp(x, edge, Math.max(edge, sw - w - edge));
			if (!inStack) {
				// Under a control in a corner (the menu switch, the account pill), the tip lines up with that control's outer edge
				// (review 12-22, sw189-03).
				int corner = c.px(2 * EDGE);
				if (left <= corner && left + w <= sw) {
					x = left;
				} else if (sw - right <= corner && right - w >= 0) {
					x = right - w;
				}
			}
			// The menu switch's own surface, edge and corner (review 12-22, sw189-03: one surface style with the pill it explains),
			// always solid: the tip lies over the logo and the buttons.
			int fill = (com.flintclient.client.ui.kit.ds.DsTheme.light() ? com.flintclient.client.ui.kit.ds.DsTheme.SURFACE_1
				: com.flintclient.client.ui.kit.ds.DsTheme.over(com.flintclient.client.ui.kit.ds.DsTheme.SURFACE_1, com.flintclient.client.ui.kit.ds.DsTheme.WELL)) | 0xFF000000;
			int radius = Math.min(c.px(com.flintclient.client.ui.kit.ds.Ds.rControl()), h / 2);
			c.panel(x, y, w, h, radius, com.flintclient.client.ui.kit.ds.DsPaint.hairline(c), com.flintclient.client.ui.kit.ds.DsTheme.LINE, fill);
			int cy = y + padY + lineH / 2;
			for (int i = 0; i < rows.size(); i++) {
				TextLine row = rows.get(i);
				c.text(row, x + padX, c.baselineFor(row, cy), i < titleRows ? com.flintclient.client.ui.kit.ds.DsTheme.TEXT : com.flintclient.client.ui.kit.ds.DsTheme.TEXT_2, maxText);
				cy += lineH;
			}
		} finally {
			c.end();
		}
	}

	/** The tip's lines in the label face, wrapped to {@code maxPx}; worked out again only when the text or the width changes. */
	private static List<TextLine> wrap(Canvas c, List<TextLine> lines, int maxPx) {
		if (lines == source && maxPx == wrapWidth && c.unitScale() == wrapScale) {
			return ROWS;
		}
		source = lines;
		wrapWidth = maxPx;
		wrapScale = c.unitScale();
		LINES.clear();
		for (TextLine line : lines) {
			LINES.add(DsType.line(TitleSkin.LINK_TEXT, line.text()));
		}
		ROWS.clear();
		titleRows = 0;
		for (int i = 0; i < LINES.size(); i++) {
			TipPlace.wrap(c, LINES.get(i), maxPx, ROWS);
			if (i == 0) {
				titleRows = ROWS.size();
			}
		}
		return ROWS;
	}
}
