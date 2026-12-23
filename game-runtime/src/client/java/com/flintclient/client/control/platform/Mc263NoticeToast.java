package com.flintclient.client.control.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.module.social.FriendsClient;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.NoticeCard;
import com.flintclient.client.render.NoticeStyle;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import org.jspecify.annotations.Nullable;

/**
 * Flint's toasts: every one is the same card ({@code render.NoticeCard}, one width, one height), so Flint's toasts stack as one
 * clean column under Minecraft's, right edges in line, the same gap between them. Each fills one of Minecraft's 32-unit toast slots
 * and slides in from the screen's edge and back out with Minecraft's own toast slide.
 *
 * <ul>
 * <li>A short notice ({@link #show}: "Backed up New World", "Zoom turned off" over "It ran into a problem"): one at a time, a new one
 * takes the shown one's place instead of stacking up. Four seconds.</li>
 * <li>A Friends card ({@link #showCard}): the friend's face, their name over what happened; a friend request says how to answer it
 * with the player's own menu key. Five seconds. Cards stack, at most {@link #MAX_CARDS} at once (the oldest leaves for a new one),
 * and news about the same friend and kind updates its card instead of adding one: a friend's messages add up.</li>
 * <li>Recap's clip card ({@link #showRecap}): the saving card becomes the saved one in place.</li>
 * </ul>
 */
public final class Mc263NoticeToast implements Toast, FlintToast {
	/** Flint toasts on screen at most (two: {@link NoticeCard#maxShown}). */
	static final int MAX_CARDS = NoticeCard.SHOWN;
	/** The notice on screen now, which the next one replaces (game thread). */
	private static Mc263NoticeToast live;
	/** Flint's toasts on screen (notices, Friends cards, Recap's), oldest first (game thread). */
	private static final ArrayList<Mc263NoticeToast> SHOWN = new ArrayList<>();
	/** Cards waiting for room, oldest first: nothing is ever sent away for a newer one (a friend request least of all). */
	private static final java.util.ArrayDeque<NoticeCard> WAITING = new java.util.ArrayDeque<>();
	private static final int MAX_WAITING = 8;
	private NoticeCard card;
	/** When the card last changed, in the toast's own time (-1: at the next update). */
	private long since = -1;
	/** Both of Flint's toasts: one that can't draw on this Minecraft hides, and no more are shown this session. */
	static final HookGuard GUARD = new HookGuard("toasts", (path, error) -> FlintClient.LOGGER.warn("Flint: toasts can't draw on this Minecraft; they're off for this session", error));
	private Visibility wanted = Visibility.SHOW;
	private int width = Math.round(NoticeCard.WIDTH + NoticeStyle.MARGIN);
	/** Its height in GUI units, the card and the space above it, on whole 32-unit slots: fixed when it comes on. */
	private final int slotUnits;
	/** Its slots at Minecraft's toast width ({@link #COLUMN_W}): it takes the vanilla toasts' column only when its words fit its slots. */
	private int columnUnits;
	/** Whether it has been on screen (its first update): a friend request's answer key is armed from then. */
	private boolean seen;
	/** When Minecraft last updated it (wall clock); one not updated for {@link #STALE_MILLIS} was cleared away. */
	private long updatedAt = System.currentTimeMillis();
	private static final long STALE_MILLIS = 20_000;

	private Mc263NoticeToast(NoticeCard card) {
		this.card = card;
		this.columnUnits = slotUnits(card, true);
		// Come on beside a vanilla toast: the slots its words need in that toast's column (narrower, maybe a row more).
		this.slotUnits = Math.max(slotUnits(card, false), Mc263Toasts.vanillaShowing() ? columnUnits : 0);
	}

	/**
	 * Minecraft's narrowest toast width (an advancement's, a recipe's), GUI units: the cards' slots in the vanilla column are
	 * sized for it; they paint at {@link Mc263Toasts#vanillaWidth()} (a system toast is as wide as its words).
	 */
	static final float COLUMN_W = 160;

