package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.control.rshift.MenuStyle.Label;
import com.flintclient.client.control.rshift.MenuStyle.Type;
import com.flintclient.client.control.rshift.SocialParts.Button;
import com.flintclient.client.control.rshift.SocialParts.Lines;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Palette;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * The Library's cards over the page, in the menu's own style (the Cosmetics notice's card): a title, a sentence and its
 * buttons. Three kinds:
 * <ul>
 * <li>the question before something goes that other things need ("Iris needs Sodium · Remove Iris too?"): Cancel and a
 * quiet-red confirming button; Escape, a click outside or Cancel keep everything;
 * <li>a mod that works after a restart ({@link #restart}), once a session: Close and Restart now; Escape or a click outside
 * close it, as Close does;
 * <li>Minecraft restarting ({@link #restarting}): no buttons, only the words and a moving mark, until the game hands over.
 * </ul>
 * The card is as wide as the screen allows (at most 600 design pixels) and its buttons narrow together when they wouldn't
 * fit side by side, so it fits every window, Menu size, GUI scale and theme ({@code LibraryFitTest}).
 */
final class LibraryConfirm extends Node {
	static final float W = 600;
	static final float PAD = 32;
	static final float ICON = 44;
	static final float BUTTON_GAP = 10;
	/** Each button's least width (design pixels), as the menu's buttons have. */
	static final float CONFIRM_MIN = 140;
	static final float CANCEL_MIN = 110;

	private final Label title;
	private final Lines body;
	private final @Nullable Button cancel;
	private final @Nullable Button confirm;
	private final Glyph glyph;
	private final boolean busy;
	private final @Nullable Runnable onDismiss;
	private final long openedAt = Clock.millis();
	private int rise;
	private float opacity = 1;
	private float cardX;
	private float cardY;
	private float cardW;
	private float cardH;

	/** The question before something goes: Cancel, and a quiet-red {@code confirmLabel} that runs {@code onConfirm}. */
	LibraryConfirm(String title, String body, String confirmLabel, Runnable onConfirm) {
		this(title, body, "Cancel", confirmLabel, Glyph.TRASH, PageControls.Look.DANGER, Glyph.INFO, onConfirm, null, false);
	}

	private LibraryConfirm(String title, String body, @Nullable String cancelLabel, @Nullable String confirmLabel, @Nullable Glyph confirmGlyph,
		PageControls.Look look, Glyph glyph, @Nullable Runnable onConfirm, @Nullable Runnable onDismiss, boolean busy) {
		this.title = new Label(Type.EMPTY, title);
		this.body = new Lines(Type.EMPTY_NOTE, body);
		this.glyph = glyph;
		this.busy = busy;
		this.onDismiss = onDismiss;
		this.cancel = cancelLabel == null ? null : add(new Button(cancelLabel, null, PageControls.Look.PLAIN, this::dismiss));
		this.confirm = confirmLabel == null || onConfirm == null ? null : add(new Button(confirmLabel, confirmGlyph, look, () -> {
			close();
			onConfirm.run();
		}));
		name(title);
	}

	/**
	 * A mod that works after a restart: Close ({@code onClose}, as Escape and a click outside) and Restart now
	 * ({@code onRestart}).
	 */
	static LibraryConfirm restart(String title, String body, Runnable onClose, Runnable onRestart) {
		return new LibraryConfirm(title, body, "Close", "Restart now", Glyph.RESET, PageControls.Look.ACCENT, Glyph.RESET, onRestart, onClose, false);
	}

	/** The same note where this game can't restart itself (no restart engine on its line): Close only. */
	static LibraryConfirm notice(String title, String body) {
		return new LibraryConfirm(title, body, "Close", null, null, PageControls.Look.PLAIN, Glyph.INFO, null, null, false);
	}

	/** Minecraft restarting: no buttons; only the page closes it ({@link #close}). */
	static LibraryConfirm restarting(String title, String body) {
		return new LibraryConfirm(title, body, null, null, null, PageControls.Look.PLAIN, Glyph.HOURGLASS, null, null, true);
	}

	void close() {
		if (screen() != null) {
			screen().closeModal(this);
		}
	}

	private void dismiss() {
		close();
		if (onDismiss != null) {
			onDismiss.run();
		}
	}

	@Override
	public boolean interactive() {
		return true;
	}

	@Override
	public String narration() {
		return title.text() + ". " + body.text();
	}

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		if (!busy && (mx < cardX || mx > cardX + cardW || my < cardY || my > cardY + cardH)) {
			dismiss();
		}
		return false;
	}

	private float textW() {
		return cardW - 2 * d(PAD) - d(ICON) - d(18);
	}

	/** The card's width (design pixels) on a screen {@code screenW} design pixels wide. */
	static float cardWidth(float screenW) {
		return Math.min(W, screenW - 2 * 24);
	}

	/**
	 * The two buttons' widths (confirming first, design pixels) in a card {@code cardW} wide: as they want, at least their
	 * least widths, and both narrowed by the same share when they wouldn't fit side by side inside its padding.
	 */
	static float[] buttonWidths(float cardW, float confirmPref, float cancelPref) {
		float bw = Math.max(CONFIRM_MIN, confirmPref);
		float cw = Math.max(CANCEL_MIN, cancelPref);
		float room = cardW - 2 * PAD - BUTTON_GAP;
		if (bw + cw > room && room > 0) {
			float k = room / (bw + cw);
			bw *= k;
			cw *= k;
		}
		return new float[] {bw, cw};
	}

	@Override
	protected void layout() {
		cardW = d(cardWidth(w / d(1)));
		float textH = d(26) + d(10) + body.height(measure(), textW()) + (busy ? d(26) : 0);
		boolean buttons = confirm != null || cancel != null;
		cardH = d(PAD) + Math.max(d(ICON), textH) + (buttons ? d(28) + d(Button.H) : 0) + d(PAD);
		cardX = x + Math.round((w - cardW) / 2);
		cardY = y + Math.round((h - cardH) / 2);
		float by = cardY + cardH - d(PAD) - d(Button.H);
		float right = cardX + cardW - d(PAD);
		if (confirm != null && cancel != null) {
			float[] widths = buttonWidths(cardW / d(1), confirm.prefWidth() / d(1), cancel.prefWidth() / d(1));
			float bw = d(widths[0]);
			float cw = d(widths[1]);
			confirm.setBounds(right - bw, by, bw, d(Button.H));
			cancel.setBounds(right - bw - d(BUTTON_GAP) - cw, by, cw, d(Button.H));
		} else if (cancel != null) {
			float cw = Math.min(cardW - 2 * d(PAD), Math.max(d(CANCEL_MIN), cancel.prefWidth()));
			cancel.setBounds(right - cw, by, cw, d(Button.H));
		}
	}

	@Override
	protected void paint(Canvas c) {
		float t = Kit.reduced() ? 1 : Math.min(1, (Clock.millis() - openedAt) / 160.0F);
		float eased = 1 - (1 - t) * (1 - t) * (1 - t);
		rise = Math.round(c.px(d(10)) * (1 - eased));
		opacity = c.opacity();
		c.setOpacity(opacity * eased);
		c.pushOffset(0, rise);
		MenuStyle.block(c, cardX, cardY, cardW, cardH, MenuStyle.radius(), 0, 0);
		float ix = cardX + d(PAD);
		float iy = cardY + d(PAD);
		MenuStyle.box(c, ix, iy, d(ICON), d(ICON), d(ICON) / 2, Palette.withAlpha(MenuStyle.ACCENT, 0.14F));
		glyph.draw(c, ix + d(ICON) / 2, iy + d(ICON) / 2, d(20), MenuStyle.ACCENT);
		float tx = ix + d(ICON) + d(18);
		MenuStyle.fitted(c, title, tx, iy + d(13), MenuStyle.EMPTY_TEXT, textW());
		body.paint(c, tx, iy + d(26) + d(10), textW(), MenuStyle.SENTENCE_TEXT);
		if (busy) {
			// Three soft dots under the words while Minecraft gets ready to restart (still, with reduced motion).
			long now = Kit.reduced() ? 0 : Clock.millis();
			float dy = iy + d(26) + d(10) + body.height(c, textW()) + d(16);
			for (int i = 0; i < 3; i++) {
				float a = Kit.reduced() ? 0.6F : 0.25F + 0.75F * (float) Math.max(0, Math.sin((now / 260.0) - i * 0.8));
				SocialParts.dot(c, tx + d(4) + i * d(14), dy, d(6), Palette.withAlpha(MenuStyle.TEXT, a));
			}
		}
	}

	@Override
	protected void paintOver(Canvas c) {
		c.popOffset();
		c.setOpacity(opacity);
	}
}
