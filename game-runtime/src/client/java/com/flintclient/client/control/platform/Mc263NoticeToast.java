package com.flintclient.client.control.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.module.social.FriendsClient;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.NoticeCard;
import com.flintclient.client.render.NoticeStyle;
import com.flintclient.client.render.TextLine;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;

/**
 * Flint's toasts, in two forms:
 *
 * <ul>
 * <li>A short notice ("FPS was turned off · error", "Backed up New World") in Flint's one notification style
 * ({@code render.NoticeStyle}): a slim translucent pill, Flint's mark, a thin orange accent, white text and grey after " · ". It
 * eases in and fades out, always fits the screen (a long name is cut short), and a new notice while one shows takes its place
 * instead of stacking up. Four seconds.</li>
 * <li>A Friends card ({@link #showCard}, {@code render.NoticeCard}): the friend's face, their name over what happened, the kind's
 * dot. It slides in from the screen's edge and back out (Minecraft's toast slide), five seconds. Cards stack, at most
 * {@link #MAX_CARDS} at once (the oldest leaves for a new one), and news about the same friend and kind updates its card
 * instead of adding one: a friend's messages add up ("Sent you 3 messages").</li>
 * </ul>
 */
public final class Mc263NoticeToast implements Toast {
	private static final long SHOW_MILLIS = 4000;
	private static final float HEIGHT = NoticeStyle.HEIGHT;
	/** Friends cards on screen at once. */
	static final int MAX_CARDS = 3;
	/** The notice on screen now, which the next one replaces (game thread). */
	private static Mc263NoticeToast live;
	/** The Friends cards on screen or waiting for a slot, oldest first (game thread). */
	private static final ArrayList<Mc263NoticeToast> CARDS = new ArrayList<>();
	private TextLine text;
	private TextLine secondary;
	/** A Friends card's content (null: a plain notice). */
	private NoticeCard card;
	/** When the text last changed, in the toast's own time (-1: at the next update). */
	private long since;
	private long shownFor;
	/** Both of Flint's toasts: one that can't draw on this Minecraft hides, and no more are shown this session. */
	static final HookGuard GUARD = new HookGuard("toasts", (path, error) -> FlintClient.LOGGER.warn("Flint: toasts can't draw on this Minecraft; they're off for this session", error));
	private Visibility wanted = Visibility.SHOW;
	private int width = 140;

	private Mc263NoticeToast(String text) {
		setText(text);
	}

	private Mc263NoticeToast(NoticeCard card) {
		this.card = card;
		this.width = Math.round(NoticeCard.WIDTH + NoticeStyle.MARGIN);
		since = -1;
	}

	private void setText(String all) {
		int dot = all.indexOf(" · ");
		this.text = new TextLine(FlintFonts.SMALL, dot > 0 ? all.substring(0, dot) : all);
		this.secondary = dot > 0 ? new TextLine(FlintFonts.SMALL, all.substring(dot + 1)) : null;
		since = -1;
	}

