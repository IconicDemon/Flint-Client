package com.flintclient.legacy;

import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.platform.HookGuard;
import com.flintclient.client.control.rshift.FlintFriendsScreen;
import com.flintclient.client.module.account.LauncherLink;
import com.flintclient.client.module.social.FriendsClient;
import com.flintclient.client.module.social.SocialNotices;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.NoticeCard;
import com.flintclient.client.render.PixelFace;
import com.flintclient.legacy.mixin.ToastGuiAccessor;
import com.flintclient.legacy.shared.Shared;
import java.util.ArrayDeque;
import net.minecraft.client.Minecraft;

/**
 * Flint's notices in Minecraft 1.8.9, which has no toasts, at the top right as the newer lines' toasts and the same card for all
 * of them ({@link NoticeCard}, one width, one height, the same gap): Flint Friends' news (a friend's message, a friend request
 * with how to answer it, a request accepted, a friend coming online: their face, their name over what happened), Flint's short
 * notices (files, a mod turned off after a problem), Recap's clip and the menu hint. A card slides in from the screen's edge,
 * stays its time (five seconds for a friend's news) and slides back out; the ones below glide up into its place. At
 * most two show at once, the rest wait their turn and come on one at a time ({@link NoticeCard#RELEASE_MILLIS} apart), at Flint's
 * toast scale from the window ({@link NoticeCard#toastPixels}), not the GUI scale; news about the same friend and kind updates its card (a friend's messages
 * add up). Who and what only, never a message's text. With either Friends notification switch on (the Friends window's
 * settings and General › Social: {@link GameOptions#FRIEND_NOTICES}, {@link GameOptions#FRIEND_MESSAGE_NOTICES}, off by
 * default) the Flint app is asked every 15 s while playing ({@link FriendsClient}); never without the game link, and none are
 * shown while the Friends window is open (it shows them already). Over everything the frame drew, in a world or a menu, below
 * Minecraft's achievement pop-up while it shows; hidden with the HUD (F1) in a world. Fault-isolated: a failure turns the
 * notices off for the session, never the game. Render thread.
 */
public final class FriendNotices189 {
	/** The slide in and out (the kit's 120-220 ms, ease-out). */
	private static final long SLIDE_MILLIS = 220;
	private static final int MAX_SHOWN = NoticeCard.SHOWN;
	private static final int MAX_WAITING = 8;
	/**
	 * Minecraft's achievement pop-up (and its tutorial hint, "Press 'E' to open your inventory"), 32 units tall at the top right
	 * too: while it shows the cards move down below it, a gap clear of it, never touching or covering it.
	 */
	private static final float ACHIEVEMENT = 32;
	private static final long ACHIEVEMENT_MILLIS = 3000;
	private static final HookGuard GUARD = new HookGuard("Friends notices",
		(path, error) -> Flint.LOG.warn("Flint: the {} hook failed; it's off for this session", path, error));

	/** Cards waiting for a place, oldest first. */
	private static final ArrayDeque<NoticeCard> WAITING = new ArrayDeque<>();
	private static final Card[] SHOWN = new Card[MAX_SHOWN];
	private static int count;
	/** How far down the cards are (GUI units), easing to below the achievement pop-up and back. */
	private static float below;
	/**
	 * How far the cards have taken the pop-up's column (0 to 1, easing like {@link #below}): while it shows they are its width
	 * ({@link #VANILLA_W}) and flush with its right edge, one column under it rather than a second product beside it.
	 */
	private static float flush;
	/** Minecraft 1.8.9's pop-up width, GUI units, flush with the screen's right edge. */
	private static final float VANILLA_W = 160;
	private static long lastFrame;
	/** When the last card came on (wall clock): one at a time, {@link NoticeCard#RELEASE_MILLIS} apart. */
	private static long cameOnAt;
	/** Whether the cards were held back last frame ({@link ToastHold189#modal}). */
	private static boolean wasModal;

	/** One card on screen: what it says, when it first showed, and where it is drawn now (pixels, gliding to its place). */
	private static final class Card {
		NoticeCard card;
		long since;
		/** Where it is drawn (pixels below the top; NaN until first drawn). */
		float y = Float.NaN;
		/** When it comes back after it waited (wall clock; 0: it never waited): not drawn before, sliding in again from then. */
		long appear;