	/** {@code card}'s slots on this screen, in GUI units: the compact or tall card, or taller when its words need it. */
	static int slotUnits(NoticeCard card) {
		return slotUnits(card, false);
	}

	/** {@link #slotUnits(NoticeCard)} at its own width, or in the vanilla toasts' column ({@link #COLUMN_W}). */
	static int slotUnits(NoticeCard card, boolean column) {
		boolean compact = compact();
		var window = Minecraft.getInstance().getWindow();
		// In toast units: every toast is drawn at Mc263Toasts.pixels() pixels per unit, whatever the GUI scale.
		int pixels = Mc263Toasts.pixels();
		float units = column ? COLUMN_W : NoticeCard.widthUnits(window.getWidth() / (float) pixels);
		float h = card.heightUnits(units, compact, (float) pixels);
		return Math.round(h + NoticeCard.top(compact));
	}

	/** Takes {@code next} in place (time starting again) when it fits this toast's slots; false when it needs more. */
	private boolean replace(NoticeCard next) {
		int column = slotUnits(next, true);
		if (Math.max(slotUnits(next, false), Mc263Toasts.vanillaShowing() ? column : 0) > slotUnits) {
			return false;
		}
		columnUnits = column;
		card = next;
		since = -1;
		seen = false;
		return true;
	}

