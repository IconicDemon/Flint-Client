package com.flintclient.client.render;

import com.flintclient.client.module.social.FriendsClient.Notice;
import com.flintclient.client.platform.Faces;
import org.jspecify.annotations.Nullable;

/**
 * Flint Friends' card, the same on every line: the friend's face (their skin's, hat layer and all; their default skin's
 * until it loads, their initial when there is no player), their name over what happened ("Sent you 3 messages"), and a small
 * dot on the face's corner in the notice's colour: the theme's accent for a message, blue for a friend request, green for a
 * request accepted or a friend coming online. A solid, softly bordered card in the Flint theme (dark, or cream on a light
 * theme), its text in Minecraft's font (or the font setting's) on whole pixels, so it is crisp at every GUI scale. It slides
 * in from the screen's edge and back out (the toasts' own slide on 26.x to 1.19.x, 1.8.9's {@code FriendNotices189}).
 *
 * <p>Laid out after Feather's friend toast (a 16-unit face with its hat at the left, the name, the line under it) and the
 * Discord, macOS and NoRisk notices (an avatar, a bold title over a muted one-line body, a per-kind colour). Platform-free
 * but for the face ({@link Faces}).
 *
 * <p>Recap's clip card ({@link Recap}) is the same card: a small tile with Recap's mark in place of the face, "Saving clip…" with a
 * thin bar running under it while the clip is written, then "Clip saved" over its length and size, or "Clip not saved" and why,
 * the corner dot green when kept and red when not. The saving card becomes the saved one in place, never a second card.
 */
public final class NoticeCard {
	/** Size in GUI units: the height fits Minecraft's 32-unit toast slots with a little air between cards. */
	public static final float WIDTH = 160;
	public static final float HEIGHT = 30;
	public static final float RADIUS = 5;
	public static final float PAD = 6;
	public static final float FACE = 18;
	public static final float TEXT_GAP = 7;
	/** How long a card stays (Feather keeps a friend toast five seconds). */
	public static final long SHOW_MILLIS = 5000;
	/** The kinds' colours: a request is blue, accepted and online are green (a message takes the theme's accent). */
	public static final int REQUEST = 0xFF4FA3FF;
	public static final int ONLINE = 0xFF3DD68C;
	/** A clip that couldn't be saved, and Recap's recording dot while it saves. */
	public static final int FAILED = 0xFFFF5A5F;
	/** How long the saving card waits for the saved one before it leaves anyway. */
	public static final long SAVING_MILLIS = 30_000;

	/** Recap's clip card: where the save is. */
	public enum Phase {
		SAVING, SAVED, FAILED, OFF
	}

	/** What Recap's clip card says ("Clip saved" over "0:30 · 14.2 MB"); made on any thread, drawn on the game's. */
	public record Recap(Phase phase, String title, String subtitle) {
	}

	private final @Nullable Notice notice;
	/** Recap's clip card's content (null: a Friends card). */
	private final @Nullable Recap recap;
	/** When this card was made (the saving bar runs from it). */
	private final long born = System.currentTimeMillis();
	private final TextLine title;
	private final TextLine subtitle;
	/** The no-face initial, made the first time it is drawn. */
	private @Nullable TextLine initial;

	public NoticeCard(Notice notice) {
		this.notice = notice;
		this.recap = null;
		this.title = new TextLine(FlintFonts.UI_BOLD, notice.name());
		this.subtitle = new TextLine(FlintFonts.UI, notice.subtitle());
	}

	/** Recap's clip card. */
	public NoticeCard(Recap recap) {
		this.notice = null;
		this.recap = recap;
		this.title = new TextLine(FlintFonts.UI_BOLD, recap.title());
		this.subtitle = new TextLine(FlintFonts.UI, recap.subtitle());
	}

	/** Whether this is Recap's clip card (a newer one takes its place). */
	public boolean isRecap() {
		return recap != null;
	}