		Card(NoticeCard card, long since) {
			this.card = card;
			this.since = since;
		}

		long showMillis() {
			return card.showMillis();
		}
	}

	/**
	 * The menu hint ({@code store.MenuHint} says when): Flint's card, "Flint menu" over "Press Right Shift to open it" with the
	 * player's own key, in line with the others (the same order as the newer lines' toasts: oldest at the top), for three and a
	 * half seconds or until a screen opens.
	 */
	public static void showHint(String keyName) {
		if (WAITING.size() >= MAX_WAITING) {
			WAITING.removeFirst();
		}
		WAITING.addLast(NoticeCard.hint(keyName));
	}

	private FriendNotices189() {
	}

	private static boolean request(NoticeCard card) {
		return card.notice() != null && card.notice().kind() == FriendsClient.Notice.Kind.REQUEST;
	}

	/** A friend request's card on screen saying "Press Right Shift to answer": the key opens Friends on its Requests meanwhile. */
	private static void answering(NoticeCard card) {
		FriendsClient.Notice notice = card.notice();
		if (notice != null && notice.kind() == FriendsClient.Notice.Kind.REQUEST && menuKeyName() != null) {
			SocialNotices.requestShown(card.showMillis() + 500);
		}
	}

	/** The menu key's name as the Controls show it ("Right Shift"), or null when it isn't bound. */
	private static String menuKeyName() {
		net.minecraft.client.options.KeyBinding key = Flint.menuKey();
		if (key == null || key.getKeyCode() == 0) {
			return null;
		}
		String name = com.flintclient.legacy.shared.KeyNames189.name(key.getKeyCode());
		return name.isEmpty() ? null : com.flintclient.client.platform.Keys.displayName(name);
	}

	/** Every client tick: asks the Flint app while playing, and takes what changed as cards. */
	static void tick(Minecraft mc) {
		// Friends' world invites (their toast, the app's joins): their own fault isolation.
		com.flintclient.client.host.InviteInbox.tick();
		if (!GUARD.on() || LauncherLink.get() == null) {
			return;
		}
		try {
			boolean on = SocialNotices.anyOn(Shared.settings().gameBool(GameOptions.FRIEND_NOTICES),
				Shared.settings().gameBool(GameOptions.FRIEND_MESSAGE_NOTICES));
			FriendsClient client = FriendsClient.existing();
			if (client == null) {
				if (!on || mc.world == null) {
					return;
				}
				client = FriendsClient.get(FlintFriendsScreen::playing);
			}
			if (on && mc.world != null) {
				client.want();
			}
			client.tick();
			var notices = client.takeNotices();
			if (!on || mc.screen instanceof FlintFriendsScreen) {
				return;
			}
			for (FriendsClient.Notice notice : notices) {
				post(notice);
			}
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
		}
	}

	/**
	 * The one way a Friends notice reaches the screen on 1.8.9: as a card if its switch is on (Message notifications for a
	 * message, Friend request notifications for the rest) and {@link SocialNotices} lets it through. True if queued. Render thread.
	 */
	public static boolean post(FriendsClient.Notice notice) {
		boolean friends = Shared.settings().gameBool(GameOptions.FRIEND_NOTICES);
		boolean messages = Shared.settings().gameBool(GameOptions.FRIEND_MESSAGE_NOTICES);
		if (notice.kind() == FriendsClient.Notice.Kind.ONLINE && !Shared.settings().gameBool(GameOptions.FRIEND_ONLINE_NOTICES)) {
			// Friend comes online (1.0.9): its own switch, under Friend requests.
			return false;
		}
		if (!SocialNotices.shows(notice, friends, messages)) {
			return false;
		}
		long now = System.currentTimeMillis();
		for (Card shown : SHOWN) {
			if (shown != null && shown.card.sameAs(notice) && now - shown.since < shown.showMillis() - SLIDE_MILLIS) {
				// News about the same friend and thing: its card says so and its time starts again (without sliding in again).
				shown.card = new NoticeCard(NoticeCard.merge(shown.card.notice(), notice), menuKeyName());
				answering(shown.card);
				shown.since = now - SLIDE_MILLIS;
				return true;
			}
		}
		if (WAITING.size() >= MAX_WAITING) {
			WAITING.removeFirst();
		}
		WAITING.addLast(new NoticeCard(notice, menuKeyName()));
		// A new card is the one notice with a sound (Flint's notify; an update to a card on screen is silent), unless the Friends
		// settings' Sounds switch is off.
		if (Shared.settings().gameBool(GameOptions.FRIEND_SOUNDS)) {
			com.flintclient.client.control.sound.MenuSounds.play(com.flintclient.client.control.sound.MenuSound.NOTIFY);
		}
		return true;
	}

