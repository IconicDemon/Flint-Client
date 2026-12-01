package com.flintclient.legacy;

import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.platform.HookGuard;
import com.flintclient.client.control.rshift.FlintFriendsScreen;
import com.flintclient.client.module.account.LauncherLink;
import com.flintclient.client.module.social.FriendsClient;
import com.flintclient.client.module.social.SocialNotices;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.KeyHint;
import com.flintclient.client.render.NoticeCard;
import com.flintclient.client.render.NoticeStyle;
import com.flintclient.client.render.PixelFace;
import com.flintclient.client.render.TextLine;
import com.flintclient.legacy.mixin.ToastGuiAccessor;
import com.flintclient.legacy.shared.Shared;
import java.util.ArrayDeque;
import net.minecraft.client.Minecraft;

/**
 * Flint's notices in Minecraft 1.8.9, which has no toasts, at the top right as the newer lines' toasts: Flint Friends' cards
 * (a friend's message, a friend request, a request accepted, a friend coming online: {@link NoticeCard}, the friend's face, their
 * name over what happened), Flint's short notices (a slim pill: files, a mod turned off after an error) and the menu hint. A
 * card slides in from the screen's edge, stays five seconds and slides back out; the ones below glide up into its place. At
 * most three show at once, the rest wait their turn; news about the same friend and kind updates its card (a friend's messages
 * add up). Who and what only, never a message's text. With either Friends notification switch on (the Friends window's
 * settings and General › Social: {@link GameOptions#FRIEND_NOTICES}, {@link GameOptions#FRIEND_MESSAGE_NOTICES}, off by
 * default) the Flint app is asked every 15 s while playing ({@link FriendsClient}); never without the game link, and none are
 * shown while the Friends window is open (it shows them already). Over everything the frame drew, in a world or a menu, below
 * Minecraft's achievement pop-up while it shows; hidden with the HUD (F1) in a world. Fault-isolated: a failure turns the
 * notices off for the session, never the game. Render thread.
 */
public final class FriendNotices189 {
	private static final long SHOW_MILLIS = 4000;
	private static final long SLIDE_MILLIS = 300;
	private static final int MAX_SHOWN = 3;
	private static final int MAX_WAITING = 8;
	/** Sizes in GUI units, as the newer lines' toast. */
	private static final float HEIGHT = NoticeStyle.HEIGHT;
	private static final float MARGIN = 4;
	private static final float SPACING = 3;
	/** Minecraft's achievement pop-up, at the top right too: the cards move down below it while it shows. */
	private static final float ACHIEVEMENT = 32;
	private static final long ACHIEVEMENT_MILLIS = 3000;
	private static final HookGuard GUARD = new HookGuard("Friends notices",
		(path, error) -> Flint.LOG.warn("Flint: the {} hook failed; it's off for this session", path, error));

	/** Notices waiting for a place: a {@link String} (a short notice) or a {@link FriendsClient.Notice} (a card). */
	private static final ArrayDeque<Object> WAITING = new ArrayDeque<>();
	private static final Card[] SHOWN = new Card[MAX_SHOWN];
	private static int count;
	/** How far down the cards are (GUI units), easing to below the achievement pop-up and back. */
	private static float below;
	private static long lastFrame;

	/** One notice on screen: its content, when it first showed, and where it is drawn now (pixels, gliding to its place). */
	private static final class Card {
		final TextLine text;
		long since;
		final TextLine secondary;
		/** The menu hint's keycap ({@link KeyHint}); null for a notice. */
		final TextLine key;
		/** A Friends card's content; null for a short notice or the hint. */
		NoticeCard card;
		/** Where it is drawn (pixels below the top; NaN until first drawn). */
		float y = Float.NaN;

		Card(String text, long since) {
			int dot = text.indexOf(" · ");
			this.text = new TextLine(FlintFonts.SMALL, dot > 0 ? text.substring(0, dot) : text);
			this.secondary = dot > 0 ? new TextLine(FlintFonts.SMALL, text.substring(dot + 1)) : null;
			this.key = null;
			this.since = since;
		}

		/** The menu hint: {@code keyName}'s keycap, then "Flint menu". */
		Card(String keyName, long since, boolean hint) {
			this.text = new TextLine(FlintFonts.SMALL, "Flint menu");
			this.secondary = null;
			this.key = new TextLine(FlintFonts.SMALL, KeyHint.shortName(keyName));
			this.since = since;
		}

		/** A Friends card. */
		Card(FriendsClient.Notice notice, long since) {
			this.text = null;
			this.secondary = null;
			this.key = null;
			this.card = new NoticeCard(notice);
			this.since = since;
		}

