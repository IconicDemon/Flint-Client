package com.flintclient.client.ui.widget;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.Motion;
import java.util.function.Consumer;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * The choice of main menu, in the top-left corner of Flint's menu and of Minecraft's title screen alike: a segmented control
 * in a well, words only ("Flint" and "Vanilla"), with the shown menu's half as the raised segment. It picks one of two menus,
 * so it is drawn in the theme's neutral surfaces ({@code DsTheme.SURFACE_4} on a {@code LINE_STRONG} edge), never in the
 * on/off switch colours ({@code DsTheme.SWITCH_*}, the accent for "on"), and has no glow. Picking the other half slides the
 * segment across (widening or narrowing to the half it lands on) while the menus blend into each other. The segment's travel
 * is kept here, not per switch, so the switch on the menu that takes over carries on exactly where the one on the menu that
 * left was.
 */
public final class MenuToggle extends FlintButton {
	/** The height in menu units: the top bar's (the account pill and the icon buttons beside it). */
	public static final float HEIGHT = 20.0F;
	/** Between the track's edge and the knob. */
	private static final float INSET = 2.0F;
	/** Inside each half: the room either side of its name (words only, owner 12-20: no icon on every button). */
	private static final float SIDE = 6.0F;
	/** How long the knob takes to cross. */
	private static final long SLIDE_MILLIS = 220;


	/** The knob's travel, 0 (Flint) to 1 (Vanilla): from where to where, since when. Shared by every switch. */
	private static float from;
	private static float to;
	private static long slideAt;

	private final TextLine flint;
	private final TextLine vanilla;
	private final boolean vanillaShown;
	private final Consumer<Boolean> choose;
	/** The half under the pointer, eased (0 none, 1 lit), for each side. */
	private float hoverFlint;
	private float hoverVanilla;

	/**
	 * A switch on the menu showing Flint's ({@code vanillaShown} false) or Minecraft's; {@code choose} gets the menu picked
	 * (true: Vanilla) when the other half is clicked, or either is chosen from the keyboard.
	 */
	public MenuToggle(Component message, Component flintLabel, Component vanillaLabel, boolean vanillaShown, Consumer<Boolean> choose) {
		super(message, () -> { });
		this.flint = com.flintclient.client.ui.kit.ds.DsType.line(com.flintclient.client.ui.kit.ds.DsType.LABEL, flintLabel.getString());
		this.vanilla = com.flintclient.client.ui.kit.ds.DsType.line(com.flintclient.client.ui.kit.ds.DsType.LABEL, vanillaLabel.getString());
		this.vanillaShown = vanillaShown;
		this.choose = choose;
		if (!sliding(Util.getMillis())) {
			from = to = vanillaShown ? 1.0F : 0.0F;
		}
	}

	/** Starts the knob's slide to {@code vanilla}'s side from wherever it is now. */
	public static void slideTo(boolean vanilla) {
		long now = Util.getMillis();
		from = knob(now);
		to = vanilla ? 1.0F : 0.0F;
		slideAt = Motion.reduced() ? 0 : now;
	}

	private static boolean sliding(long now) {
		return slideAt != 0 && now - slideAt < SLIDE_MILLIS;
	}

	/** Where the knob is (0 Flint .. 1 Vanilla), eased in and out along its way. */
	private static float knob(long now) {
		if (!sliding(now)) {
			return to;
		}
		float t = (now - slideAt) / (float) SLIDE_MILLIS;
		float eased = com.flintclient.client.ui.kit.ds.DsMotion.easeInOut(Math.min(1.0F, t));
		return from + (to - from) * eased;
	}

	/** QA: where the knob is now (0 Flint .. 1 Vanilla). */
	public static float knobNow() {
		return knob(Util.getMillis());
	}

	/** The width in units that fits both halves. */
	public int preferredWidth(Canvas c) {
		return Math.round(2 * INSET + half(c, flint) + half(c, vanilla) + 0.6F);
	}

	private static float half(Canvas c, TextLine label) {
		return 2 * SIDE + c.width(label) / c.unitScale();
	}

	/** A click: where it lands decides the half (the pointer may have moved since the last frame). */
	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		pointAt(event.x(), event.y());
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public void activate() {
		super.activate();
		// The half the pointer is on, or (from the keyboard, the pointer elsewhere) the other one.
		boolean onIt = pointerX >= getX() && pointerX < getX() + getWidth() && pointerY >= getY() && pointerY < getY() + getHeight();
		boolean pickVanilla = onIt ? pointerX >= split() : !vanillaShown;
		if (pickVanilla != vanillaShown) {
			choose.accept(pickVanilla);
		}
	}

	/** Where Flint's half ends, in units (as the halves were last drawn). */
	private float split() {
		return Float.isNaN(splitShare) ? getX() + getWidth() / 2.0F : getX() + splitShare * getWidth();
	}