	/**
	 * Recap's clip card on 1.8.9, the same card as the newer lines': one at a time, a newer one (the saved card after the saving
	 * one) taking its place without sliding in again. Render thread.
	 */
	public static void postRecap(NoticeCard.Recap recap) {
		long now = System.currentTimeMillis();
		for (Card shown : SHOWN) {
			if (shown != null && shown.card.isRecap()) {
				shown.card = new NoticeCard(recap);
				// Still sliding in: it carries on; else its time starts again where it stands.
				shown.since = now - shown.since < SLIDE_MILLIS ? shown.since : now - SLIDE_MILLIS;
				return;
			}
		}
		WAITING.removeIf(NoticeCard::isRecap);
		if (WAITING.size() >= MAX_WAITING) {
			WAITING.removeFirst();
		}
		WAITING.addLast(new NoticeCard(recap));
	}

	/** QA: Recap's clip card as {@code phase} (saving, saved, failed, off). */
	public static String qaRecap(String phase) {
		NoticeCard.Recap recap = com.flintclient.client.control.recap.Recaps.qaCard(phase);
		postRecap(recap);
		return recap.phase() + " " + recap.title() + " / " + recap.subtitle();
	}

	/** QA: a Friends card as the Friends notices would show it (kind: message, request, accepted or online). */
	public static String qaCard(String kind, String name, String uuid, int count) {
		FriendsClient.Notice notice = FriendsClient.Notice.of(FriendsClient.Notice.Kind.valueOf(kind.toUpperCase(java.util.Locale.ROOT)), name,
			"none".equals(uuid) ? null : uuid, count);
		return post(notice) + " " + notice.text();
	}

	/** QA: Message notifications now, then set to {@code on} (as the Friends settings switch does). */
	public static String qaMessages(boolean on) {
		boolean was = Shared.settings().gameBool(GameOptions.FRIEND_MESSAGE_NOTICES);
		Shared.settings().setGame(GameOptions.FRIEND_MESSAGE_NOTICES, on);
		return "was " + was + " now " + Shared.settings().gameBool(GameOptions.FRIEND_MESSAGE_NOTICES);
	}

	/** Every Flint notice on 1.8.9 (files, a mod turned off after a problem, a pack) goes through here: one card. Render thread. */
	public static void show(String text) {
		// Minecraft's font reads a section sign as a formatting code.
		String plain = text.replace(String.valueOf((char) 0xA7), "").strip();
		if (plain.isEmpty()) {
			return;
		}
		// One at a time, as the newer lines' notice: the new text takes the shown (or waiting) one's place and its time starts
		// again, never a queue of notices behind it.
		long now = System.currentTimeMillis();
		for (Card shown : SHOWN) {
			if (shown != null && shown.card.isNote() && now - shown.since < shown.showMillis() - SLIDE_MILLIS) {
				shown.card = NoticeCard.note(plain);
				shown.since = now - SLIDE_MILLIS;
				return;
			}
		}
		WAITING.removeIf(NoticeCard::isNote);
		if (WAITING.size() >= MAX_WAITING) {
			WAITING.removeFirst();
		}
		WAITING.addLast(NoticeCard.note(plain));
	}

	/** Cards shown this session (QA reads it). */
	public static int count() {
		return count;
	}

