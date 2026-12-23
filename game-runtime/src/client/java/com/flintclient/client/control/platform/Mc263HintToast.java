package com.flintclient.client.control.platform;

import com.flintclient.client.render.NoticeCard;
import com.flintclient.client.render.NoticeStyle;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;

/**
 * The menu hint ({@code store.MenuHint} says when): Flint's toast ({@code render.NoticeCard#hint}), the real Flint mark and "Flint
 * menu" over "Press Right Shift to open it" with the key the player actually bound, written out. The same card, width and slot as
 * every other Flint toast, so it stacks with them and Minecraft's own instead of covering them; about three and a half seconds,
 * gone at once when a screen opens (the menu, say).
 */
public final class Mc263HintToast implements Toast, FlintToast {
	private final NoticeCard card;
	private Visibility wanted = Visibility.SHOW;
	/** Its width in GUI units, as last drawn (the right margin included). */
	private int width = Math.round(NoticeCard.WIDTH + NoticeStyle.MARGIN);

	/** The hint shown last (game thread): Flint's toasts count it when they make room ({@link Mc263NoticeToast}). */
	private static Mc263HintToast latest;

	/** Its height in GUI units on whole slots, fixed when it comes on. */
	private final int slotUnits;
	/** Its slots in Minecraft's toast column ({@link Mc263NoticeToast#COLUMN_W}). */
	private final int columnUnits;

	/**
	 * Made on the game's thread, as it is added. The least of Flint's toasts: with Flint's toasts already at their count it
	 * doesn't come on (nothing is sent away for it), nor when Toast Control blocks it (then it never counts as showing).
	 */
	public Mc263HintToast(String keyName) {
		this.card = NoticeCard.hint(keyName);
		this.columnUnits = Mc263NoticeToast.slotUnits(card, true);
		this.slotUnits = Math.max(Mc263NoticeToast.slotUnits(card, false), Mc263Toasts.vanillaShowing() ? columnUnits : 0);
		if (!Mc263NoticeToast.roomFor() || !Mc263Toasts.allow(this)) {
			wanted = Visibility.HIDE;
			return;
		}
		latest = this;
	}

	/** Whether a hint is on screen now. */
	static boolean showing() {
		Mc263HintToast hint = latest;
		return hint != null && hint.wanted == Visibility.SHOW;
	}

	/** Whether the hint showing (if any) fits Minecraft's toast column ({@link Mc263NoticeToast#columnReady}). */
	static boolean columnReady() {
		Mc263HintToast hint = latest;
		return hint == null || hint.wanted != Visibility.SHOW || hint.columnUnits <= hint.slotUnits;
	}

	/** Sends the hint showing away to make room for a card (it is the least of Flint's toasts); false when none shows. */
	static boolean makeWay() {
		Mc263HintToast hint = latest;
		if (hint == null || hint.wanted != Visibility.SHOW) {
			return false;
		}
		hint.wanted = Visibility.HIDE;
		latest = null;
		return true;
	}

	/** Shows the hint for {@code keyName} now (the QA tour's look at it; the game shows it from ControlCenter when it is due). */
	public static void show(String keyName) {
		net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
		mc.execute(() -> mc.gui.toastManager().addToast(new Mc263HintToast(keyName)));
	}

	@Override
	public Visibility getWantedVisibility() {
		return wanted;
	}

	@Override
	public void update(ToastManager manager, long visibleMillis) {
		// Once a screen opens (Flint's menu, say) the hint has done its job: it leaves rather than sit over the menu.
		boolean screen = net.minecraft.client.Minecraft.getInstance().gui.screen() != null;
		boolean was = wanted == Visibility.SHOW;
		wanted = screen || wanted == Visibility.HIDE || visibleMillis >= card.showMillis() * manager.getNotificationDisplayTimeMultiplier()
			? Visibility.HIDE : Visibility.SHOW;
		if (was && wanted == Visibility.HIDE) {
			// Gone: a card waiting for room comes on.
			Mc263NoticeToast.pump();
		}
	}

	/** On Minecraft's grid of 32-unit slots, as every Flint toast ({@link Mc263NoticeToast#yPos}). */
	public float yPos(int slot) {
		return slot * 32.0F;
	}

	@Override
	public int width() {
		return width;
	}

	@Override
	public int height() {
		return slotUnits;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, Font font, long visibleMillis) {
		if (!Mc263NoticeToast.GUARD.on()) {
			wanted = Visibility.HIDE;
			return;
		}
		try {
			width = Mc263NoticeToast.paint(graphics, card, Mc263Toasts.vanillaShowing() && columnUnits <= slotUnits);
		} catch (RuntimeException | LinkageError e) {
			wanted = Visibility.HIDE;
			Mc263NoticeToast.GUARD.fail(e);
		}
	}
}