	/** Where Flint's half ends, as a share of the width as last drawn: the same at any size the switch is drawn at. */
	private float splitShare = Float.NaN;

	@Override
	protected void paint(Canvas c) {
		long now = Util.getMillis();
		float k = knob(now);
		int x = c.px(getX());
		int y = c.px(getY());
		int w = c.px(getWidth());
		int h = c.px(getHeight());
		float unit = c.unitScale();
		int inset = c.px(INSET);
		int flintW = Math.round(half(c, flint) * unit);
		int vanillaW = w - 2 * inset - flintW;
		float splitUnits = getX() + INSET + flintW / unit;
		splitShare = (splitUnits - getX()) / Math.max(1, getWidth());

		boolean hovered = isHovered() && active;
		boolean overVanilla = hovered && pointerX >= splitUnits;
		hoverFlint = Motion.toward(hoverFlint, hovered && !overVanilla ? 1.0F : 0.0F, HOVER_MILLIS);
		hoverVanilla = Motion.toward(hoverVanilla, overVanilla ? 1.0F : 0.0F, HOVER_MILLIS);

		// A segmented control in a well, words only; the shown menu's half is the raised segment, which slides across.
		float ux = getX();
		float uy = getY();
		float uw = getWidth();
		float uh = getHeight();
		com.flintclient.client.ui.kit.ds.DsPaint.surface(c, ux, uy, uw, uh, com.flintclient.client.ui.kit.ds.Ds.rControl(),
			// On a light theme the same cream as the title's other surfaces (lead 12-20: one Ice Cream white).
			com.flintclient.client.ui.kit.ds.DsTheme.light() ? com.flintclient.client.ui.kit.ds.DsTheme.SURFACE_1
				: com.flintclient.client.ui.kit.ds.DsTheme.over(com.flintclient.client.ui.kit.ds.DsTheme.SURFACE_1, com.flintclient.client.ui.kit.ds.DsTheme.WELL),
			com.flintclient.client.ui.kit.ds.DsTheme.LINE);
		int kx0 = x + inset;
		int kx1 = x + inset + flintW;
		float kw = flintW + (vanillaW - flintW) * k;
		int knobX = Math.round(kx0 + (kx1 - kx0) * k);
		int knobW = Math.round(kw);
		int knobY = y + inset;
		int knobH = h - 2 * inset;
		float kr = com.flintclient.client.ui.kit.ds.Ds.rControl() - INSET;
		// Drawn from corner pieces (one per radius), not as one quad of its size: it changes width every frame as it slides, and a
		// quad of a new size only shows from the frame after it is made where Minecraft draws in call order (1.21.1 and older:
		// review 12-22, sw12101-02, the thumb was gone while it slid).
		com.flintclient.client.ui.kit.ds.DsPaint.surfaceCorners(c, knobX / unit, knobY / unit, knobW / unit, knobH / unit, kr,
			// Dark themes: a step above the top surface, so the shown menu's half reads as picked against the well (review r6b).
			com.flintclient.client.ui.kit.ds.DsTheme.light() ? com.flintclient.client.ui.kit.ds.DsTheme.SURFACE_4
				: com.flintclient.client.ui.kit.ds.DsTheme.mix(com.flintclient.client.ui.kit.ds.DsTheme.SURFACE_4, com.flintclient.client.ui.kit.ds.DsTheme.TEXT, 0.10F),
			com.flintclient.client.ui.kit.ds.DsTheme.LINE_STRONG);
		float flintOn = 1.0F - k;
		float vanillaOn = k;
		int dim = com.flintclient.client.ui.kit.ds.DsTheme.TEXT_3;
		int lit = com.flintclient.client.ui.kit.ds.DsTheme.TEXT_2;
		int on = com.flintclient.client.ui.kit.ds.DsTheme.TEXT;
		int flintInk = com.flintclient.client.ui.kit.ds.DsTheme.mix(com.flintclient.client.ui.kit.ds.DsTheme.mix(dim, lit, hoverFlint), on, flintOn);
		int vanillaInk = com.flintclient.client.ui.kit.ds.DsTheme.mix(com.flintclient.client.ui.kit.ds.DsTheme.mix(dim, lit, hoverVanilla), on, vanillaOn);
		float cyU = uy + uh / 2;
		float fx = getX() + INSET + SIDE;
		com.flintclient.client.ui.kit.ds.DsPaint.text(c, flint, fx, cyU, 0, flintInk);
		float vx = getX() + INSET + flintW / unit + SIDE;
		com.flintclient.client.ui.kit.ds.DsPaint.text(c, vanilla, vx, cyU, 0, vanillaInk);
		com.flintclient.client.ui.kit.ds.DsPaint.focusRing(c, ux, uy, uw, uh, com.flintclient.client.ui.kit.ds.Ds.rControl(), focus);
	}
}