		/** Recap's clip card. */
		Card(NoticeCard.Recap recap, long since) {
			this.text = null;
			this.secondary = null;
			this.key = null;
			this.card = new NoticeCard(recap);
			this.since = since;
		}

		long showMillis() {
			return key != null ? KeyHint.SHOW_MILLIS : card != null ? card.showMillis() : SHOW_MILLIS;
		}
	}

	/** The menu hint waiting for a free place (its key's name), or null. */
	private static String hintKey;

	/**
	 * The menu hint ({@code store.MenuHint} says when): a small capsule with the player's menu key on a keycap and "Flint menu",
	 * first in line, for three and a half seconds or until a screen opens.
	 */
	public static void showHint(String keyName) {
		hintKey = keyName;
	}

	private FriendNotices189() {
	}

	/** Every client tick: asks the Flint app while playing, and takes what changed as cards. */
	static void tick(Minecraft mc) {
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
		if (!SocialNotices.shows(notice, friends, messages)) {
			return false;
		}
		long now = System.currentTimeMillis();
		for (Card shown : SHOWN) {
			if (shown != null && shown.card != null && shown.card.sameAs(notice) && now - shown.since < shown.showMillis() - SLIDE_MILLIS) {
				// News about the same friend and thing: its card says so and its time starts again (without sliding in again).
				shown.card = new NoticeCard(NoticeCard.merge(shown.card.notice(), notice));
				shown.since = now - SLIDE_MILLIS;
				return true;
			}
		}
		if (WAITING.size() >= MAX_WAITING) {
			WAITING.removeFirst();
		}
		WAITING.addLast(notice);
		return true;
	}