	/** How long the card stays: {@link #SHOW_MILLIS}, or while a clip saves until the saved card replaces it. */
	public long showMillis() {
		return recap != null && recap.phase() == Phase.SAVING ? SAVING_MILLIS : SHOW_MILLIS;
	}

	/** The Friends notice (a Friends card only). */
	public Notice notice() {
		return notice;
	}

	/**
	 * What {@code next} makes of this card when it is about the same thing ({@link #sameAs}): a friend's messages add up
	 * ("Sent you 3 messages"), anything else is simply the newer notice.
	 */
	public static Notice merge(Notice shown, Notice next) {
		return next.kind() == Notice.Kind.MESSAGE ? Notice.of(next.kind(), next.name(), next.friend(), shown.count() + next.count()) : next;
	}

	/** Whether {@code next} is news about the same thing (the same friend, the same kind): it updates this card instead. */
	public boolean sameAs(Notice next) {
		return notice != null && next.kind() == notice.kind() && next.friend() != null && next.friend().equals(notice.friend());
	}

	/** The colour of {@code kind}'s dot. */
	public static int accent(Notice.Kind kind) {
		return switch (kind) {
			case MESSAGE -> NoticeStyle.ACCENT;
			case REQUEST -> REQUEST;
			case ACCEPTED, ONLINE -> ONLINE;
		};
	}

	/** The card's width in pixels: {@link #WIDTH}, never wider than the screen less a margin either side. */
	public static int widthPx(Canvas c, int screenPx) {
		return NoticeStyle.fitWidth(c.px(WIDTH), screenPx, c.px(NoticeStyle.MARGIN));
	}

	/** Draws the card at ({@code x}, {@code y}) pixels, {@code w} wide and {@link #HEIGHT} tall. */
	public void paint(Canvas c, int x, int y, int w) {
		int h = c.px(HEIGHT);
		int r = c.px(RADIUS);
		int hair = Math.max(1, c.px(0.5F));
		// A soft shadow under the card, then the card with a hairline edge.
		c.roundRect(x, y + hair, w, h + hair, r, NoticeStyle.CARD_SHADOW);
		c.panel(x, y, w, h, r, hair, NoticeStyle.CARD_EDGE, NoticeStyle.CARD_FILL);
		if (recap != null) {
			paintRecap(c, recap, x, y, w, h, r);
			return;
		}
		// The face, on whole multiples of its 8 pixels (sharp at every scale).
		int face = Math.max(8, Math.round(c.px(FACE) / 8.0F) * 8);
		int fx = x + c.px(PAD);
		int fy = y + (h - face) / 2;
		face(c, notice.friend(), notice.name(), fx, fy, face);
		// The kind's dot on the face's lower right corner, ringed in the card's colour so it reads on any skin.
		int dot = Math.max(4, Math.round(face * 0.36F));
		int ring = Math.max(1, c.px(1));
		int dx = fx + face - dot + ring;
		int dy = fy + face - dot + ring;
		c.roundRect(dx - ring, dy - ring, dot + 2 * ring, dot + 2 * ring, (dot + 2 * ring) / 2, NoticeStyle.CARD_SOLID);
		c.roundRect(dx, dy, dot, dot, dot / 2, accent(notice.kind()));
		// The name over what happened, cut short to the card.
		int tx = fx + face + c.px(TEXT_GAP);
		int room = Math.max(0, x + w - c.px(PAD + 2) - tx);
		c.text(title, tx, c.baselineFor(title, y + c.px(10.5F)), NoticeStyle.TEXT, room);
		c.text(subtitle, tx, c.baselineFor(subtitle, y + c.px(20.5F)), NoticeStyle.SECONDARY, room);
	}