	/** Shows {@code text} (render thread or not: it is queued onto the game's thread). */
	public static void show(String text) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			Mc263NoticeToast now = live;
			if (now != null && now.wanted == Visibility.SHOW) {
				// One at a time: the new text takes the shown one's place and its time starts again, never a wall of toasts.
				now.setText(text);
				return;
			}
			live = new Mc263NoticeToast(text);
			mc.gui.toastManager().addToast(live);
		});
	}

	/**
	 * Shows a Friends card for {@code notice} (render thread or not: it is queued onto the game's thread). Only through
	 * {@code Mc263FriendNotices}, which asks {@code SocialNotices} first.
	 */
	public static void showCard(FriendsClient.Notice notice) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			CARDS.removeIf(shown -> shown.wanted != Visibility.SHOW);
			for (Mc263NoticeToast shown : CARDS) {
				if (shown.card.sameAs(notice)) {
					// News about the same friend and thing: its card says so and its time starts again.
					shown.card = new NoticeCard(NoticeCard.merge(shown.card.notice(), notice));
					shown.since = -1;
					return;
				}
			}
			if (CARDS.size() >= MAX_CARDS) {
				// The oldest card slides away to make room.
				CARDS.remove(0).wanted = Visibility.HIDE;
			}
			Mc263NoticeToast toast = new Mc263NoticeToast(new NoticeCard(notice));
			CARDS.add(toast);
			mc.gui.toastManager().addToast(toast);
		});
	}

	/**
	 * Shows Recap's clip card (any thread: it is queued onto the game's). One at a time: a newer one (the saved card after the
	 * saving one) takes its place and its time starts again, without sliding in again.
	 */
	public static void showRecap(NoticeCard.Recap recap) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			CARDS.removeIf(shown -> shown.wanted != Visibility.SHOW);
			for (Mc263NoticeToast shown : CARDS) {
				if (shown.card.isRecap()) {
					shown.card = new NoticeCard(recap);
					shown.since = -1;
					return;
				}
			}
			if (CARDS.size() >= MAX_CARDS) {
				CARDS.remove(0).wanted = Visibility.HIDE;
			}
			Mc263NoticeToast toast = new Mc263NoticeToast(new NoticeCard(recap));
			CARDS.add(toast);
			mc.gui.toastManager().addToast(toast);
		});
	}

	/** QA: Recap's clip card as {@code phase} (saving, saved, failed, off). */
	public static String qaRecap(String phase) {
		NoticeCard.Recap recap = com.flintclient.client.control.recap.Recaps.qaCard(phase);
		showRecap(recap);
		return recap.phase() + " " + recap.title() + " / " + recap.subtitle();
	}

	/** QA: a Friends card as the Friends notices would show it (kind: message, request, accepted or online). */
	public static String qaCard(String kind, String name, String uuid, int count) {
		FriendsClient.Notice notice = FriendsClient.Notice.of(FriendsClient.Notice.Kind.valueOf(kind.toUpperCase(java.util.Locale.ROOT)), name,
			"none".equals(uuid) ? null : uuid, count);
		return Mc263FriendNotices.post(notice) + " " + notice.text();
	}

	/** QA: Message notifications now, then set to {@code on} (as the Friends settings switch does). */
	public static String qaMessages(boolean on) {
		var settings = com.flintclient.client.control.ControlState.settings();
		boolean was = settings.gameBool(com.flintclient.client.control.model.GameOptions.FRIEND_MESSAGE_NOTICES);
		settings.setGame(com.flintclient.client.control.model.GameOptions.FRIEND_MESSAGE_NOTICES, on);
		return "was " + was + " now " + settings.gameBool(com.flintclient.client.control.model.GameOptions.FRIEND_MESSAGE_NOTICES);
	}

	@Override
	public Visibility getWantedVisibility() {
		return wanted;
	}

	@Override
	public void update(ToastManager manager, long visibleMillis) {
		if (since < 0) {
			since = visibleMillis;
		}
		shownFor = visibleMillis - since;
		if (wanted == Visibility.HIDE && card != null) {
			// Sent away for a newer card: it stays away.
			return;
		}
		// A Friends card stays a little longer than a short notice (five seconds to four).
		float longer = card != null ? card.showMillis() / (float) SHOW_MILLIS : 1;
		wanted = visibleMillis - since >= SHOW_MILLIS * manager.getNotificationDisplayTimeMultiplier() * longer ? Visibility.HIDE : Visibility.SHOW;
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
		return Math.round(card != null ? NoticeCard.HEIGHT : HEIGHT);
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
		// In the font setting's font: Minecraft's at the game's own interface scale (as its toasts), or Flint's own.
		int fontMode = com.flintclient.client.render.UiFont.begin(c.guiScale());
		try {
			int screen = c.px(Minecraft.getInstance().getWindow().getGuiScaledWidth());
			if (card != null) {
				// The card slides in and out with Minecraft's own toast slide (no fade: the face can't fade with it).
				int w = NoticeCard.widthPx(c, screen);
				// In GUI units by the exact scale (2.5 at GUI scale 2.5: the rounded one would put the card past the screen's edge).
				width = Math.max(1, (int) Math.ceil(w / c.unitScale()) + Math.round(NoticeStyle.MARGIN));
				card.paint(c, c.px(width - NoticeStyle.MARGIN) - w, 0, w);
				return;
			}
			float alpha = NoticeStyle.alpha(shownFor, SHOW_MILLIS);
			int h = c.px(HEIGHT);
			int chrome = NoticeStyle.chromeWidth(c, h);
			int gap = c.px(3);
			int wanted = chrome + c.width(text) + (secondary != null ? gap + c.width(secondary) : 0);
			// Never off the screen: at most the screen less a margin either side, the text cut short to fit.
			int w = NoticeStyle.fitWidth(wanted, screen, c.px(NoticeStyle.MARGIN));
			width = Math.max(1, (int) Math.ceil(w / c.unitScale()) + Math.round(NoticeStyle.MARGIN));
			int x0 = c.px(width - NoticeStyle.MARGIN) - w;
			int x = NoticeStyle.pill(c, x0, 0, w, h, alpha);
			int room = x0 + w - c.px(NoticeStyle.PAD) - x;
			int cy = h / 2;
			int mainW = Math.min(c.width(text), room);
			c.text(text, x, c.baselineFor(text, cy), NoticeStyle.fade(NoticeStyle.TEXT, alpha), room);
			if (secondary != null && room - mainW - gap > c.px(8)) {
				c.text(secondary, x + mainW + gap, c.baselineFor(secondary, cy), NoticeStyle.fade(NoticeStyle.SECONDARY, alpha), room - mainW - gap);
			}
		} finally {
			com.flintclient.client.render.PixelFace.end(fontMode);
			c.end();
		}
	}
}
