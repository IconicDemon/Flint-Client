package com.flintclient.client.host;

import com.flintclient.client.FlintLog;
import com.flintclient.client.host.InviteInbox.Invite;
import com.flintclient.client.host.InviteInbox.Outcome;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.FlintFrame;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsAvatar;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsSound;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import org.jspecify.annotations.Nullable;

/**
 * A friend's world invite as a toast on the HUD (direction A, 36-toasts and 78-ingame-popups): the top right, a card with
 * the friend's real skin face (hat layer and all), "&lt;name&gt; invited you to their world", the world and its Minecraft
 * version, and Join and Dismiss. It never takes the keyboard or the mouse: while playing it only shows ("Open chat to
 * answer"), and its buttons work in chat, where the pointer is free (the HUD's chat hooks, as Music Player's buttons). So a
 * fight is never interrupted and nothing is pressed by accident. The notify cue plays once as it comes.
 *
 * <p>It stays {@link #SHOW_MILLIS} of play (the clock stops while chat is open, so a player answering is never cut short),
 * then slides out; the invite stays in Friends chat. Join asks the app ({@link InviteInbox#answer}): this game then gets the
 * join (and asks before leaving a world), or Flint starts the invite's Minecraft version; a world closed since, an expired
 * invite and the other refusals say so on the card. A closed note from the host turns the card into "This world is closed".
 * At most two show, the newest on top. Platform-free; render thread; nothing allocated per frame once a card is made.
 */
public final class InviteCard {
	/** Card size and spacing, in GUI units (1 unit = 2 design px at GUI scale 2). */
	static final float W = 264;
	static final float PAD = Ds.S16;
	static final float FACE = Ds.ICON_32;
	/** One line of the kit's 10-unit label or body text ({@code DsType.lineHeight}, kept a literal so this class loads no fonts). */
	static final float LINE = 14.5F;
	static final float H = PAD + 2 * LINE + Ds.S12 + Ds.H_SM + PAD;
	static final float MARGIN = Ds.S16;
	static final float GAP = Ds.S12;
	static final int MAX = 2;
	/** How long a card stays while playing (chat open doesn't count). */
	static final long SHOW_MILLIS = 20_000;
	/** How long a card that has said how it ended stays. */
	static final long STATUS_MILLIS = 5_000;
	/** Chat counts as open this long after its last frame told the card where the pointer is. */
	static final long CHAT_FRESH_MILLIS = 200;

	enum Phase {
		OFFER, JOINING, ENDED
	}

	private static final ArrayList<Card> CARDS = new ArrayList<>();
	private static double pointerX = -1;
	private static double pointerY = -1;
	private static long pointerAt = -1;
	/** When the cards were last drawn: a click only counts on cards drawn a moment ago (not with the HUD hidden by F1). */
	private static long paintedAt = -1;
	private static boolean failed;

	private InviteCard() {
	}

	/** A new invite: a card on top (one already showing for the same world is left as it is). Render thread. */
	static void offer(Invite invite) {
		long now = Clock.millis();
		if (!invite.open(System.currentTimeMillis())) {
			return;
		}
		for (Card card : CARDS) {
			if (card.invite.key().equals(invite.key()) && !card.leaving) {
				return;
			}
		}
		CARDS.add(0, new Card(invite, now));
		int live = 0;
		for (Card card : CARDS) {
			if (!card.leaving && ++live > MAX) {
				card.leave();
			}
		}
		DsSound.notifyCue();
	}

	/** The host closed the world {@code key} names: its card says so. */
	static void closed(String key) {
		for (Card card : CARDS) {
			if (card.invite.key().equals(key) && !card.leaving) {
				card.end(DsIcon.LOCK, "This world is closed", false);
			}
		}
	}

	/** Whether chat is open now (its pointer hook ran in the last frames). */
	static boolean chatOpen() {
		return pointerAt >= 0 && Clock.millis() - pointerAt < CHAT_FRESH_MILLIS;
	}