	/** Whether no card is on screen; goes by {@link #MAX_SHOWN}, so it can't index past the slots. */
	private static boolean noneShown() {
		for (Card card : SHOWN) {
			if (card != null) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Whether one of Flint's own notes (a one-line notice: "Right Shift is in use", a pack, a file) is up or waiting: Minecraft's
	 * achievement pop-up and tutorial hint wait meanwhile ({@link ToastHold189#held}), so the two never stack as two different
	 * cards. They carry on once the note leaves.
	 */
	static boolean noteUp() {
		for (Card card : SHOWN) {
			if (card != null && card.card.isNote()) {
				return true;
			}
		}
		for (NoticeCard card : WAITING) {
			if (card.isNote()) {
				return true;
			}
		}
		return false;
	}

	/** After the frame is drawn ({@code mixin/GameRendererMixin}): the cards, over everything. */
	public static void draw(Minecraft mc) {
		if (com.flintclient.legacy.pov.PovViewer189.viewing()) {
			return; // no notices over a POV (nor in its export): the waiting ones show once it is closed
		}
		if (!GUARD.on() || WAITING.isEmpty() && noneShown()) {
			return;
		}
		try {
			long now = System.currentTimeMillis();
			if (ToastHold189.modal()) {
				// A Flint dialog or sheet is open: the cards wait (not drawn, their time stopped) and carry on once it closes.
				long gap = lastFrame == 0 ? 0 : Math.max(0, now - lastFrame);
				for (Card shown : SHOWN) {
					if (shown != null) {
						shown.since += gap;
					}
				}
				lastFrame = now;
				wasModal = true;
				return;
			}
			if (wasModal) {
				// Back from the pause menu or a Flint dialog: the cards that waited come back one at a time, each sliding in again, their
				// time standing still until then (fit review 12-22: all came back at once over the top of a 1024 x 768 window).
				wasModal = false;
				long at = now;
				for (Card shown : SHOWN) {
					if (shown != null) {
						shown.appear = at;
						shown.since += at - now;
						at += NoticeCard.RELEASE_MILLIS;
					}
				}
				cameOnAt = at - NoticeCard.RELEASE_MILLIS;
			}
			for (int i = 0; i < MAX_SHOWN; i++) {
				Card shown = SHOWN[i];
				// The hint has done its job once a screen opens (the menu, say): it leaves rather than sit over it.
				if (shown != null && (now - shown.since >= shown.showMillis() || shown.card.isHint() && mc.screen != null)) {
					SHOWN[i] = null;
					if (request(shown.card) && java.util.Arrays.stream(SHOWN).noneMatch(other -> other != null && request(other.card))) {
						// Its card is gone: the menu key no longer answers it.
						SocialNotices.requestGone();
					}
				}
			}
			// The rest move up, in order (they glide there: each keeps the place it is drawn at).
			int filled = 0;
			for (int i = 0; i < MAX_SHOWN; i++) {
				if (SHOWN[i] != null) {
					SHOWN[filled++] = SHOWN[i];
				}
			}
			for (int i = filled; i < MAX_SHOWN; i++) {
				SHOWN[i] = null;
			}
			// Two at once; the rest wait their turn and come on one at a time.
			int max = Math.min(MAX_SHOWN, NoticeCard.maxShown(compact(mc)));
			if (achievementShown(mc)) {
				max = Math.min(max, NoticeCard.COMPACT_SHOWN);
			}
			if (filled < max && !WAITING.isEmpty() && NoticeCard.turn(cameOnAt, now)) {
				NoticeCard next = WAITING.removeFirst();
				SHOWN[filled++] = new Card(next, now);
				cameOnAt = now;
				count++;
				answering(next);
			}
			float target = achievementShown(mc) ? ACHIEVEMENT : 0;
			float step = Math.min(1.0F, Math.max(0, now - lastFrame) / 120.0F);
			below = lastFrame == 0 ? target : below + (target - below) * step;
			float flushTarget = target > 0 ? 1 : 0;
			flush = lastFrame == 0 ? flushTarget : flush + (flushTarget - flush) * step;
			long frame = lastFrame == 0 ? 16 : Math.max(0, now - lastFrame);
			lastFrame = now;
			if (mc.screen == null && mc.world != null && mc.options.hideGui) {
				return;
			}
			paint(mc, now, frame);
		} catch (RuntimeException | LinkageError e) {
			WAITING.clear();
			java.util.Arrays.fill(SHOWN, null);
			GUARD.fail(e);
		}
	}

	/** {@code KitScreen#toastTop} of the Flint screen shown now, or 0. */
	private static int kitToastTop() {
		return com.flintclient.client.platform.HostScreen.current() instanceof com.flintclient.client.ui.kit.KitScreen screen ? screen.toastTop() : 0;
	}

	/** The compact card or the tall one, as last worked out, and for which window size and when. */
	private static boolean compactNow;
	private static int compactW = -1;
	private static int compactH = -1;
	private static long compactAt;

	/**
	 * Whether the screen is short enough for the compact card: its GUI-scaled height under {@link NoticeCard#TALL_FROM}. Worked
	 * out again only when the window changes size (or once a second, for a GUI scale changed in Options), not every frame.
	 */
	private static boolean compact(Minecraft mc) {
		long now = System.currentTimeMillis();
		if (mc.width != compactW || mc.height != compactH || now - compactAt > 1000) {
			compactW = mc.width;
			compactH = mc.height;
			compactAt = now;
			compactNow = NoticeCard.compact(new net.minecraft.client.render.Window(mc).getHeight());
		}
		return compactNow;
	}

	private static void paint(Minecraft mc, long now, long frameMillis) {
		// The Flint app's theme and font, if they changed while no Flint screen was open.
		com.flintclient.client.control.ThemeSync.tick();
		// Flint's toast scale, from the window (fit review 12-22: at Auto GUI scale on 1024 x 768 a card took 55 % of the window).
		int pixels = NoticeCard.toastPixels(mc.width, mc.height);
		Canvas c = Canvas.begin(Frame.get(), (float) pixels);
		// The font setting's font: Minecraft's at the cards' scale, or Flint's own.
		int fontMode = com.flintclient.client.render.UiFont.begin(pixels);
		try {
			boolean compact = compact(mc);
			float edge = NoticeCard.top(compact);
			int screen = mc.width;
			// Minecraft's pop-up and a Flint screen's top bar are in GUI units.
			float gui = c.guiScaleExact();
			// Under Minecraft's pop-up the cards take its column: its width, flush right (review groups P1-3).
			int margin = Math.round(c.px(edge) * (1 - flush));
			int own = NoticeCard.widthPx(c, screen, compact);
			int w = Math.round(own + (Math.round(VANILLA_W * gui) - own) * flush);
			// Each card a card and a gap below the one before, gliding to its place; below Minecraft's pop-up while it shows, and
			// below a Flint screen's top bar (no card covers Esc, close or the tabs).
			int top = c.px(edge) + Math.round((below + kitToastTop()) * gui);
			float glide = Math.min(1.0F, frameMillis / 90.0F);
			for (int i = 0; i < MAX_SHOWN; i++) {
				Card card = SHOWN[i];
				if (card == null || now < card.appear) {
					// Not back yet (it waited behind the pause menu): no place either.
					continue;
				}
				card.y = Float.isNaN(card.y) ? top : card.y + (top - card.y) * glide;
				int y = Math.round(card.y);
				long age = now - card.since;
				// It slides in from the edge and back out at its end (no fade: the face can't fade with it), as the newer lines' toasts.
				float in = ease(Math.min(1.0F, age / (float) SLIDE_MILLIS));
				if (card.appear > 0) {
					in = Math.min(in, ease(Math.min(1.0F, (now - card.appear) / (float) SLIDE_MILLIS)));
				}
				float out = ease(Math.min(1.0F, Math.max(0, card.showMillis() - age) / (float) SLIDE_MILLIS));
				int slide = Math.round((1 - Math.min(in, out)) * (w + margin));
				int h = card.card.paint(c, screen - margin - w + slide, y, w, compact);
				top += h + c.px(edge);
			}
		} finally {
			PixelFace.end(fontMode);
			c.end();
		}
	}

	/**
	 * Minecraft's achievement pop-up is up (an achievement for three seconds; a tutorial hint until it is done), and not held
	 * back behind a Flint screen ({@link ToastHold189}: the cards then keep their places at the top).
	 */
	private static boolean achievementShown(Minecraft mc) {
		if (mc.toast == null || mc.player == null || ToastHold189.held()) {
			return false;
		}
		ToastGuiAccessor toast = (ToastGuiAccessor) mc.toast;
		long since = toast.flint$startTime();
		if (toast.flint$achievement() == null || since == 0) {
			return false;
		}
		long age = Minecraft.getTime() - since;
		return toast.flint$tutorial() || age >= 0 && age <= ACHIEVEMENT_MILLIS;
	}

	/** Ease-out (cubic). */
	private static float ease(float t) {
		float u = 1 - Math.max(0, t);
		return 1 - u * u * u;
	}
}
