package com.flintclient.client.ui.widget;

import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.FlintTooltip;
import com.flintclient.client.ui.Motion;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import com.flintclient.client.compat.ButtonBase;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * Base for Flint's controls. It is a real Minecraft button, so Tab and arrow-key focus, Enter/Space,
 * narration and tooltips all behave like vanilla; only the drawing is Flint's, and a press makes no sound of
 * its own ({@link #vanillaClick}). Hover, focus and press states are eased with real frame time so they never
 * snap or restart.
 */
public abstract class FlintButton extends ButtonBase {
	private static final long TOOLTIP_DELAY_MILLIS = 350;
	/** How long hover and focus take to fade in or out. */
	protected static final float HOVER_MILLIS = 140.0F;
	/** How long a press takes to settle. */
	protected static final float PRESS_MILLIS = 220.0F;

	private final Runnable action;
	/** 0..1 eased states, read by {@link #paint}. */
	protected float hover;
	protected float focus;
	protected float press;
	/** Their linear progress (constant rate), which the eased values are drawn from. */
	private float hoverLinear;
	private float focusLinear;
	private float pressLinear;
	private List<TextLine> tooltipLines = List.of();
	private long hoverSince;
	/** Where the pointer was at the last drawing, in this control's units (a part of it under the pointer, say). */
	protected int pointerX = Integer.MIN_VALUE;
	protected int pointerY = Integer.MIN_VALUE;
	/** See {@link #drawScale(float)}. */
	private float drawScale = 1.0F;
	/** QA only ({@link #holdForQa}): the label of the control drawn hovered; null (always, outside a QA tour) for none. */
	private static @org.jspecify.annotations.Nullable String heldForQa;
	/** QA only: whether that control is drawn pressed as well. */
	private static boolean heldPressedForQa;

	/**
	 * QA only (a tour's {@code call com.flintclient.client.ui.widget.FlintButton.holdForQa LABEL}; {@code none} lets go): the
	 * control with that label is drawn hovered and pressed, its action not run, so a still shot can show the pressed state a
	 * real click only flashes for {@link #PRESS_MILLIS} before the action takes the screen away. A tour's call passes one word, so
	 * {@code _} stands for a space ({@code Quit_Game}).
	 */
	public static void holdForQa(String label) {
		heldForQa = label == null || label.equals("none") ? null : label.replace('_', ' ');
		heldPressedForQa = true;
	}

	/** QA only: as {@link #holdForQa}, hovered but not pressed (for a line whose harness can't place the pointer). */
	public static void hoverForQa(String label) {
		heldForQa = label == null || label.equals("none") ? null : label.replace('_', ' ');
		heldPressedForQa = false;
	}

	/**
	 * A press is not a moment: Flint's controls never play Minecraft's click (by mouse, Enter or Space). The screen plays one of
	 * Flint's own sounds where one belongs (a menu opening, a page, an outcome; control.sound.MenuSounds). The one exception is
	 * a part on Minecraft's own screen ({@link #vanillaClick}), which clicks like the buttons around it.
	 */
	@Override
	public void playDownSound(net.minecraft.client.sounds.SoundManager sounds) {
		if (vanillaClick()) {
			super.playDownSound(sounds);
		} else if (com.flintclient.client.control.sound.MenuSounds.LOG) {
			com.flintclient.client.FlintClient.LOGGER.info("Flint menu sound: Minecraft's click held back on {}", getClass().getSimpleName());
		}
	}

	/** Whether a press plays Minecraft's click: only for Flint's parts placed on Minecraft's own screens. */
	protected boolean vanillaClick() {
		return false;
	}

	protected FlintButton(Component message, Runnable action) {
		super(0, 0, 0, 0, message);
		this.action = action;
	}

	/**
	 * Sets the tooltip (lines split on newlines; the first is the title). Flint draws it itself; the
	 * vanilla tooltip is kept only so the narrator still reads it.
	 */
	public FlintButton tooltip(Component text) {
		setTooltip(text == null ? null : Tooltip.create(text));
		List<TextLine> lines = new ArrayList<>();
		if (text != null) {
			for (String line : text.getString().split("\n")) {
				lines.add(new TextLine(FlintFonts.SMALL, line));
			}
		}
		tooltipLines = List.copyOf(lines);
		return this;
	}

	/** In place of vanilla's tooltip: AbstractWidget's hook from 26.2 on; 26.1 has none, and its overlay's mixin calls this. */
	protected void extractTooltipForNextRenderPass(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		long now = Util.getMillis();
		if (!isHovered()) {
			hoverSince = 0;
		} else if (hoverSince == 0) {
			hoverSince = now;
		}
		boolean hovered = hoverSince != 0 && now - hoverSince >= TOOLTIP_DELAY_MILLIS;
		if (!tooltipLines.isEmpty() && (hovered || keyboardFocused())) {
			FlintTooltip.request(tooltipLines, getRectangle());
		}
	}

	@Override
	public void onPress(InputWithModifiers input) {
		activate();
	}

	/** Where the pointer is now, in this control's units (a click, before the next drawing). */
	public void pointAt(double x, double y) {
		pointerX = (int) Math.floor(x);
		pointerY = (int) Math.floor(y);
	}

	/** Does what a press does (shows the press and runs the action): a click, Enter or Space, or a control standing in for it. */
	public void activate() {
		pressLinear = 1.0F;
		press = 1.0F;
		action.run();
	}

	/** How lit it is now (0..1, eased): under the pointer or focused from the keyboard. */
	public float lit() {
		return Math.max(hover, focus);
	}

	/** True while focus came from the keyboard (Tab or arrows), so mouse users never see a focus ring. */
	protected boolean keyboardFocused() {
		return isFocused() && (keyboardForQa || Minecraft.getInstance().getLastInputType().isKeyboard());
	}

	private static boolean keyboardForQa;
	private static @org.jspecify.annotations.Nullable String focusedForQa;

	/**
	 * QA only: a tour's keys reach the screen without passing Minecraft's keyboard handler, so the game still thinks the mouse was
	 * last used and no focus shows; with "on", focus shows as if Tab had been pressed ("off" restores the game's own reading).
	 */
	public static void keyboardForQa(String on) {
		keyboardForQa = "on".equals(on);
	}

	/** QA only: the control labelled {@code label} ({@code _} for spaces) drawn keyboard-focused ("none": none), for focus shots. */
	public static void focusForQa(String label) {
		focusedForQa = label == null || label.equals("none") ? null : label.replace('_', ' ');
	}

	/** How long hover and keyboard focus take to fade in or out, in ms ({@link #HOVER_MILLIS}; the title's buttons are quicker). */
	protected float hoverMillis() {
		return HOVER_MILLIS;
	}

	@Override
	protected final void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		pointerX = mouseX;
		pointerY = mouseY;
		// Real frame time, the same at any frame rate: hover and focus fade over 140 ms, eased in and out; a press shows at once
		// and settles over 220 ms.
		hoverLinear = Motion.toward(hoverLinear, active && isHovered() ? 1.0F : 0.0F, hoverMillis());
		focusLinear = Motion.toward(focusLinear, active && keyboardFocused() ? 1.0F : 0.0F, hoverMillis());
		pressLinear = Motion.toward(pressLinear, 0.0F, PRESS_MILLIS);
		hover = Motion.smooth(hoverLinear);
		focus = Motion.smooth(focusLinear);
		press = Motion.smooth(pressLinear);
		if (heldForQa != null && heldForQa.equals(getMessage().getString())) {
			hover = 1.0F;
			press = heldPressedForQa ? 1.0F : press;
		}
		if (focusedForQa != null && focusedForQa.equals(getMessage().getString())) {
			focus = 1.0F;
		}
		Canvas canvas = Canvas.begin(Frame.of(graphics));
		try {
			if (Math.abs(drawScale - 1.0F) < 0.001F) {
				paint(canvas);
			} else {
				paintScaled(canvas);
			}
		} finally {
			canvas.end();
		}
	}

	/**
	 * The size this control is drawn at, against its design size (a main-menu part the player resized: Utilities › Menu sizes).
	 * Its rectangle is laid out at that size already, so it takes the pointer where it is drawn; it draws itself as at its design
	 * size, in a frame this much larger, so its text is rasterised for the size it shows at and stays as crisp. 1: as designed.
	 */
	public void drawScale(float scale) {
		this.drawScale = scale > 0.0F && Float.isFinite(scale) ? scale : 1.0F;
	}

	public float drawScale() {
		return drawScale;
	}

	/**
	 * {@link #paint} at {@link #drawScale}: for the paint the control is its design size at the origin of a frame
	 * {@code drawScale} times the enclosing one's unit, moved onto its rectangle, and the pointer is in that frame's units too.
	 * Its own rectangle and pointer are back as they were before anything else reads them.
	 */
	private void paintScaled(Canvas canvas) {
		int x = getX();
		int y = getY();
		int w = getWidth();
		int h = getHeight();
		int px = pointerX;
		int py = pointerY;
		float s = drawScale;
		canvas.pushOffset(canvas.px(x), canvas.px(y));
		Canvas scaled = Canvas.beginAtGuiScale(canvas.frame(), canvas.unitScale() * s);
		try {
			setRectangle(Math.max(1, Math.round(w / s)), Math.max(1, Math.round(h / s)), 0, 0);
			pointerX = px == Integer.MIN_VALUE ? px : (int) Math.floor((px - x) / s);
			pointerY = py == Integer.MIN_VALUE ? py : (int) Math.floor((py - y) / s);
			paint(scaled);
		} finally {
			scaled.end();
			setRectangle(w, h, x, y);
			pointerX = px;
			pointerY = py;
			canvas.popOffset();
		}
	}

	/** Draws the control; bounds are {@link #getX()} etc. in GUI units (use {@link Canvas#px}). */
	protected abstract void paint(Canvas canvas);

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}