	/** Chat draws with the pointer at ({@code x}, {@code y}) GUI units (every frame chat is open). */
	public static void pointer(double x, double y) {
		pointerX = x;
		pointerY = y;
		pointerAt = Clock.millis();
	}

	/** A left click in chat at ({@code x}, {@code y}) GUI units: true when it pressed a card's button (chat doesn't take it). */
	public static boolean click(double x, double y) {
		if (failed || CARDS.isEmpty() || paintedAt < 0 || Clock.millis() - paintedAt > CHAT_FRESH_MILLIS) {
			return false;
		}
		try {
			for (Card card : CARDS) {
				if (card.press(x, y)) {
					return true;
				}
			}
			return false;
		} catch (RuntimeException | LinkageError e) {
			fail(e);
			return false;
		}
	}

	/** Draws the cards over the HUD (from the HUD's own frame, on every line). */
	public static void render(Frame frame) {
		if (failed || CARDS.isEmpty()) {
			return;
		}
		try {
			long now = Clock.millis();
			boolean chat = chatOpen();
			for (int i = CARDS.size() - 1; i >= 0; i--) {
				Card card = CARDS.get(i);
				card.tick(now, chat);
				if (card.gone()) {
					CARDS.remove(i);
				}
			}
			if (CARDS.isEmpty()) {
				return;
			}
			paintedAt = now;
			frame.nextLayer();
			FlintFrame.begin(frame.target());
			Canvas c = Canvas.begin(frame);
			try {
				float screenW = frame.guiWidth();
				float y = MARGIN;
				for (Card card : CARDS) {
					card.paint(c, screenW - MARGIN - W, y, chat);
					y += (H + GAP) * card.slot();
				}
			} finally {
				c.end();
				FlintFrame.end();
			}
		} catch (RuntimeException | LinkageError e) {
			fail(e);
		}
	}

	private static void fail(Throwable e) {
		failed = true;
		CARDS.clear();
		FlintLog.LOGGER.warn("Flint invites: the toast is off for this session", e);
	}

	/**
	 * QA only (a QA run's tour; a real game answers "not a QA run"): a card for a made-up invite from {@code name}
	 * ({@code uuid}: whose face), so the toast can be seen and captured. Its Join would be refused (no such message).
	 */
	public static String qaOffer(String name, String uuid, String world, String mc) {
		if (!HostSession.qaRun()) {
			return "not a QA run";
		}
		offer(new Invite(uuid, name, -1, "qaqaqaqaqa", world, "qa.invalid", mc, System.currentTimeMillis() / 1000 + 600, true));
		return "shown " + count();
	}

	/** Tests and QA: how many cards show. */
	static int count() {
		return CARDS.size();
	}

	/** Tests: drops every card. */
	static void clear() {
		CARDS.clear();
		pointerAt = -1;
		failed = false;
	}

	/** What a card's Join came to, said on the card (null: it leaves, the join is on its way). */
	static @Nullable String said(Outcome outcome, String mc) {
		return switch (outcome) {
			case HERE -> null;
			case STARTING -> "Starting Minecraft " + mc + " in Flint…";
			case CLOSED -> "This world is closed";
			case GONE -> "This invite isn't in your chat any more";
			case BLOCKED -> "This world's address can't be joined";
			case NO_PROFILE -> "Add a Minecraft " + mc + " profile in Flint to join";
			case SIGNED_OUT -> "Sign in to Flint to join";
			case NO_LINK -> "Open the Flint app to join";
			case FAILED -> "Couldn't join. Try Join in Friends.";
		};
	}

