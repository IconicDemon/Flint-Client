package com.flintclient.client.ui.kit;

import com.flintclient.client.platform.Clock;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Palette;
import com.flintclient.client.ui.Motion;
import org.jspecify.annotations.Nullable;

/**
 * A vertical scroll area around one content node. The wheel moves a target that the view eases towards
 * with real frame time (instant when motion is reduced); a thin 3-unit thumb appears while the pointer is
 * over the view or it scrolls, and can be dragged. The position is kept when the content changes size
 * (only clamped), the content is clipped to the view, and a child focused from the keyboard is scrolled
 * into view. Offsets are applied in whole pixels, so everything inside moves together without shimmer.
 *
 * <p>Content ends softly at an edge with more to scroll beyond it: over a short band it fades out to nothing at the edge
 * ({@link Canvas#pushEdgeFade}: a real alpha fade of what is drawn there, not a colour painted over it), so it looks the same
 * over a see-through glass window as on a solid surface, costs next to nothing (everything is still drawn once), and needs no
 * GL of its own (VulkanMod and 1.8.9 alike). The fade at an edge grows in over the first band of scrolling that way.
 *
 * <p>One scroll bar rule everywhere (owner-eye #11): a {@link #BAR} (6 px) bar centred in its own {@link #BAR_SLOT} (8 px) strip
 * at the view's right edge, inside the view, with the content ending {@link #BAR_GAP} (16 px) before that strip, so the bar
 * never jams against a card, a tile or text. The content is always laid out {@link #GUTTER} narrower than the view: the bar
 * never covers a control at its right edge, a press in that strip always reaches the bar, and nothing reflows (a grid losing
 * a column, say) when the content grows long enough to scroll. Pages make the view {@code GUTTER} wider than their content
 * column, so rows line up with the page header either way. A {@link #flatBar} keeps at least the same gutter.
 */
public class ScrollView extends Node {
	/** The bar's width: 6 px (units are half a design pixel). */
	public static final float BAR = 3;
	/** The bar's own strip at the view's right edge, the bar centred in it: 8 px. */
	public static final float BAR_SLOT = 4;
	/** The clear space between the content's right edge and the bar's strip: 16 px. */
	public static final float BAR_GAP = 8;
	/** The strip at the right kept for the bar (units): the gap and the bar's strip, 24 px. */
	public static final float GUTTER = BAR_GAP + BAR_SLOT;
	/** The track's inset from the view's top and bottom. */
	private static final float BAR_INSET = 1.5F;
	private static final float MIN_THUMB = 16;
	/** The fade band's old reference step (the band is a share of it when no band is set; the wheel itself uses WheelStep). */
	private static final float WHEEL = 28;

	private static final long BAR_LINGER_MILLIS = 900;

	private final ScrollModel model = new ScrollModel();
	private final Node content;
	/** The offset currently applied to the content's position (snapped to whole pixels). */
	private float applied;
	private float barAlpha;
	private long scrolledAt;
	private boolean draggingThumb;
	private float grabOffset;
	/**
	 * A fixed-colour thumb (0: the kit's own white, shown only around scrolling); with one, the bar shows whenever the content
	 * overflows, and the gutter is kept only then.
	 */
	private int flatThumb;
	private float flatWheel = WHEEL;
	private float flatGutter;
	/**
	 * Whether a flat bar's gutter is kept whether or not the content overflows ({@link #steadyGutter}): the content is then the
	 * same width (the view minus the gutter) either way, so a page that makes the view its column plus {@link #GUTTER} keeps its
	 * rows on the column when the list is short.
	 */
	private boolean steadyGutter;
	/** The band the content fades out over at an edge with more beyond it (units; -1: a share of the wheel step, 0: none). */
	private float fadeUnits = -1;
	/** A band as a share of the wheel step, when none is set. */
	private static final float FADE_OF_WHEEL = 0.7F;

	public ScrollView(Node content) {
		this.content = add(content);
	}

	public Node content() {
		return content;
	}

	/**
	 * Fades the content out over {@code units} at the top and bottom edges while there is more to scroll that way (0: a hard
	 * edge). Without a call, the band is a share of the wheel step, so it scales with the page's own units.
	 */
	public ScrollView fadeEdges(float units) {
		this.fadeUnits = Math.max(0, units);
		return this;
	}

	/** The fading band in units. */
	private float fadeBand() {
		return fadeUnits >= 0 ? fadeUnits : FADE_OF_WHEEL * (flatThumb != 0 ? flatWheel : WHEEL);
	}