	/** Shows {@code text} (render thread or not: it is queued onto the game's thread). */
	public static void show(String text) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			NoticeCard note = NoticeCard.note(text);
			Mc263NoticeToast now = live;
			if (now != null && now.wanted == Visibility.SHOW && now.replace(note)) {
				// One at a time: the new text takes the shown one's place and its time starts again, never a wall of toasts.
				return;
			}
			if (now != null && now.wanted == Visibility.SHOW) {
				now.wanted = Visibility.HIDE;
			}
			WAITING.removeIf(NoticeCard::isNote);
			enqueue(note);
		});
	}

	/** The menu key's name as Minecraft's Controls show it ("Right Shift"), or null when it isn't bound. */
	static @Nullable String menuKeyName() {
		ControlKeys keys = com.flintclient.client.control.ControlCenter.keys();
		return keys == null || keys.controlCenter().isUnbound() ? null : Mc263ControlPlatform.keyName(keys.controlCenter()).getString();
	}

	/**
	 * Shows a Friends card for {@code notice} (render thread or not: it is queued onto the game's thread). Only through
	 * {@code Mc263FriendNotices}, which asks {@code SocialNotices} first.
	 */
	public static void showCard(FriendsClient.Notice notice) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			String key = menuKeyName();
			for (Mc263NoticeToast shown : SHOWN) {
				if (shown.wanted == Visibility.SHOW && shown.card.sameAs(notice)
					&& shown.replace(new NoticeCard(NoticeCard.merge(shown.card.notice(), notice), key))) {
					// News about the same friend and thing: its card says so and its time starts again.
					return;
				}
			}
			FriendsClient.Notice news = notice;
			for (java.util.Iterator<NoticeCard> it = WAITING.iterator(); it.hasNext(); ) {
				NoticeCard waiting = it.next();
				if (waiting.sameAs(news)) {
					it.remove();
					news = NoticeCard.merge(waiting.notice(), news);
					break;
				}
			}
			enqueue(new NoticeCard(news, key));
			// A new card is the one Flint toast with a sound (Minecraft's slide stays silent: FlintToast); an update is silent, and
			// the Friends settings' Sounds switch turns it off.
			if (com.flintclient.client.control.ControlState.settings().gameBool(com.flintclient.client.control.model.GameOptions.FRIEND_SOUNDS)) {
				com.flintclient.client.control.sound.MenuSounds.play(com.flintclient.client.control.sound.MenuSound.NOTIFY);
			}
		});
	}

	/**
	 * Shows Recap's clip card (any thread: it is queued onto the game's). One at a time: a newer one (the saved card after the
	 * saving one) takes its place and its time starts again, without sliding in again.
	 */
	public static void showRecap(NoticeCard.Recap recap) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			NoticeCard next = new NoticeCard(recap);
			for (Mc263NoticeToast shown : SHOWN) {
				if (shown.wanted == Visibility.SHOW && shown.card.isRecap() && shown.replace(next)) {
					return;
				}
			}
			WAITING.removeIf(NoticeCard::isRecap);
			enqueue(next);
		});
	}

	/** Queues {@code card} and shows what fits (game thread). */
	private static void enqueue(NoticeCard card) {
		if (WAITING.size() >= MAX_WAITING) {
			WAITING.removeFirst();
		}
		WAITING.addLast(card);
		pump();
	}

	/** Flint's toasts showing now, the menu hint included. */
	private static int showing() {
		// One gone without its time running out (Toast Control's clear key, Minecraft clearing its toasts) stops being updated:
		// after a while it no longer counts.
		long now = System.currentTimeMillis();
		// One held back (behind a Flint dialog or the pause menu) isn't updated either but is still there: it counts.
		SHOWN.removeIf(shown -> shown.wanted != Visibility.SHOW || now - shown.updatedAt > STALE_MILLIS && !Mc263Toasts.held(shown));
		return SHOWN.size() + (Mc263HintToast.showing() ? 1 : 0);
	}

	/**
	 * Shows the waiting cards that fit: at most {@link NoticeCard#maxShown} Flint toasts (two). The menu
	 * hint is the one that makes way (it is the least of them); nothing else is ever sent away. Game thread.
	 */
	static void pump() {
		Minecraft mc = Minecraft.getInstance();
		int max = NoticeCard.maxShown(compact());
		while (!WAITING.isEmpty()) {
			if (showing() >= max) {
				// Full: the menu hint makes way if it is up; else the card waits its turn.
				Mc263HintToast.makeWay();
				if (showing() >= max) {
					return;
				}
			}
			Mc263NoticeToast toast = new Mc263NoticeToast(WAITING.removeFirst());
			SHOWN.add(toast);
			if (toast.card.isNote()) {
				live = toast;
			}
			mc.gui.toastManager().addToast(toast);
		}
	}

	/**
	 * Whether a vanilla toast may come on now: every Flint toast showing fits Minecraft's toast column (its words in the slots it
	 * has at 160 units), so the stack is one width with one right edge (owner rules 12 and 18). One that doesn't (a request
	 * that came at its own width) leaves within seconds; the vanilla toast waits for it. Game thread.
	 */
	static boolean columnReady() {
		for (Mc263NoticeToast shown : SHOWN) {
			if (shown.wanted == Visibility.SHOW && shown.columnUnits > shown.slotUnits) {
				return false;
			}
		}
		return Mc263HintToast.columnReady();
	}

	/** Whether a Flint toast may come on now beside those showing (the menu hint asks before it shows). */
	static boolean roomFor() {
		return showing() < NoticeCard.maxShown(compact());
	}

	/** Whether the screen is short enough for the compact card (its GUI-scaled height under {@link NoticeCard#TALL_FROM}). */
	static boolean compact() {
		return NoticeCard.compact(Minecraft.getInstance().getWindow().getGuiScaledHeight());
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
		updatedAt = System.currentTimeMillis();
		if (since < 0) {
			since = visibleMillis;
		}
		if (wanted == Visibility.HIDE) {
			// Its time is up: it stays away.
			return;
		}
		// Its time on screen (the toasts setting multiplies it where Minecraft has one).
		long shownFor = Math.round(card.showMillis() * manager.getNotificationDisplayTimeMultiplier());
		if (!seen) {
			// On screen now: a friend request's "Press Right Shift to answer" holds from here, for as long as the card shows.
			seen = true;
			if (isRequest(card) && menuKeyName() != null) {
				com.flintclient.client.module.social.SocialNotices.requestShown(shownFor + 500);
			}
		}
		wanted = visibleMillis - since >= shownFor ? Visibility.HIDE : Visibility.SHOW;
		if (wanted == Visibility.HIDE) {
			gone(this);
		}
	}

	private static boolean isRequest(NoticeCard card) {
		return card.notice() != null && card.notice().kind() == FriendsClient.Notice.Kind.REQUEST;
	}

	/** {@code toast} left: a friend request's answer key no longer answers it (unless another request shows), the next card comes on. */
	private static void gone(Mc263NoticeToast toast) {
		SHOWN.remove(toast);
		if (isRequest(toast.card) && SHOWN.stream().noneMatch(shown -> shown.wanted == Visibility.SHOW && isRequest(shown.card))) {
			com.flintclient.client.module.social.SocialNotices.requestGone();
		}
		pump();
	}

	/**
	 * Where it stacks: on Minecraft's grid of 32-unit slots, as its own toasts. Minecraft (1.21.2 and later) puts a toast at its slot
	 * number times its own height; the grid keeps every toast one slot apart. (No {@code @Override}: Minecraft before 1.21.2 has no
	 * such method and always uses the 32-unit grid.)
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
		return slotUnits;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, Font font, long visibleMillis) {
		if (!Mc263NoticeToast.GUARD.on()) {
			wanted = Visibility.HIDE;
			return;
		}
		try {
			width = paint(graphics, card, Mc263Toasts.vanillaShowing() && columnUnits <= slotUnits);
		} catch (RuntimeException | LinkageError e) {
			wanted = Visibility.HIDE;
			Mc263NoticeToast.GUARD.fail(e);
		}
	}

	/**
	 * Draws {@code card} in its toast: its right edge {@link NoticeCard#top} in from the screen's and as far below the slot's top,
	 * in the font setting's font, at {@link Mc263Toasts#pixels} pixels per unit (Flint's toast scale from the window, which
	 * {@code Mc263Toasts.place} gave the toast: undone here so the card lands on whole pixels). Returns the toast's width in its
	 * own units.
	 */
	static int paint(GuiGraphicsExtractor graphics, NoticeCard card, boolean column) {
		// The Flint app's theme and font, if they changed while no Flint screen was open.
		com.flintclient.client.control.ThemeSync.tick();
		Frame frame = Frame.of(graphics);
		// Its own Flint frame part: the shapes it adds are uploaded when it ends, whatever drew (or didn't) before it this frame.
		com.flintclient.client.ui.FlintFrame.begin(frame.target());
		float layer = Mc263Toasts.placedLayer();
		frame.pushZoom(1.0F / Math.max(0.0001F, layer), 0, 0);
		int pixels = Mc263Toasts.pixels();
		Canvas c = Canvas.begin(frame, layer == 1.0F ? 0.0F : (float) pixels);
		// Minecraft's font at the toasts' scale, or Flint's own: the font setting's.
		int fontMode = com.flintclient.client.render.UiFont.begin(Math.max(1, Math.round(c.unitScale())));
		try {
			boolean compact = compact();
			float edge = NoticeCard.top(compact);
			int screen = Minecraft.getInstance().getWindow().getWidth();
			if (column) {
				// A vanilla toast shows: the card takes its column, its width and flush with its right edge (one stack, one width).
				// Its slots were sized at 160, the narrowest vanilla toast, so its words fit any wider column.
				float columnW = Mc263Toasts.vanillaWidth();
				int cw = c.px(columnW);
				card.paint(c, 0, c.px(edge), cw, compact);
				return Math.round(columnW);
			}
			int w = NoticeCard.widthPx(c, screen, compact);
			int width = Math.max(1, (int) Math.ceil(w / c.unitScale()) + Math.round(edge));
			card.paint(c, c.px(width - edge) - w, c.px(edge), w, compact);
			return width;
		} finally {
			com.flintclient.client.render.PixelFace.end(fontMode);
			c.end();
			frame.pop();
			com.flintclient.client.ui.FlintFrame.end();
		}
	}
}