	/** One invite's card. */
	static final class Card {
		final Invite invite;
		private final TextLine title;
		private final TextLine detail;
		private final TextLine hint = new TextLine(DsType.CAPTION, "Open chat to answer");
		private final TextLine join = new TextLine(DsType.STRONG, "Join");
		private final TextLine dismiss = new TextLine(DsType.LABEL, "Dismiss");
		private final TextLine status = new TextLine(DsType.LABEL, "");
		private final DsMotion.Tween appear = new DsMotion.Tween(0);
		private final DsMotion.Tween stack = new DsMotion.Tween(0);
		private Phase phase = Phase.OFFER;
		private DsIcon statusIcon = DsIcon.LOADER_2;
		/** The status line in the warning ink (else the secondary one); the colours are read each frame (themes change). */
		private boolean warn;
		/** Play time shown so far (the clock stops while chat is open), and when it was last counted. */
		private long shown;
		private long countedAt;
		private long endedAt = -1;
		private boolean leaving;
		/** The buttons' boxes as last drawn (units); empty until drawn. */
		private float joinX;
		private float joinW;
		private float dismissX;
		private float dismissW;
		private float buttonsY = -1;
		/** Where Join's answer lands (set off the render thread, taken on it). */
		private volatile @Nullable Outcome answered;

		Card(Invite invite, long now) {
			this.invite = invite;
			String name = invite.fromName().isEmpty() ? "A friend" : invite.fromName();
			this.title = new TextLine(DsType.LABEL, name + " invited you to their world");
			String world = invite.world().isEmpty() ? "Their world" : invite.world();
			this.detail = new TextLine(DsType.BODY, world + " · Minecraft " + invite.mc() + (invite.friendsOnly() ? " · Friends only" : ""));
			this.countedAt = now;
			appear.to(1, DsMotion.SLOW);
			stack.to(1, DsMotion.SLOW);
		}

		/** How much of a slot it takes (1 while shown; shrinking as it leaves, so the one under slides up). */
		float slot() {
			return stack.value();
		}

		void tick(long now, boolean chat) {
			Outcome outcome = answered;
			if (outcome != null) {
				answered = null;
				String text = said(outcome, invite.mc());
				if (text == null) {
					leave();
				} else {
					boolean bad = outcome != Outcome.STARTING;
					end(bad ? (outcome == Outcome.CLOSED ? DsIcon.LOCK : DsIcon.ALERT_CIRCLE) : DsIcon.PLAYER_PLAY, text, bad && outcome != Outcome.CLOSED);
				}
			}
			if (!chat && phase == Phase.OFFER) {
				shown += now - countedAt;
			}
			countedAt = now;
			if (leaving) {
				return;
			}
			if (phase == Phase.OFFER && (shown > SHOW_MILLIS || !invite.open(System.currentTimeMillis()))) {
				leave();
			} else if (phase == Phase.ENDED && now - endedAt > STATUS_MILLIS && !chat) {
				leave();
			}
		}

		void end(DsIcon icon, String text, boolean warning) {
			phase = Phase.ENDED;
			statusIcon = icon;
			warn = warning;
			status.set(text);
			endedAt = Clock.millis();
		}

		void leave() {
			if (!leaving) {
				leaving = true;
				appear.exitCurve().to(0, DsMotion.LEAVE);
				stack.exitCurve().to(0, DsMotion.BASE);
			}
		}

		boolean gone() {
			return leaving && appear.done() && stack.done();
		}

		/** A click in chat: Join or Dismiss when it lands on one. */
		boolean press(double x, double y) {
			if (leaving || buttonsY < 0 || y < buttonsY || y > buttonsY + Ds.H_SM) {
				return false;
			}
			if (phase == Phase.OFFER && x >= joinX && x <= joinX + joinW) {
				phase = Phase.JOINING;
				statusIcon = DsIcon.LOADER_2;
				warn = false;
				status.set("Joining…");
				InviteInbox.answer(invite, result -> answered = result);
				return true;
			}
			if (x >= dismissX && x <= dismissX + dismissW) {
				leave();
				return true;
			}
			return false;
		}