	/**
	 * A flat scroll bar: the thumb in {@code thumb}, shown only while there is overflow, {@code gutter} units kept for it only
	 * then (never less than {@link #GUTTER}: the kit's one bar rule); {@code wheel} only sizes the edge fade when no band is set
	 * (every wheel notch is {@link WheelStep}'s, the same everywhere). The bar sits where
	 * every bar does ({@link #barLeft}).
	 */
	public ScrollView flatBar(int thumb, float gutter, float wheel) {
		this.flatThumb = thumb;
		this.flatGutter = Math.max(gutter, GUTTER);
		this.flatWheel = wheel;
		return this;
	}

	/**
	 * Keeps a flat bar's gutter even when nothing overflows (the bar itself still shows only then): the content is laid out at
	 * the view's width minus the gutter, the same whether the list scrolls or not. The kit's {@code DsScroll} always does.
	 */
	public ScrollView steadyGutter(boolean on) {
		if (steadyGutter != on) {
			steadyGutter = on;
			invalidate();
		}
		return this;
	}

	/** The content's width in a view {@code viewW} wide that does ({@code overflows}) or doesn't scroll. Pure. */
	float contentWidth(float viewW, boolean overflows) {
		if (flatThumb == 0) {
			return Math.max(0, viewW - GUTTER);
		}
		return Math.max(0, viewW - (overflows || steadyGutter ? flatGutter : 0));
	}

	public ScrollModel model() {
		return model;
	}

	/** Jumps back to the top (a new page or search). */
	public void scrollToTop() {
		model.scrollTo(0, true);
		invalidate();
	}

	@Override
	protected boolean clips() {
		return true;
	}

	@Override
	public boolean interactive() {
		return true;
	}

	@Override
	protected void layout() {
		float contentWidth = contentWidth(w, false);
		float contentHeight = content.prefHeight(contentWidth);
		if (flatThumb != 0 && !steadyGutter && contentHeight > h + 0.5F) {
			// Overflow: keep the gutter for the bar and measure again at the narrower width.
			contentWidth = contentWidth(w, true);
			contentHeight = content.prefHeight(contentWidth);
		}
		model.setSizes(contentHeight, h);
		applied = snap(model.offset());
		content.setBounds(x, y - applied, contentWidth, contentHeight);
	}

	/** {@code offset} rounded to whole pixels at the screen's scale. */
	private float snap(float offset) {
		float scale = screen != null ? screen.unitScale() : 1.0F;
		return Math.round(offset * scale) / scale;
	}

	@Override
	public boolean scroll(float mx, float my, double amount) {
		if (!model.scrollable()) {
			return false;
		}
		// One wheel feel everywhere (WheelStep): a notch is a ninth of the window, eased; a fine delta moves 1:1 at once.
		WheelStep.apply(model, amount, wheelNotch(), h, WheelStep.fine(amount) || Kit.reduced());
		scrolledAt = Clock.millis();
		return true;
	}

	@Override
	protected void reveal(Node descendant) {
		if (!content.contains(descendant) || descendant == content) {
			return;
		}
		float top = descendant.y() - content.y();
		float before = model.target();
		model.ensureVisible(top, top + descendant.height(), 6);
		if (model.target() != before) {
			scrolledAt = Clock.millis();
		}
	}

	// ---------- thumb ----------

	private float trackTop() {
		return y + BAR_INSET;
	}

	private float trackLength() {
		return h - 2 * BAR_INSET;
	}

	/** The bar's left edge: centred in its strip at the view's right edge. */
	public float barLeft() {
		return x + w - BAR_SLOT + (BAR_SLOT - BAR) / 2;
	}

	/** Where the content may end at most: {@link #BAR_GAP} before the bar's strip. */
	public float contentRight() {
		return x + w - GUTTER;
	}

	private boolean onBar(float mx) {
		return model.scrollable() && mx >= x + w - GUTTER;
	}