	/**
	 * Recap's clip card on 1.8.9, the same card as the newer lines': one at a time, a newer one (the saved card after the saving
	 * one) taking its place without sliding in again. Render thread.
	 */
	public static void postRecap(NoticeCard.Recap recap) {
		long now = System.currentTimeMillis();
		for (Card shown : SHOWN) {
			if (shown != null && shown.card != null && shown.card.isRecap()) {
				shown.card = new NoticeCard(recap);
				// Still sliding in: it carries on; else its time starts again where it stands.
				shown.since = now - shown.since < SLIDE_MILLIS ? shown.since : now - SLIDE_MILLIS;
				return;
			}
		}
		WAITING.removeIf(waiting -> waiting instanceof NoticeCard.Recap);
		if (WAITING.size() >= MAX_WAITING) {
			WAITING.removeFirst();
		}
		WAITING.addLast(recap);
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

	/** Every Flint notice on 1.8.9 (files, a mod turned off after an error, a pack) goes through here: one style. Render thread. */
	public static void show(String text) {
		// Minecraft's font reads a section sign as a formatting code.
		String plain = text.replace(String.valueOf((char) 0xA7), "").strip();
		if (plain.isEmpty()) {
			return;
		}
		if (WAITING.size() >= MAX_WAITING) {
			WAITING.removeFirst();
		}
		WAITING.addLast(plain);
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

	/** After the frame is drawn ({@code mixin/GameRendererMixin}): the cards, over everything. */
	public static void draw(Minecraft mc) {
		if (com.flintclient.legacy.pov.PovViewer189.viewing()) {
			return; // no notices over a POV (nor in its export): the waiting ones show once it is closed
		}
		if (!GUARD.on() || WAITING.isEmpty() && hintKey == null && noneShown()) {
			return;
		}
		try {
			long now = System.currentTimeMillis();
			for (int i = 0; i < MAX_SHOWN; i++) {
				Card shown = SHOWN[i];
				// The hint has done its job once a screen opens (the menu, say): it leaves rather than sit over it.
				if (shown != null && (now - shown.since >= shown.showMillis() || shown.key != null && mc.screen != null)) {
					SHOWN[i] = null;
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
			// The hint first in line, at the top.
			if (hintKey != null && filled < MAX_SHOWN) {
				System.arraycopy(SHOWN, 0, SHOWN, 1, MAX_SHOWN - 1);
				SHOWN[0] = new Card(hintKey, now, true);
				hintKey = null;
				filled++;
			}
			while (filled < MAX_SHOWN && !WAITING.isEmpty()) {
				Object next = WAITING.removeFirst();
				SHOWN[filled++] = next instanceof FriendsClient.Notice ? new Card((FriendsClient.Notice) next, now)
					: next instanceof NoticeCard.Recap ? new Card((NoticeCard.Recap) next, now) : new Card((String) next, now);
				count++;
			}
			float target = achievementShown(mc) ? ACHIEVEMENT : 0;
			float step = Math.min(1.0F, Math.max(0, now - lastFrame) / 120.0F);
			below = lastFrame == 0 ? target : below + (target - below) * step;
			long frame = lastFrame == 0 ? 16 : Math.max(0, now - lastFrame);
			lastFrame = now;
			if (mc.screen == null && mc.world != null && mc.options.hideGui) {
				return;
			}
			paint(mc, now, frame);
		} catch (RuntimeException | LinkageError e) {
			WAITING.clear();
			hintKey = null;
			java.util.Arrays.fill(SHOWN, null);
			GUARD.fail(e);
		}
	}

	private static void paint(Minecraft mc, long now, long frameMillis) {
		// The Flint app's theme and font, if they changed while no Flint screen was open.
		com.flintclient.client.control.ThemeSync.tick();
		Canvas c = Canvas.begin(Frame.get());
		// The font setting's font: Minecraft's at the game's own interface scale (as its own text), or Flint's own.
		int fontMode = com.flintclient.client.render.UiFont.begin(c.guiScale());
		try {
			int h = c.px(HEIGHT);
			int margin = c.px(MARGIN);
			int screen = mc.width;
			int chrome = NoticeStyle.chromeWidth(c, h);
			int gap = c.px(3);
			// Each card below the one before (the hint is shorter than a notice), gliding to its place.
			int top = c.px(MARGIN + below);
			float glide = Math.min(1.0F, frameMillis / 90.0F);
			for (int i = 0; i < MAX_SHOWN; i++) {
				Card card = SHOWN[i];
				if (card == null) {
					continue;
				}
				card.y = Float.isNaN(card.y) ? top : card.y + (top - card.y) * glide;
				int y = Math.round(card.y);
				long age = now - card.since;
				if (card.card != null) {
					// A Friends card slides in from the edge and back out at its end (no fade: the face can't fade with it).
					int w = NoticeCard.widthPx(c, screen);
					float in = ease(Math.min(1.0F, age / (float) SLIDE_MILLIS));
					float out = ease(Math.min(1.0F, Math.max(0, card.showMillis() - age) / (float) SLIDE_MILLIS));
					int slide = Math.round((1 - Math.min(in, out)) * (w + margin));
					card.card.paint(c, screen - margin - w + slide, y, w);
					top += c.px(NoticeCard.HEIGHT + SPACING);
					continue;
				}
				float alpha = NoticeStyle.alpha(age, card.showMillis());
				float in = ease(Math.min(1.0F, age / (float) SLIDE_MILLIS));
				int slide = Math.round((1 - in) * c.px(12));
				if (card.key != null) {
					// The menu hint (KeyHint): Minecraft's font at about half the interface scale, as on the newer lines.
					int unit = KeyHint.unit(c.guiScale());
					int was = PixelFace.begin(unit);
					try {
						KeyHint.paint(c, card.key, card.text, mc.width - margin + slide, y, unit, Math.max(0, mc.width - 2 * margin), alpha);
					} finally {
						PixelFace.end(was);
					}
					top += KeyHint.height(unit) + c.px(SPACING);
					continue;
				}
				// Flint's one notification style (NoticeStyle): a slim translucent pill that eases in, fades out and never leaves
				// the screen (at most its width less a margin either side; a long name is cut short).
				int wanted = chrome + c.width(card.text) + (card.secondary != null ? gap + c.width(card.secondary) : 0);
				int w = NoticeStyle.fitWidth(wanted, mc.width, margin);
				int x = mc.width - margin - w + slide;
				int tx = NoticeStyle.pill(c, x, y, w, h, alpha);
				int room = x + w - c.px(NoticeStyle.PAD) - tx;
				int cy = y + h / 2;
				int mainW = Math.min(c.width(card.text), room);
				c.text(card.text, tx, c.baselineFor(card.text, cy), NoticeStyle.fade(NoticeStyle.TEXT, alpha), room);
				if (card.secondary != null && room - mainW - gap > c.px(8)) {
					c.text(card.secondary, tx + mainW + gap, c.baselineFor(card.secondary, cy), NoticeStyle.fade(NoticeStyle.SECONDARY, alpha),
						room - mainW - gap);
				}
				top += h + c.px(SPACING);
			}
		} finally {
			PixelFace.end(fontMode);
			c.end();
		}
	}

	/** Minecraft's achievement pop-up is up (an achievement for three seconds; a tutorial hint until it is done). */
	private static boolean achievementShown(Minecraft mc) {
		if (mc.toast == null || mc.player == null) {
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