		void paint(Canvas c, float x, float y, boolean chat) {
			float t = appear.value();
			if (t <= 0.001F) {
				buttonsY = -1;
				return;
			}
			float before = c.opacity();
			c.setOpacity(before * t);
			// Slides in from the right edge (A: a card slides in, top right).
			float slide = DsMotion.reduced() ? 0 : (1 - t) * Ds.S24;
			c.pushOffset(c.px(slide), 0);
			try {
				float r = Ds.rCard();
				DsPaint.elevation(c, x, y, W, H, r, 2);
				DsPaint.surface(c, x, y, W, H, r, DsTheme.SURFACE_2, DsTheme.LINE_STRONG);
				float face = FACE;
				float textTop = y + PAD;
				DsAvatar.paintFace(c, invite.from(), false, x + PAD, textTop + (2 * LINE - face) / 2, face);
				float left = x + PAD + face + Ds.S16;
				float right = x + W - PAD;
				DsPaint.text(c, title, left, textTop + LINE / 2, right - left, DsTheme.TEXT);
				DsPaint.text(c, detail, left, textTop + LINE + LINE / 2, right - left, DsTheme.TEXT_2);
				float rowY = textTop + 2 * LINE + Ds.S12;
				float rowCy = rowY + Ds.H_SM / 2;
				if (phase == Phase.OFFER) {
					float pad = Ds.S16;
					joinW = DsPaint.width(c, join) + 2 * pad;
					dismissW = DsPaint.width(c, dismiss) + 2 * pad;
					joinX = right - joinW;
					dismissX = joinX - Ds.S8 - dismissW;
					buttonsY = slide == 0 ? rowY : -1;
					boolean overJoin = chat && hit(joinX, rowY, joinW);
					boolean overDismiss = chat && hit(dismissX, rowY, dismissW);
					int joinFill = overJoin ? DsTheme.ACCENT_HOVER : DsTheme.ACCENT;
					DsPaint.surface(c, joinX, rowY, joinW, Ds.H_SM, Ds.rControl(), joinFill, 0);
					DsPaint.textCentered(c, join, joinX + joinW / 2, rowCy, joinW, DsTheme.ACCENT_INK);
					if (overDismiss) {
						DsPaint.surface(c, dismissX, rowY, dismissW, Ds.H_SM, Ds.rControl(), DsTheme.HOVER, 0);
					}
					DsPaint.textCentered(c, dismiss, dismissX + dismissW / 2, rowCy, dismissW, overDismiss ? DsTheme.TEXT : DsTheme.TEXT_2);
					if (!chat) {
						DsPaint.text(c, hint, x + PAD, rowCy, dismissX - Ds.S8 - (x + PAD), DsTheme.TEXT_3);
					}
				} else {
					buttonsY = phase == Phase.ENDED && slide == 0 ? rowY : -1;
					// Only Dismiss once it has ended (the card leaves by itself too); nothing while joining.
					int statusInk = warn ? DsTheme.WARNING : DsTheme.TEXT_2;
					float iconX = x + PAD;
					DsIcons.drawCentered(c, statusIcon, iconX + Ds.ICON_16 / 2, rowCy, Ds.ICON_16, statusInk);
					float textX = iconX + Ds.ICON_16 + Ds.S8;
					float textRight = right;
					if (phase == Phase.ENDED) {
						dismissW = DsPaint.width(c, dismiss) + 2 * Ds.S16;
						dismissX = right - dismissW;
						joinX = -1;
						joinW = 0;
						boolean overDismiss = chat && hit(dismissX, rowY, dismissW);
						if (overDismiss) {
							DsPaint.surface(c, dismissX, rowY, dismissW, Ds.H_SM, Ds.rControl(), DsTheme.HOVER, 0);
						}
						DsPaint.textCentered(c, dismiss, dismissX + dismissW / 2, rowCy, dismissW, overDismiss ? DsTheme.TEXT : DsTheme.TEXT_2);
						textRight = dismissX - Ds.S8;
					}
					DsPaint.text(c, status, textX, rowCy, textRight - textX, statusInk);
				}
			} finally {
				c.popOffset();
				c.setOpacity(before);
			}
		}

		private static boolean hit(float bx, float by, float bw) {
			return pointerX >= bx && pointerX <= bx + bw && pointerY >= by && pointerY <= by + Ds.H_SM;
		}
	}
}