	/** The bar's strip is the view's own, whatever the content puts under it. */
	@Override
	@Nullable Node hit(float px, float py) {
		if (visible() && containsPoint(px, py) && onBar(px)) {
			return this;
		}
		return super.hit(px, py);
	}

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		if (button != Kit.LEFT_BUTTON || !onBar(mx)) {
			return false;
		}
		float thumbTop = trackTop() + model.thumbPos(trackLength(), MIN_THUMB);
		float thumbSize = model.thumbSize(trackLength(), MIN_THUMB);
		// Grabbing the thumb keeps the grab point; clicking the track centres the thumb there.
		grabOffset = my >= thumbTop && my < thumbTop + thumbSize ? my - thumbTop : thumbSize / 2;
		draggingThumb = true;
		mouseDrag(mx, my);
		return true;
	}

	@Override
	public void mouseDrag(float mx, float my) {
		if (draggingThumb) {
			model.scrollTo(model.offsetForThumb(my - trackTop() - grabOffset, trackLength(), MIN_THUMB), true);
			scrolledAt = Clock.millis();
		}
	}

	@Override
	public void mouseUp(float mx, float my, int button) {
		draggingThumb = false;
	}

	// ---------- drawing ----------

	@Override
	protected void paintChildren(Canvas c) {
		float k = Kit.reduced() ? 1 : WheelStep.follow(Motion.frameSeconds());
		model.step(k);
		float next = snap(model.offset());
		if (next != applied) {
			content.offset(0, applied - next);
			applied = next;
		}
		if (flatThumb != 0 && model.maxOffset() <= 0 && applied == 0) {
			// Nothing to scroll: no clip either (a scissor is rounded inwards to whole GUI units, which would shave the
			// content's edges at no gain).
			super.paintChildren(c);
			return;
		}
		int x0 = px0(c);
		int y0 = py0(c);
		int x1 = x0 + pxW(c);
		int y1 = y0 + pxH(c);
		// The fade at each edge grows in over the first band's worth of scrolling that way, so a list at its top has no fade there.
		float band = fadeBand();
		int bandPx = Math.min(c.px(band), (y1 - y0) / 4);
		float top = bandPx >= 2 ? Math.min(1, applied / band) : 0;
		float bottom = bandPx >= 2 ? Math.min(1, (model.maxOffset() - applied) / band) : 0;
		boolean fades = top > 0.004F || bottom > 0.004F;
		c.pushClip(x0, y0, x1, y1);
		if (fades) {
			c.pushEdgeFade(y0, y0 + bandPx, top, y1 - bandPx, y1, bottom);
		}
		try {
			super.paintChildren(c);
		} finally {
			if (fades) {
				c.popEdgeFade();
			}
			c.popClip();
		}
	}

	/**
	 * The kit's scroll thumb for a list that scrolls itself rather than through a ScrollView (the one bar rule): a {@link #BAR}
	 * wide bar centred in the {@link #BAR_SLOT} strip that starts at {@code slotLeft}, from {@code top} for {@code size} units,
	 * in the text's tint ({@code hot}: under the pointer or held, a little stronger). Flat, no colour of its own.
	 */
	public static void paintThumb(Canvas c, float slotLeft, float top, float size, boolean hot) {
		float left = slotLeft + (BAR_SLOT - BAR) / 2;
		int tx = c.px(left);
		int ty = c.px(top);
		int tw = c.px(left + BAR) - tx;
		int th = c.px(top + size) - ty;
		if (tw > 0 && th > 0) {
			c.roundRectCorners(tx, ty, tw, th, tw / 2, Palette.withAlpha(Tokens.TEXT, hot ? 0.45F : 0.28F));
		}
	}

	@Override
	protected void paintOver(Canvas c) {
		if (!model.scrollable()) {
			barAlpha = 0;
			return;
		}
		boolean pointerIn = screen != null && containsPoint(screen.mouseX(), screen.mouseY());
		if (flatThumb != 0) {
			float size = model.thumbSize(trackLength(), MIN_THUMB);
			float top = trackTop() + model.thumbPos(trackLength(), MIN_THUMB);
			float left = barLeft();
			int tx = c.px(left);
			int ty = c.px(top);
			int tw = c.px(left + BAR) - tx;
			int th = c.px(top + size) - ty;
			c.roundRectCorners(tx, ty, tw, th, c.px(1.5F), flatThumb);
			return;
		}
		boolean recent = Clock.millis() - scrolledAt < BAR_LINGER_MILLIS;
		barAlpha = Kit.approach(barAlpha, pointerIn || recent || draggingThumb ? 1 : 0, 0.12F);
		if (barAlpha <= 0.01F) {
			return;
		}
		float size = model.thumbSize(trackLength(), MIN_THUMB);
		float top = trackTop() + model.thumbPos(trackLength(), MIN_THUMB);
		float left = barLeft();
		int tx = c.px(left);
		int ty = c.px(top);
		int tw = c.px(left + BAR) - tx;
		int th = c.px(top + size) - ty;
		boolean overBar = pointerIn && screen != null && onBar(screen.mouseX());
		float strength = draggingThumb ? 0.55F : overBar ? 0.45F : 0.28F;
		// Corners and fills: the thumb's length follows the content, which mustn't add an atlas mask per length.
		c.roundRectCorners(tx, ty, tw, th, tw / 2, Palette.withAlpha(Tokens.TEXT, strength * barAlpha));
	}
}