	/**
	 * Recap's card: its mark on a tile tinted with the theme's accent (red when the clip wasn't saved), the corner dot (pulsing
	 * red while saving, green once kept), the title over the line, and while saving a short bar gliding along the card's foot.
	 */
	private void paintRecap(Canvas c, Recap recap, int x, int y, int w, int h, int r) {
		Phase phase = recap.phase();
		int tint = phase == Phase.FAILED ? FAILED : phase == Phase.OFF ? NoticeStyle.SECONDARY : NoticeStyle.ACCENT;
		int tile = Math.max(8, Math.round(c.px(FACE) / 2.0F) * 2);
		int fx = x + c.px(PAD);
		int fy = y + (h - tile) / 2;
		c.roundRect(fx, fy, tile, tile, Math.max(2, Math.round(tile * 0.28F)), 0x2E000000 | tint & 0xFFFFFF);
		int glyph = Math.max(6, Math.round(tile * 0.66F / 2) * 2);
		c.icon(phase == Phase.FAILED ? Icon.WARNING : Icon.RECAP, fx + (tile - glyph) / 2, fy + (tile - glyph) / 2, glyph, tint);
		long age = System.currentTimeMillis() - born;
		if (phase != Phase.OFF) {
			int dot = Math.max(4, Math.round(tile * 0.36F));
			int ring = Math.max(1, c.px(1));
			int dx = fx + tile - dot + ring;
			int dy = fy + tile - dot + ring;
			int colour = phase == Phase.SAVED ? ONLINE : FAILED;
			if (phase == Phase.SAVING) {
				// A recording light: breathing gently while the clip is written.
				float pulse = 0.55F + 0.45F * (float) (0.5 + 0.5 * Math.cos(age / 1000.0 * Math.PI * 2 / 1.1));
				colour = NoticeStyle.fade(colour, pulse);
			}
			c.roundRect(dx - ring, dy - ring, dot + 2 * ring, dot + 2 * ring, (dot + 2 * ring) / 2, NoticeStyle.CARD_SOLID);
			c.roundRect(dx, dy, dot, dot, dot / 2, colour);
		}
		int tx = fx + tile + c.px(TEXT_GAP);
		int room = Math.max(0, x + w - c.px(PAD + 2) - tx);
		c.text(title, tx, c.baselineFor(title, y + c.px(10.5F)), NoticeStyle.TEXT, room);
		c.text(subtitle, tx, c.baselineFor(subtitle, y + c.px(20.5F)), NoticeStyle.SECONDARY, room);
		if (phase == Phase.SAVING) {
			// No progress to report (the encoder writes as fast as it can): a short bar glides along the card's foot instead.
			int bar = Math.max(1, c.px(1));
			int left = x + r;
			int track = Math.max(1, w - 2 * r);
			int seg = Math.max(c.px(8), track / 4);
			float t = (age % 1300L) / 1300.0F;
			float eased = t * t * (3 - 2 * t);
			int a = left + Math.round(eased * (track + seg)) - seg;
			int from = Math.max(left, a);
			int to = Math.min(left + track, a + seg);
			int by = y + h - bar - Math.max(1, c.px(1.5F));
			c.roundRect(left, by, track, bar, 0, NoticeStyle.fade(NoticeStyle.CARD_EDGE, 1));
			if (to > from) {
				c.roundRect(from, by, to - from, bar, 0, NoticeStyle.ACCENT);
			}
		}
	}

	/** {@code uuid}'s face, or {@code name}'s initial on the accent when there is no player to show. */
	private void face(Canvas c, @Nullable String uuid, String name, int x, int y, int size) {
		if (uuid != null && !uuid.isBlank()) {
			Faces.of(c.frame(), uuid, x, y, size);
			return;
		}
		c.roundRect(x, y, size, size, Math.max(1, size / 6), NoticeStyle.ACCENT);
		if (initial == null) {
			initial = new TextLine(FlintFonts.HEADING, name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(java.util.Locale.ROOT));
		}
		c.text(initial, x + (size - c.width(initial)) / 2, c.baselineFor(initial, y + size / 2), 0xFFFFFFFF);
	}
}
