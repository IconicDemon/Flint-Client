package com.flintclient.client.ui.widget;

import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.FlintFrame;
import com.flintclient.client.ui.MenuScale;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * One of Flint's main-menu controls on a screen laid out in Minecraft's GUI units (Minecraft's own title screen, the pause
 * menu): the control keeps its place and size in menu units (the pages' {@link MenuScale}, or the unit given: the title's, so
 * the switch on Minecraft's title matches Flint's title exactly), so it comes out exactly as on Flint's menu, pixel for pixel,
 * and this button stands around it in GUI units to take the clicks, the keyboard focus and the narration for it. The pointer
 * is handed on in menu units, so the control lights up as it would on Flint's menu.
 */
public final class MenuScaled extends FlintButton {
	private final FlintButton inner;
	private final BooleanSupplier drawn;
	/** Whether a press clicks like Minecraft's buttons around it ({@link FlintButton#vanillaClick}). */
	private final boolean clicks;
	/** Pixels per menu unit, now. */
	private final DoubleSupplier unit;

	/** {@code inner} placed in menu units; {@code drawn} false while something else draws it (a blend between the menus). */
	public MenuScaled(FlintButton inner, BooleanSupplier drawn) {
		this(inner, drawn, true);
	}

	/**
	 * As above; {@code clicks} false for a part whose press opens one of Flint's menus, which plays its own open sound (never
	 * two sounds at once).
	 */
	public MenuScaled(FlintButton inner, BooleanSupplier drawn, boolean clicks) {
		this(inner, drawn, clicks, MenuScale::pixels);
	}

	/**
	 * As above, in menu units of {@code unit} pixels (read each time: the window can change): the title's unit, so the switch on
	 * Minecraft's title matches Flint's title, or the pause menu's ({@code PauseStrip#pixels}: Minecraft's GUI scale, so its parts
	 * keep their size next to its buttons).
	 */
	public MenuScaled(FlintButton inner, BooleanSupplier drawn, boolean clicks, DoubleSupplier unit) {
		super(inner.getMessage(), inner::activate);
		this.clicks = clicks;
		this.inner = inner;
		this.drawn = drawn;
		this.unit = unit;
	}

	@Override
	protected boolean vanillaClick() {
		return clicks;
	}

	public FlintButton inner() {
		return inner;
	}

	/** Places the control at ({@code x}, {@code y}) in menu units, and this button over it in GUI units (rounded outwards). */
	public void place(int x, int y, int w, int h) {
		inner.setRectangle(w, h, x, y);
		float toGui = (float) unit.getAsDouble() / Frame.windowGuiRatio();
		int gx = (int) Math.floor(x * toGui);
		int gy = (int) Math.floor(y * toGui);
		int gr = (int) Math.ceil((x + w) * toGui);
		int gb = (int) Math.ceil((y + h) * toGui);
		setRectangle(Math.max(1, gr - gx), Math.max(1, gb - gy), gx, gy);
	}

	/** A position in GUI units (as Minecraft reports the pointer) in this control's menu units. */
	private double toMenu(double gui) {
		return gui * Frame.windowGuiRatio() / unit.getAsDouble();
	}

	/**
	 * Draws the control at the menu's scale, with the pointer ({@code guiMouseX}, {@code guiMouseY} in GUI units; negative: none)
	 * in menu units.
	 */
	public void paintInner(GuiGraphicsExtractor graphics, int guiMouseX, int guiMouseY, float partialTick) {
		FlintFrame.begin(graphics);
		Canvas m = Canvas.beginAtGuiScale(Frame.of(graphics), (float) unit.getAsDouble());
		try {
			int mx = guiMouseX < 0 ? -1 : (int) toMenu(guiMouseX);
			int my = guiMouseY < 0 ? -1 : (int) toMenu(guiMouseY);
			inner.active = active;
			if (isFocused() != inner.isFocused()) {
				inner.setFocused(isFocused());
			}
			com.flintclient.client.compat.Widgets.draw(inner, graphics, mx, my, partialTick);
		} finally {
			m.end();
			FlintFrame.end();
		}
	}

	/** A click: the control learns where it landed, in menu units, before it acts on it. */
	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		inner.pointAt(toMenu(event.x()), toMenu(event.y()));
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	protected void paint(Canvas c) {
		if (drawn.getAsBoolean()) {
			paintInner(c.frame().graphics(), pointerX, pointerY, 0.0F);
		}
	}
}
