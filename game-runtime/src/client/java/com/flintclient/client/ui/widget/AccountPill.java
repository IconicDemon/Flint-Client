package com.flintclient.client.ui.widget;

import com.flintclient.client.module.account.AccountSkin;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.Motion;
import java.util.function.BooleanSupplier;
import net.minecraft.network.chat.Component;

/**
 * The signed-in player: their skin's face, their Minecraft name (from the current game session) and a chevron that turns as
 * the account card opens, as the menu choice's pill does.
 */
public final class AccountPill extends FlintButton {
	public static final float HEIGHT = 20.0F;
	private static final float PAD = 4.0F;
	private static final float AVATAR = 12.0F;
	private static final float GAP = 6.0F;
	private static final float CHEVRON = 8.0F;
	private static final float CHEVRON_GAP = 6.0F;

	private final TextLine name = com.flintclient.client.ui.kit.ds.DsType.line(com.flintclient.client.ui.kit.ds.DsType.LABEL, "");
	private final BooleanSupplier open;
	private float openLit;

	public AccountPill(Component message, BooleanSupplier open, Runnable action) {
		super(message, action);
		this.open = open;
	}

	/** Width in units that fits the current name (the screen lays the chip out with it). */
	public int preferredWidth(Canvas c) {
		name.set(AccountSkin.username());
		// Minecraft names are at most 16 characters, so the chip always fits the whole name.
		float nameUnits = c.width(name) / c.unitScale();
		return Math.round(PAD + AVATAR + GAP + nameUnits + CHEVRON_GAP + CHEVRON + PAD + 2.0F);
	}

	/** Its compact width (a narrow window): the face and the chevron, no name. */
	public int compactWidth(Canvas c) {
		return Math.round(PAD + AVATAR + CHEVRON_GAP + CHEVRON + PAD + 2.0F);
	}

	/** Shows the compact form ({@code on}): the face and the chevron only. */
	public void compact(boolean on) {
		compact = on;
	}

	private boolean compact;

	@Override
	protected void paint(Canvas c) {
		boolean isOpen = open.getAsBoolean();
		openLit = Motion.toward(openLit, isOpen ? 1.0F : 0.0F, HOVER_MILLIS);
		float lift = Math.max(hover, Motion.smooth(openLit));
		float x = getX();
		float y = getY();
		float w = getWidth();
		float h = getHeight();
		int ink = TitleSkin.button(c, x, y, w, h, TitleSkin.Kind.GHOST, lift, press, focus, active);
		// Skin pixels stay sharp only at whole multiples of the 8-pixel face.
		int avatar = Math.max(8, Math.round(c.px(AVATAR) / 8.0F) * 8);
		int ax = c.px(x + PAD);
		int ay = c.px(y) + (c.px(h) - avatar) / 2;
		// The face fades with the chip (review 12-22, N5: it used to vanish at half and pop back), tinted by the chip's opacity.
		int faceAlpha = Math.round(c.opacity() * 255.0F);
		if (faceAlpha > 0) {
			com.flintclient.client.platform.Faces.own(c.frame(), ax, ay, avatar, faceAlpha << 24 | 0xFFFFFF);
		}
		if (!compact) {
			name.set(AccountSkin.username());
			float textX = x + PAD + AVATAR + GAP;
			com.flintclient.client.ui.kit.ds.DsPaint.text(c, name, textX, y + h / 2, 0, DsThemeInk.text(lift, focus));
		}
		// The chevron points up while the card is open (no spin: the icon changes, colour only moves).
		TitleSkin.icon(c, isOpen ? com.flintclient.client.ui.kit.ds.DsIcon.CHEVRON_UP : com.flintclient.client.ui.kit.ds.DsIcon.CHEVRON_DOWN,
			x + w - PAD - CHEVRON / 2, y + h / 2, CHEVRON, ink);
	}

	/** The name's ink: secondary text, brightening on hover, focus or while the card is open. */
	private static final class DsThemeInk {
		static int text(float lift, float focus) {
			return com.flintclient.client.ui.kit.ds.DsTheme.mix(com.flintclient.client.ui.kit.ds.DsTheme.TEXT_2, com.flintclient.client.ui.kit.ds.DsTheme.TEXT, Math.max(lift, focus));
		}
	}
}
