package com.flintclient.client.control.platform;

import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.KeyHint;
import com.flintclient.client.render.NoticeStyle;
import com.flintclient.client.render.PixelFace;
import com.flintclient.client.render.TextLine;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;

/**
 * The menu hint ({@code store.MenuHint} says when): one small capsule at the top right, the player's own menu key on a keycap in
 * the theme's accent and "Flint menu" beside it ({@code render.KeyHint}). A toast, so it slides in and out with Minecraft's
 * own and stacks with them and Flint's notices instead of covering them; about three and a half seconds, gone at once when a
 * screen opens (the menu, say). It always fits the screen.
 */
public final class Mc263HintToast implements Toast {
	private static final long SHOW_MILLIS = KeyHint.SHOW_MILLIS;

	private final TextLine key;
	private final TextLine label = new TextLine(FlintFonts.SMALL, "Flint menu");
	private long shownFor;
	private Visibility wanted = Visibility.SHOW;
	/** Its size in GUI units, as last drawn (a margin at the top and right included). */
	private int width = 60;
	private int height = 12;

	public Mc263HintToast(String keyName) {
		this.key = new TextLine(FlintFonts.SMALL, KeyHint.shortName(keyName));
	}

	/** Shows the hint for {@code keyName} now (the QA tour's look at it; the game shows it from ControlCenter when it is due). */
	public static void show(String keyName) {
		net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
		mc.execute(() -> mc.gui.toastManager().addToast(new Mc263HintToast(keyName.replace('_', ' '))));
	}

	@Override
	public Visibility getWantedVisibility() {
		return wanted;
	}

	@Override
	public void update(ToastManager manager, long visibleMillis) {
		// Once a screen opens (Flint's menu, say) the hint has done its job: it leaves rather than sit over the menu.
		boolean screen = net.minecraft.client.Minecraft.getInstance().gui.screen() != null;
		shownFor = visibleMillis;
		wanted = screen || wanted == Visibility.HIDE || visibleMillis >= SHOW_MILLIS * manager.getNotificationDisplayTimeMultiplier() ? Visibility.HIDE
			: Visibility.SHOW;
	}

	/**
	 * Where it stacks: on Minecraft's grid of 32-unit slots, as its own toasts. Minecraft (1.21.2 and later) puts a toast at its slot
	 * number times its own height, so a toast shorter than 32 units would otherwise overlap the toasts in the slots below it. (No
	 * {@code @Override}: Minecraft before 1.21.2 has no such method and always uses the 32-unit grid.)
	 */
	public float yPos(int slot) {
		return slot * 32.0F;
	}

	@Override
	public int width() {
		return width;
	}

	@Override
	public int height() {
		return height;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, Font font, long visibleMillis) {
		if (!Mc263NoticeToast.GUARD.on()) {
			wanted = Visibility.HIDE;
			return;
		}
		try {
			draw(graphics, font, visibleMillis);
		} catch (RuntimeException | LinkageError e) {
			wanted = Visibility.HIDE;
			Mc263NoticeToast.GUARD.fail(e);
		}
	}

	private void draw(GuiGraphicsExtractor graphics, Font font, long visibleMillis) {
		// The Flint app's theme and font, if they changed while no Flint screen was open.
		com.flintclient.client.control.ThemeSync.tick();
		Canvas c = Canvas.begin(Frame.of(graphics));
		int gui = c.guiScale();
		int unit = KeyHint.unit(gui);
		// In the font setting's font: Minecraft's at about half the interface scale (small, still whole pixels), or Flint's own.
		int fontMode = com.flintclient.client.render.UiFont.begin(unit);
		try {
			float alpha = NoticeStyle.alpha(shownFor, SHOW_MILLIS);
			int margin = c.px(NoticeStyle.MARGIN);
			int screen = c.px(net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScaledWidth());
			int maxW = Math.max(0, screen - 2 * margin);
			int wantedPx = Math.min(maxW, KeyHint.width(c.width(key), c.width(label), unit));
			int h = KeyHint.height(unit);
			width = Math.max(1, (int) Math.ceil((wantedPx + margin) / (float) gui));
			height = Math.max(1, (int) Math.ceil((h + margin) / (float) gui));
			KeyHint.paint(c, key, label, c.px(width) - margin, margin, unit, maxW, alpha);
		} finally {
			PixelFace.end(fontMode);
			c.end();
		}
	}
}
