package com.flintclient.client.render;

import com.flintclient.client.module.social.FriendsClient.Notice;
import com.flintclient.client.platform.Faces;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import org.jspecify.annotations.Nullable;

/**
 * Flint's one toast, the same on every line (26.x, 1.21.x, 1.19.x, 1.8.9) and for everything Flint says at the top right: a
 * friend's news, a short notice ("Backed up New World"), a mod turned off after a problem, the menu hint and Recap's clip. One
 * size for all of them ({@link #WIDTH} by {@link #HEIGHT} GUI units), so a stack of toasts is one clean column: the same width,
 * right edges in line, the same padding inside and the same gap between them (owner, 12-20: never three ragged widths).
 *
 * <p>Inside, always the same layout: a 16-unit lead at the left (the friend's face, with the online dot on its corner when
 * they came online; Flint's real mark; or the kit's warning sign in the text colour), then a title over one muted line ("Fernhollow" over "Sent you 3 messages", "Zoom turned
 * off" over "It ran into a problem"), or one line centred when there is nothing under it. Human words only: a fault never says
 * "error", a key is written out in full ("Press Right Shift to answer"). The kit's look (direction A): a solid card on the
 * theme's raised surface with a hairline edge and the level-2 shadow (rings, no blur, no glow), text in the font setting's font
 * on whole pixels, icons from the kit's one icon set ({@link DsIcons}). No loops, no pulses, no progress bars: it slides in and
 * out with the toasts (Minecraft's slide on 26.x to 1.19.x, {@code FriendNotices189} on 1.8.9) and that is all that moves.
 * Platform-free but for the face ({@link Faces}).
 */
public final class NoticeCard {
	/**
	 * A toast's width in GUI units: 21 % of the GUI-scaled screen's width, never under {@link #MIN_WIDTH} nor over
	 * {@link #WIDTH} ({@link #widthUnits}), so at Minecraft's Auto GUI scale it takes about the share of the screen that
	 * Minecraft's own toasts take (184 units: 43 % of an 854 window, 38 % of 1080p), and up to 200 where the GUI scale is low.
	 */
	public static final float WIDTH = 184;
	public static final float MIN_WIDTH = 184;
	static final float WIDTH_SHARE = 0.21F;
	/**
	 * The tall card's height in GUI units, sized for the 12-20 type ramp's 10-unit lines: with {@link NoticeStyle#TOP} it fills
	 * two of Minecraft's 32-unit toast slots exactly, so a stack keeps one even gap. Only where the GUI-scaled screen is at
	 * least {@link #TALL_FROM} units tall; a shorter one gets the compact card ({@link #COMPACT_HEIGHT}).
	 */
	public static final float HEIGHT = 52;
	/** From this GUI-scaled screen height up, the tall card; under it the compact one, and at most {@link #COMPACT_SHOWN} at once. */
	public static final float TALL_FROM = 360;
	/**
	 * The compact card: one 32-unit slot with {@link #COMPACT_TOP} above it, a 16-unit lead {@link #COMPACT_PAD} from the edges,
	 * the title over a caption-size line. Its right margin is {@link #COMPACT_TOP} too, so the gap between toasts is the margin.
	 */
	public static final float COMPACT_HEIGHT = 28;
	public static final float COMPACT_TOP = 4;
	public static final float COMPACT_PAD = 6;
	public static final float COMPACT_LEAD = 16;
	static final float COMPACT_TEXT_GAP = 8;
	static final float COMPACT_GLYPH = 10;
	/**
	 * Flint toasts on screen at once: two (fit review 12-22: three at once covered the top of a 1024 x 768 window); the rest wait
	 * their turn, coming on one at a time ({@link #RELEASE_MILLIS} apart).
	 */
	public static final int SHOWN = 2;
	public static final int COMPACT_SHOWN = 2;
	/** Toasts that waited (behind a Flint menu or the pause menu) come on one at a time, this far apart. */
	public static final long RELEASE_MILLIS = 250;
	/** The most of the window's width a toast takes ({@link #toastPixels}): about a third. */
	public static final float MAX_SHARE = 0.34F;
	/** The padding all round: the lead sits {@code PAD} from the card's left, top and bottom edges. */
	public static final float PAD = 12;
	/** The lead's square (a face, or the mark or a sign centred in it), then the gap before the text. */
	public static final float LEAD = 28;
	public static final float TEXT_GAP = 10;
	/** The mark's or sign's height inside the lead's square. */
	static final float GLYPH = 18;
	/** Where the title's and the line's centres sit below the card's top, and a lone line's (the middle). */
	static final float TITLE_Y = 19;
	static final float LINE_Y = 33;
	/**
	 * The key chip (owner 12-21: "Right Shift" as a small keycap, not a sentence): its padding either side of the key's name, the
	 * gap before it on its row, and how strong its tint of the theme's ink is. Caption face, at the right of the card's last row
	 * ("Wants to be friends  [Right Shift]", "Flint menu  [Right Shift]").
	 */
	public static final float CHIP_PAD = 3;
	public static final float CHIP_GAP = 6;
	static final float CHIP_TINT = 0.10F;
	/** How strong the card's surface is: a see-through tint of the theme's raised surface, readable over snow and caves alike. */
	static final float GLASS_DARK = 0.94F;
	static final float GLASS_LIGHT = 0.95F;
	/** How long a toast stays:a friend's news (five seconds), a short notice, the menu hint. */
	public static final long SHOW_MILLIS = 5000;
	public static final long NOTE_MILLIS = 4000;
	public static final long HINT_MILLIS = 3500;
	/** How long the saving clip card waits for the saved one before it leaves anyway. */
	public static final long SAVING_MILLIS = 30_000;
	/** The muted line under a fault's notice ("Zoom turned off"), one or several at once: it leads with the warning sign. */
	public static final String PROBLEM = "It ran into a problem";
	public static final String PROBLEMS = "They ran into a problem";

	/** Recap's clip card: where the save is. */
	public enum Phase {
		SAVING, SAVED, FAILED, OFF
	}

	/** What Recap's clip card says ("Clip saved" over "0:30 · 14.2 MB"); made on any thread, drawn on the game's. */
	public record Recap(Phase phase, String title, String subtitle) {
	}

	/** What leads the card. */
	private enum Lead {
		FACE, MARK, WARNING, CLIP, CLIP_OFF
	}

	private final @Nullable Notice notice;
	private final @Nullable Recap recap;
	private final boolean hint;
	private final Lead lead;
	private final TextLine title;
	/** More of the title's sentence after it, in the body weight ("Fernhollow" then " wants to be friends"); null: none. */
	private final @Nullable TextLine titleTail;
	/** The muted line under the title; null: the title alone, centred (wrapped onto a second line when it is long). */
	private final @Nullable TextLine line;
	private final long showMillis;
	/** The no-face initial, made the first time it is drawn. */
	private @Nullable TextLine initial;
	/** A friend request's short answer line for the compact card ("Right Shift to answer"), or null for none. */
	private @Nullable String answerShort;
	/** The key in the chip at the right of the last row ("Right Shift"), or null for no chip. */
	private @Nullable String chip;
	/** The rows as last laid out ({@link #laidOut}): for this room in units, card size and pixel scale. */
	private float laidRoom = -1;
	private boolean laidCompact;
	private float laidScale = -1;
	private Row[] rows = new Row[0];

	private NoticeCard(@Nullable Notice notice, @Nullable Recap recap, boolean hint, Lead lead, TextLine title, @Nullable TextLine titleTail,
		@Nullable TextLine line, long showMillis) {
		this.notice = notice;
		this.recap = recap;
		this.hint = hint;
		this.lead = lead;
		this.title = title;
		this.titleTail = titleTail;
		this.line = line;
		this.showMillis = showMillis;
	}

	/** A friend's news, with no menu key to name (a friend request then says where to answer it). */
	public NoticeCard(Notice notice) {
		this(notice, null);
	}

	/**
	 * A friend's news: their face, their name over what happened. A friend request says how to answer it with the player's own
	 * menu key written out ({@code menuKey}, "Right Shift"; null when it isn't bound): "Fernhollow wants to be friends" over
	 * "Press Right Shift to answer".
	 */
	public NoticeCard(Notice notice, @Nullable String menuKey) {
		this(notice, null, false, Lead.FACE, new TextLine(DsType.STRONG, notice.name()), null,
			new TextLine(DsType.BODY, notice.kind() == Notice.Kind.REQUEST ? REQUEST_LINE : notice.subtitle()), SHOW_MILLIS);
		if (notice.kind() == Notice.Kind.REQUEST) {
			// Two rows: the name over "Wants to be friends" with the answer key as a chip beside it; no key bound: where to answer.
			String key = KeyHint.fullName(menuKey);
			chip = key.isEmpty() ? "Flint menu" : key;
		}
	}

	/** A friend request's muted line (the key that answers it is the chip beside it). */
	public static final String REQUEST_LINE = "Wants to be friends";

	/** Recap's clip card: the kit's video sign (a warning sign when the clip wasn't saved), the title over the line. */
	public NoticeCard(Recap recap) {
		this(null, recap, false, recap.phase() == Phase.FAILED ? Lead.WARNING : recap.phase() == Phase.OFF ? Lead.CLIP_OFF : Lead.CLIP,
			new TextLine(DsType.STRONG, recap.title()), null, recap.subtitle().isBlank() ? null : new TextLine(DsType.BODY, recap.subtitle()),
			recap.phase() == Phase.SAVING ? SAVING_MILLIS : SHOW_MILLIS);
	}

	/**
	 * A short notice: "Backed up New World", or a title and its muted line split at " · " ("Quick Play · Joining Hypixel"). One
	 * whose line is {@link #PROBLEM} or {@link #PROBLEMS} (a fault: "Zoom turned off") leads with the warning sign, the rest
	 * with Flint's mark.
	 */
	public static NoticeCard note(String text) {
		String all = text.strip();
		int dot = all.indexOf(" · ");
		String head = dot > 0 ? all.substring(0, dot).strip() : all;
		String tail = dot > 0 ? all.substring(dot + 3).strip() : "";
		boolean fault = tail.equals(PROBLEM) || tail.equals(PROBLEMS);
		return new NoticeCard(null, null, false, fault ? Lead.WARNING : Lead.MARK, new TextLine(DsType.STRONG, head), null,
			tail.isEmpty() ? null : new TextLine(DsType.BODY, tail), NOTE_MILLIS);
	}

	/** The menu hint: Flint's mark, "Flint menu" over "Press Right Shift to open it" (the key the player bound, written out). */
	public static NoticeCard hint(@Nullable String keyName) {
		String key = KeyHint.fullName(keyName);
		// One row: "Flint menu" and its key as a chip; with no key bound, where to bind one under it.
		NoticeCard card = new NoticeCard(null, null, true, Lead.MARK, new TextLine(DsType.STRONG, "Flint menu"), null,
			key.isEmpty() ? new TextLine(DsType.BODY, "Open it from the pause menu") : null, HINT_MILLIS);
		card.chip = key.isEmpty() ? null : key;
		return card;
	}

	/** A friend request's line on the compact card: the key and what it does, short ("Right Shift to answer"). */
	static String answerShort(@Nullable String menuKey) {
		String key = KeyHint.fullName(menuKey);
		return key.isEmpty() ? "Answer it in the Flint menu" : key + " to answer";
	}

	/** A friend request's line: how to answer it. */
	static String answerLine(@Nullable String menuKey) {
		String key = KeyHint.fullName(menuKey);
		return key.isEmpty() ? "Answer it in the Flint menu" : "Press " + key + " to answer";
	}

	/** Whether this is Recap's clip card (a newer one takes its place). */
	public boolean isRecap() {
		return recap != null;
	}

	/** Whether this is a plain notice ({@link #note}): a newer one takes its place, one at a time. */
	public boolean isNote() {
		return notice == null && recap == null && !hint;
	}

	/** Whether this is the menu hint (it leaves as soon as a screen opens). */
	public boolean isHint() {
		return hint;
	}

	/** How long the toast stays (the toasts' display-time setting multiplies it on 26.x to 1.19.x). */
	public long showMillis() {
		return showMillis;
	}

	/** The Friends notice (a friend's card only; null for the others). */
	public @Nullable Notice notice() {
		return notice;
	}

	/** The title as written (QA and tests). */
	public String titleText() {
		return title.text() + (titleTail != null ? titleTail.text() : "");
	}

	/** The muted line as written, or "" (QA and tests). */
	public String lineText() {
		return line != null ? line.text() : "";
	}

	/** The key in the card's chip ("Right Shift"), or "" for none (QA and tests). */
	public String chipText() {
		return chip != null ? chip : "";
	}

	/** Whether it leads with the warning sign (a fault, a clip not saved). */
	public boolean warns() {
		return lead == Lead.WARNING;
	}

	/**
	 * What {@code next} makes of this card when it is about the same thing ({@link #sameAs}): a friend's messages add up
	 * ("Sent you 3 messages"), anything else is simply the newer notice.
	 */
	public static Notice merge(Notice shown, Notice next) {
		if (next.kind() == Notice.Kind.GROUP_MESSAGE && next.group() != null) {
			return Notice.group(next.group(), next.name(), next.friend(), next.by(), shown.count() + next.count());
		}
		return next.kind() == Notice.Kind.MESSAGE ? Notice.of(next.kind(), next.name(), next.friend(), shown.count() + next.count()) : next;
	}

	/** Whether {@code next} is news about the same thing (the same friend, the same kind): it updates this card instead. */
	public boolean sameAs(Notice next) {
		if (notice != null && next.kind() == Notice.Kind.GROUP_MESSAGE && notice.kind() == Notice.Kind.GROUP_MESSAGE) {
			return next.group() != null && next.group().equals(notice.group());
		}
		return notice != null && next.kind() == notice.kind() && next.friend() != null && next.friend().equals(notice.friend());
	}

	/**
	 * Pixels per unit Flint's toasts are drawn at on a {@code windowW × windowH} window (fit review 12-22): from the window's
	 * height as Flint's menus ({@link com.flintclient.client.ui.kit.UiScale#flint}, 2 at 1080p), never Minecraft's GUI scale (at
	 * Auto on 1024 x 768 a card was 55 % of the window), on a whole number so pixel text stays crisp, and no wider than about a
	 * third of the window ({@link #MAX_SHARE}: a portrait window). At least 1. 1080p: 2 (368 px), 1440p: 3, 2160p: 4. Pure.
	 */
	public static int toastPixels(int windowW, int windowH) {
		if (windowW <= 0 || windowH <= 0) {
			return 1;
		}
		float flint = com.flintclient.client.ui.kit.UiScale.flint(0, windowW, windowH, 0, 0);
		int fromHeight = Math.max(1, Math.round(flint));
		int fromWidth = Math.max(1, Math.round(MAX_SHARE * windowW / MIN_WIDTH));
		return Math.min(fromHeight, fromWidth);
	}

	/**
	 * Whether a toast may come on at {@code nowMillis} when the last one came on at {@code lastMillis} (0: none yet): one at a
	 * time, {@link #RELEASE_MILLIS} apart, so toasts that waited (behind the pause menu, a Flint menu) come back one by one. Pure.
	 */
	public static boolean turn(long lastMillis, long nowMillis) {
		return lastMillis == 0 || nowMillis - lastMillis >= RELEASE_MILLIS || nowMillis < lastMillis - 60_000;
	}

	/** A toast's width in GUI units on a screen {@code guiW} GUI units wide: 21 % of it, from {@link #MIN_WIDTH} to {@link #WIDTH}. */
	public static float widthUnits(float guiW) {
		return Math.max(MIN_WIDTH, Math.min(WIDTH, Math.round(WIDTH_SHARE * guiW)));
	}

	/** Whether a screen {@code guiH} GUI units tall gets the compact card (under {@link #TALL_FROM}). */
	public static boolean compact(float guiH) {
		// Owner 12-21: every screen gets the slim one-slot card (the tall one read as a heavy slab).
		return true;
	}

	/** The card's height in GUI units. */
	public static float height(boolean compact) {
		return compact ? COMPACT_HEIGHT : HEIGHT;
	}

	/** The space above a card in its slot (the first one's distance from the top and the gap between two), and its right margin. */
	public static float top(boolean compact) {
		return compact ? COMPACT_TOP : NoticeStyle.TOP;
	}

	/** A toast's full height in GUI units, the card and the space above it: one 32-unit slot (compact) or two. */
	public static int slotUnits(boolean compact) {
		return Math.round(height(compact) + top(compact));
	}

	/** Flint toasts on screen at once. */
	public static int maxShown(boolean compact) {
		return compact ? COMPACT_SHOWN : SHOWN;
	}

	/**
	 * Every toast's width in pixels on a screen {@code screenPx} pixels wide ({@link #widthUnits} of its GUI-scaled width),
	 * never wider than the screen less a margin either side.
	 */
	public static int widthPx(Canvas c, int screenPx, boolean compact) {
		float guiW = screenPx / Math.max(0.0001F, c.unitScale());
		return NoticeStyle.fitWidth(c.px(widthUnits(guiW)), screenPx, c.px(top(compact)));
	}

	/** The lead's square in pixels: on whole multiples of 8 (a face's 8 skin pixels land on whole pixels at every scale). */
	static int leadPx(float unitScale) {
		return leadPx(unitScale, false);
	}

	static int leadPx(float unitScale, boolean compact) {
		return Math.max(8, Math.round((compact ? COMPACT_LEAD : LEAD) * unitScale / 8.0F) * 8);
	}

	/** The status dot's size for a {@code face}-pixel face: even, about a third of it, never under 4 pixels. */
	static int dotPx(int face) {
		return Math.max(4, Math.round(face * 0.34F / 2) * 2);
	}

	/**
	 * The kit's level-2 shadow (menus, popovers, toasts): {@link DsPaint#elevation}, given the card's pixel box back in units
	 * (it rounds them to the same pixels).
	 */
	private static void shadow(Canvas c, int x, int y, int w, int h, int r) {
		float s = Math.max(0.0001F, c.unitScale());
		DsPaint.elevation(c, x / s, y / s, w / s, h / s, r / s, 2);
	}

	/** Most rows the title takes (a long world or fault name: two, then it ends in "…") and most muted rows under it. */
	static final int TITLE_ROWS = 2;
	static final int MUTED_ROWS = 4;

	/** Measures text in GUI units (the game: a canvas at the toast's scale; tests: the font files). */
	public interface Measure {
		float width(FontFace face, String text);
	}

	/** One row of the card's text: {@code text} in {@code face}, and a tail after it on the same row (the title's sentence). */
	public record RowSpec(FontFace face, String text, @Nullable FontFace tailFace, @Nullable String tail, boolean muted, @Nullable String chip) {
		public RowSpec(FontFace face, String text, @Nullable FontFace tailFace, @Nullable String tail, boolean muted) {
			this(face, text, tailFace, tail, muted, null);
		}
	}

	/** The key chip's width in units, the gap before it included ({@link #CHIP_GAP}, {@link #CHIP_PAD}). */
	public static float chipUnits(String key, Measure m) {
		return CHIP_GAP + 2 * CHIP_PAD + m.width(DsType.CAPTION, key);
	}

	/** A row as drawn: its lines made once. */
	private record Row(TextLine first, @Nullable TextLine second, boolean muted, @Nullable TextLine chip) {
	}

	/**
	 * Lays the card's words out in rows for {@code room} units of text width, never cutting a normal name or sentence short:
	 * the title's sentence on one row when it fits beside the name ("Fernhollow wants to be friends"), else the name over the
	 * rest ("Wants to be friends"); a title too long for a row (a world's or a fault's) takes two, then ends in "…"; the muted
	 * line wraps onto up to {@link #MUTED_ROWS} rows. The compact card writes a friend request's answer short ("Right Shift to
	 * answer") and puts its muted words in the caption size. Pure.
	 */
	public static java.util.List<RowSpec> layout(String title, @Nullable String tail, @Nullable String line, float room, boolean compact,
		Measure m) {
		java.util.List<RowSpec> out = new java.util.ArrayList<>();
		FontFace muted = compact ? DsType.CAPTION : DsType.BODY;
		java.util.List<String> under = new java.util.ArrayList<>();
		if (tail != null && !tail.isBlank()) {
			if (m.width(DsType.STRONG, title) + m.width(DsType.BODY, tail) <= room) {
				out.add(new RowSpec(DsType.STRONG, title, DsType.BODY, tail, false));
			} else {
				for (String row : wrap(title, DsType.STRONG, room, TITLE_ROWS, m)) {
					out.add(new RowSpec(DsType.STRONG, row, null, null, false));
				}
				String rest = tail.strip();
				under.add(Character.toUpperCase(rest.charAt(0)) + rest.substring(1));
			}
		} else {
			for (String row : wrap(title, DsType.STRONG, room, TITLE_ROWS, m)) {
				out.add(new RowSpec(DsType.STRONG, row, null, null, false));
			}
		}
		if (line != null && !line.isBlank()) {
			under.add(line);
		}
		int left = MUTED_ROWS;
		for (String paragraph : under) {
			for (String row : wrap(paragraph, muted, room, Math.max(1, Math.min(2, left)), m)) {
				if (left-- > 0) {
					out.add(new RowSpec(muted, row, null, null, true));
				}
			}
		}
		return out;
	}

	/**
	 * {@code text} in rows at most {@code room} units wide, split at spaces, at most {@code max} rows (the last one keeps the rest,
	 * to end in "…" when drawn); a single word wider than the room is a row of its own. Pure.
	 */
	static java.util.List<String> wrap(String text, FontFace face, float room, int max, Measure m) {
		java.util.List<String> rows = new java.util.ArrayList<>();
		String rest = text.strip();
		while (!rest.isEmpty()) {
			if (rows.size() == max - 1 || m.width(face, rest) <= room) {
				rows.add(rest);
				break;
			}
			int cut = -1;
			for (int i = rest.indexOf(' '); i > 0; i = rest.indexOf(' ', i + 1)) {
				if (m.width(face, rest.substring(0, i)) > room) {
					break;
				}
				cut = i;
			}
			if (cut <= 0) {
				// No space early enough: the first word alone (a long name), the rest on the next row.
				int space = rest.indexOf(' ');
				if (space <= 0) {
					rows.add(rest);
					break;
				}
				cut = space;
			}
			rows.add(rest.substring(0, cut));
			rest = rest.substring(cut + 1).strip();
		}
		return rows;
	}

	/** The rows' height in units (a title row and a muted row are each their face's line). */
	static float rowsHeight(java.util.List<RowSpec> rows) {
		float h = 0;
		for (RowSpec row : rows) {
			h += DsType.lineHeight(row.face());
		}
		return h;
	}

	/**
	 * The card's height in units for {@code rowsHeight} units of text: the compact or tall card, or taller by whole 32-unit toast
	 * slots when its words need more rows (so a stack keeps its even gaps).
	 */
	public static float heightFor(float rowsHeight, boolean compact) {
		float base = height(compact);
		float pad = (base - DsType.lineHeight(DsType.STRONG) - DsType.lineHeight(compact ? DsType.CAPTION : DsType.BODY)) / 2;
		float need = rowsHeight + 2 * Math.max(compact ? 1.0F : 8.0F, pad);
		if (need <= base) {
			return base;
		}
		float slots = (float) Math.ceil((need + top(compact)) / 32.0F);
		return slots * 32 - top(compact);
	}

	/** The text room in units on a card {@code widthUnits} wide. */
	public static float textRoom(float widthUnits, boolean compact) {
		return compact ? widthUnits - 2 * COMPACT_PAD - COMPACT_LEAD - COMPACT_TEXT_GAP : widthUnits - 2 * PAD - LEAD - TEXT_GAP;
	}

	/** This card's height in units on a card {@code widthUnits} wide (measured with {@code m}). */
	public float heightUnits(float widthUnits, boolean compact, Measure m) {
		return heightFor(rowsHeight(specs(textRoom(widthUnits, compact), compact, m)), compact);
	}

	/** This card's height in units at {@code unitScale}, laid out with Flint's measuring canvas (outside a frame). */
	public float heightUnits(float widthUnits, boolean compact, float unitScale) {
		Canvas m = Canvas.measuring(unitScale);
		return heightUnits(widthUnits, compact, measure(m));
	}

	/** This card's rows on a card {@code widthUnits} wide (measured with {@code m}): the QA guard that nothing is cut short. */
	public java.util.List<RowSpec> rows(float widthUnits, boolean compact, Measure m) {
		return specs(textRoom(widthUnits, compact), compact, m);
	}

	private java.util.List<RowSpec> specs(float room, boolean compact, Measure m) {
		String muted = line != null ? line.text() : null;
		if (answerShort != null && (compact || m.width(DsType.BODY, muted) > room)) { // short where the full line would wrap (Minecraft's 160-unit column)
			muted = answerShort;
		}
		java.util.List<RowSpec> rows = layout(title.text(), titleTail != null ? titleTail.text() : null, muted, room, compact, m);
		if (chip == null || rows.isEmpty()) {
			return rows;
		}
		// The key chip at the right of the last row when it fits beside its words, else beside an earlier row (the name, in
		// Minecraft's narrow toast column), else on a row of its own (never cut).
		float cw = chipUnits(chip, m);
		for (int i = rows.size() - 1; i >= 0; i--) {
			RowSpec r = rows.get(i);
			float w = m.width(r.face(), r.text()) + (r.tail() != null ? m.width(r.tailFace(), r.tail()) : 0);
			if (w + cw <= room) {
				rows.set(i, new RowSpec(r.face(), r.text(), r.tailFace(), r.tail(), r.muted(), chip));
				return rows;
			}
		}
		rows.add(new RowSpec(compact ? DsType.CAPTION : DsType.BODY, "", null, null, true, chip));
		return rows;
	}

	private static Measure measure(Canvas c) {
		float s = Math.max(0.0001F, c.unitScale());
		return (face, text) -> c.width(new TextLine(face, text)) / s;
	}

	/** The rows for {@code room} units on this canvas, laid out again only when the room, card or scale changes. */
	private Row[] laidOut(Canvas c, float room, boolean compact) {
		if (room != laidRoom || compact != laidCompact || c.unitScale() != laidScale) {
			laidRoom = room;
			laidCompact = compact;
			laidScale = c.unitScale();
			java.util.List<RowSpec> specs = specs(room, compact, measure(c));
			rows = new Row[specs.size()];
			for (int i = 0; i < rows.length; i++) {
				RowSpec s = specs.get(i);
				rows[i] = new Row(new TextLine(s.face(), s.text()), s.tail() != null ? new TextLine(s.tailFace(), s.tail()) : null, s.muted(),
					s.chip() != null ? new TextLine(DsType.CAPTION, s.chip()) : null);
			}
		}
		return rows;
	}

	/** Draws the tall card at ({@code x}, {@code y}) pixels, {@code w} wide. */
	public void paint(Canvas c, int x, int y, int w) {
		paint(c, x, y, w, false);
	}

	/**
	 * Draws the card at ({@code x}, {@code y}) pixels, {@code w} wide and as tall as its words need ({@link #heightUnits}: the
	 * compact or tall card, or taller by whole slots). Returns its height in pixels.
	 */
	public int paint(Canvas c, int x, int y, int w, boolean compact) {
		float s = Math.max(0.0001F, c.unitScale());
		float room = Math.max(0, textRoom(w / s, compact));
		Row[] laid = laidOut(c, room, compact);
		float rowsH = 0;
		for (Row row : laid) {
			rowsH += DsType.lineHeight(row.first().face());
		}
		int h = c.px(heightFor(rowsH, compact));
		if (com.flintclient.client.control.LookChoice.isOld(com.flintclient.client.control.LookChoice.Part.TOASTS)) {
			// The Old toasts (1.0.8's look) on the same rows, size and slot as the New: one column, words never cut.
			paintOld(c, laid, x, y, w, h, rowsH, compact);
			return h;
		}
		int base = c.px(height(compact));
		int r = Math.min(c.px(compact ? Ds.rControl() : Ds.rCard()), base / 2);
		int hair = Math.max(1, c.px(0.5F));
		// A see-through card tinted with the theme's raised surface (dark ink on the light themes' light card), a hairline edge,
		// no shadow (it would show through) and no glow: readable over bright snow and a dark cave alike.
		c.panel(x, y, w, h, r, hair, DsTheme.LINE, glass());
		// The lead, in its square at the left, centred on the card's words.
		int box = leadPx(c.unitScale(), compact);
		int lx = x + c.px(compact ? COMPACT_PAD : PAD);
		int ly = y + (h - box) / 2;
		paintLead(c, lx, ly, box, compact);
		// The text, all starting at the same x on every toast of the stack, its rows centred in the card.
		int tx = lx + box + c.px(compact ? COMPACT_TEXT_GAP : TEXT_GAP);
		int roomPx = Math.max(0, x + w - c.px(compact ? COMPACT_PAD : PAD) - tx);
		int ry = y + (h - c.px(rowsH)) / 2;
		for (Row row : laid) {
			int lh = c.px(DsType.lineHeight(row.first().face()));
			int cy = ry + lh / 2;
			int ink = row.muted() ? DsTheme.TEXT_2 : DsTheme.TEXT;
			int textRoom = roomPx;
			if (row.chip() != null) {
				textRoom = Math.max(0, roomPx - chip(c, row.chip(), x + w - c.px(compact ? COMPACT_PAD : PAD), cy, hair) - c.px(CHIP_GAP));
			}
			if (!row.first().text().isEmpty()) {
				int fw = Math.min(c.width(row.first()), textRoom);
				c.text(row.first(), tx, c.baselineFor(row.first(), cy), ink, textRoom);
				if (row.second() != null && textRoom - fw > 0) {
					c.text(row.second(), tx + fw, c.baselineFor(row.second(), cy), ink, textRoom - fw);
				}
			}
			ry += lh;
		}
		return h;
	}

	/** The 1.0.8 card's corner radius, the face's most height and the friend's dot's colours (Old toasts). */
	static final float OLD_RADIUS = 5;
	static final float OLD_FACE = 18;
	/** The 1.0.8 menu hint's capsule, in units: its height, the keycap's, the inset around the keycap, the keycap's padding. */
	static final float OLD_HINT_H = 15;
	static final float OLD_KEY_H = 11;
	static final float OLD_INSET = 2;
	static final float OLD_KEY_PAD = 3;
	static final float OLD_GAP = 4;
	static final float OLD_END = 6;

	/**
	 * The Old toasts (1.9.1 "New vs Old", {@code LookChoice.Part.TOASTS}): 1.0.8's look on 1.0.9's card. A friend's news, a
	 * notice and Recap's clip: 1.0.8's solid card in the Flint theme ({@link NoticeStyle#CARD_FILL}, a hairline
	 * {@link NoticeStyle#CARD_EDGE}, 5-unit corners), the friend's face with its hat at the left, the name in white over a grey
	 * line, the answer key on 1.0.8's accent keycap. The menu hint: 1.0.8's small capsule, the key on the accent keycap and "Flint
	 * menu" beside it. Every 1.0.9 fix stays: the same rows and size as the New card (words wrap, never cut; one column; at most
	 * two at once; drawn at the toast scale from the window, readable at every GUI scale), the face centred on whole multiples of
	 * its 8 skin pixels with 1.0.8's dot inside its corner, the key written out ("Right Shift"), neutral signs, no tinted tiles; a
	 * one-row notice is 1.0.8's pill (accent line, mark, words).
	 */
	private void paintOld(Canvas c, Row[] laid, int x, int y, int w, int h, float rowsH, boolean compact) {
		int hair = Math.max(1, c.px(0.5F));
		if (hint) {
			paintOldHint(c, x, y, w, h);
			return;
		}
		int pad = c.px(compact ? COMPACT_PAD : PAD);
		// The text starts where the New card's does (every toast of a stack in line), so the lead fits the space before it.
		int tx = x + pad + leadPx(c.unitScale(), compact) + c.px(compact ? COMPACT_TEXT_GAP : TEXT_GAP);
		if (lead == Lead.MARK && laid.length == 1) {
			// 1.0.8's notice: a see-through pill, a thin accent line and Flint's mark before the words (one row: the pill's round
			// ends never reach a word).
			c.roundRect(x, y, w, h, h / 2, NoticeStyle.FILL);
			int accentW = Math.max(1, c.px(1));
			int accentH = Math.max(2, Math.round(h * 0.5F));
			int ax = x + Math.max(c.px(4), h / 3);
			c.roundRect(ax, y + (h - accentH) / 2, accentW, accentH, accentW / 2, NoticeStyle.ACCENT);
			int markH = Math.max(2, Math.min(Math.round(h * 0.56F), tx - ax - accentW - c.px(6)));
			c.mark(ax + accentW + c.px(3), y + (h - markH) / 2, markH, 1.0F);
			Row row = laid[0];
			int room = Math.max(0, x + w - Math.max(pad, h / 3) - tx);
			int cy = y + h / 2;
			int fw = Math.min(c.width(row.first()), room);
			c.text(row.first(), tx, c.baselineFor(row.first(), cy), NoticeStyle.TEXT, room);
			if (row.second() != null && room - fw > 0) {
				c.text(row.second(), tx + fw, c.baselineFor(row.second(), cy), NoticeStyle.TEXT, room - fw);
			}
			return;
		}
		int r = Math.min(c.px(OLD_RADIUS), h / 2);
		// 1.0.8's solid card: a soft shadow along its foot, a hairline edge.
		c.roundRect(x, y + hair, w, h + hair, r, NoticeStyle.CARD_SHADOW);
		c.panel(x, y, w, h, r, hair, NoticeStyle.CARD_EDGE, NoticeStyle.CARD_FILL);
		int lx = x + pad;
		int most = Math.max(8, Math.min(tx - lx - c.px(3), h - 2 * Math.max(1, c.px(3))));
		int face = Math.max(8, Math.min(most, c.px(OLD_FACE)) / 8 * 8);
		int ly = y + (h - face) / 2;
		paintOldLead(c, lx, ly, face);
		int roomPx = Math.max(0, x + w - pad - tx);
		int ry = y + (h - c.px(rowsH)) / 2;
		for (Row row : laid) {
			int lh = c.px(DsType.lineHeight(row.first().face()));
			int cy = ry + lh / 2;
			int ink = row.muted() ? NoticeStyle.SECONDARY : NoticeStyle.TEXT;
			int textRoom = roomPx;
			if (row.chip() != null) {
				textRoom = Math.max(0, roomPx - oldKeycap(c, row.chip(), x + w - pad, cy, hair) - c.px(CHIP_GAP));
			}
			if (!row.first().text().isEmpty()) {
				int fw = Math.min(c.width(row.first()), textRoom);
				c.text(row.first(), tx, c.baselineFor(row.first(), cy), ink, textRoom);
				if (row.second() != null && textRoom - fw > 0) {
					c.text(row.second(), tx + fw, c.baselineFor(row.second(), cy), ink, textRoom - fw);
				}
			}
			ry += lh;
		}
	}

	/** The Old card's lead in its {@code size}-pixel square: the face (or initial), the mark, or a sign in 1.0.8's colours. */
	private void paintOldLead(Canvas c, int lx, int ly, int size) {
		int glyph = Math.max(6, Math.round(size * 0.72F / 2) * 2);
		int gx = lx + (size - glyph) / 2;
		int gy = ly + (size - glyph) / 2;
		switch (lead) {
			case FACE -> {
				String uuid = notice.friend();
				if (uuid != null && !uuid.isBlank()) {
					Faces.of(c.frame(), uuid, lx, ly, size);
				} else {
					c.roundRect(lx, ly, size, size, Math.max(1, size / 6), NoticeStyle.ACCENT);
					if (initial == null) {
						String name = notice.name();
						initial = new TextLine(DsType.STRONG, name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(java.util.Locale.ROOT));
					}
					c.text(initial, lx + (size - c.width(initial)) / 2, c.baselineFor(initial, ly + size / 2), Palette.ACCENT_INK);
				}
				// 1.0.8's dot in the news's colour (blue a request, green accepted or online, the accent a message), ringed in the
				// card's colour, inside the face's corner (1.0.8 hung it off the edge), round and even at every scale.
				int dot = dotPx(size);
				int ring = Math.max(1, c.px(1));
				int dx = lx + size - dot;
				int dy = ly + size - dot;
				c.roundRect(dx - ring, dy - ring, dot + 2 * ring, dot + 2 * ring, (dot + 2 * ring) / 2, NoticeStyle.CARD_SOLID);
				c.roundRect(dx, dy, dot, dot, dot / 2, oldDot(notice.kind()));
			}
			case MARK -> c.mark(lx + (size - MaskAtlas.markWidth(glyph)) / 2, gy, glyph, 1.0F);
			// Signs in the text colours (1.0.9's owner rules kept: a neutral warning sign, no tinted tiles).
			case WARNING -> c.icon(Icon.WARNING, gx, gy, glyph, NoticeStyle.TEXT);
			case CLIP -> c.icon(Icon.RECAP, gx, gy, glyph, NoticeStyle.SECONDARY);
			case CLIP_OFF -> c.icon(Icon.RECAP, gx, gy, glyph, NoticeStyle.fade(NoticeStyle.SECONDARY, 0.6F));
		}
	}

	/** 1.0.8's dot colours: blue a friend request, green accepted or online; a message the theme's accent. */
	static final int OLD_REQUEST = 0xFF4FA3FF;
	static final int OLD_ONLINE = 0xFF3DD68C;

	static int oldDot(Notice.Kind kind) {
		return switch (kind) {
			case REQUEST -> OLD_REQUEST;
			case ACCEPTED, ONLINE -> OLD_ONLINE;
			default -> NoticeStyle.ACCENT;
		};
	}

	/**
	 * 1.0.8's keycap: the key's name on the theme's accent with a darker lip along its bottom, its right edge at {@code right},
	 * centred on {@code cy}, the same size as the New chip (the rows were laid out for it). Returns its width in pixels.
	 */
	private static int oldKeycap(Canvas c, TextLine key, int right, int cy, int hair) {
		int kw = c.width(key) + 2 * c.px(CHIP_PAD);
		int kh = c.px(DsType.lineHeight(DsType.CAPTION) - 1);
		int kx = right - kw;
		int ky = cy - kh / 2 - hair / 2;
		int kr = Math.max(1, c.px(2));
		int lip = Math.max(1, c.px(1));
		c.roundRect(kx, ky, kw, kh, kr, Palette.ACCENT_PRESS);
		c.roundRect(kx, ky, kw, kh - lip, kr, Palette.ACCENT);
		c.text(key, kx + c.px(CHIP_PAD), c.baselineFor(key, ky + (kh - lip) / 2), Palette.ACCENT_INK, kw - 2 * c.px(CHIP_PAD));
		return kw;
	}

	/** The Old menu hint's lines, made the first time it is drawn: the key in full and "Flint menu". */
	private @Nullable TextLine oldKey;
	private @Nullable TextLine oldLabel;

	/**
	 * 1.0.8's menu hint: a small see-through capsule at the top right of the toast's slot, the player's key on the accent keycap
	 * ("Right Shift", written out as 1.0.9 does) and "Flint menu" beside it; with no key bound, "Open Flint from the pause menu".
	 * At most the card's width (the label is left out before the keycap is cut).
	 */
	private void paintOldHint(Canvas c, int x, int y, int w, int h) {
		if (oldLabel == null) {
			oldLabel = new TextLine(DsType.CAPTION, chip == null ? "Open Flint from the pause menu" : "Flint menu");
			oldKey = chip == null ? null : new TextLine(DsType.CAPTION, chip);
		}
		int ch = c.px(OLD_HINT_H);
		int inset = c.px(OLD_INSET);
		int keyPad = c.px(OLD_KEY_PAD);
		int keyW = oldKey != null ? c.width(oldKey) + 2 * keyPad : 0;
		int labelW = c.width(oldLabel);
		int full = (oldKey != null ? inset + keyW + c.px(OLD_GAP) : c.px(OLD_END)) + labelW + c.px(OLD_END);
		boolean withLabel = full <= w || oldKey == null;
		int cw = Math.min(w, withLabel ? full : keyW + 2 * inset);
		int cx = x + w - cw;
		int cy = y + (h - ch) / 2;
		int keyR = c.px(2);
		c.roundRect(cx, cy, cw, ch, keyR + inset, NoticeStyle.FILL);
		int after = cx + c.px(OLD_END);
		if (oldKey != null) {
			int kx = cx + inset;
			int kh = c.px(OLD_KEY_H);
			int ky = cy + (ch - kh) / 2;
			int kw = Math.min(keyW, cw - 2 * inset);
			int lip = Math.max(1, c.px(1));
			c.roundRect(kx, ky, kw, kh, keyR, Palette.ACCENT_PRESS);
			c.roundRect(kx, ky, kw, kh - lip, keyR, Palette.ACCENT);
			c.text(oldKey, kx + keyPad, c.baselineFor(oldKey, ky + (kh - lip) / 2), Palette.ACCENT_INK, kw - 2 * keyPad);
			after = kx + kw + c.px(OLD_GAP);
		}
		if (withLabel) {
			c.text(oldLabel, after, c.baselineFor(oldLabel, cy + ch / 2), NoticeStyle.TEXT, Math.max(0, cx + cw - after));
		}
	}

	/** The card's see-through surface: the theme's raised surface at {@link #GLASS_DARK} (or {@link #GLASS_LIGHT} on a light theme). */
	static int glass() {
		return DsTheme.alpha(DsTheme.SURFACE_2 | 0xFF000000, DsTheme.light() ? GLASS_LIGHT : GLASS_DARK);
	}

	/**
	 * A keycap: the key's name in the caption face on a faint tint of the theme's ink, a hairline edge and a one-pixel deeper
	 * bottom edge (a key, not a button), its right edge at {@code right}, centred on {@code cy}. Returns its width in pixels.
	 */
	private static int chip(Canvas c, TextLine key, int right, int cy, int hair) {
		int kw = c.width(key) + 2 * c.px(CHIP_PAD);
		int kh = c.px(DsType.lineHeight(DsType.CAPTION) - 1);
		int kx = right - kw;
		int ky = cy - kh / 2 - hair / 2;
		int kr = Math.max(1, c.px(2.5F));
		c.panel(kx, ky, kw, kh, kr, hair, DsTheme.LINE, DsTheme.alpha(DsTheme.TEXT | 0xFF000000, CHIP_TINT));
		// The key's deeper bottom edge: one more hairline under its straight part (the chip's fill is see-through, so it is
		// drawn beside it, never under it).
		c.roundRect(kx + kr, ky + kh, Math.max(1, kw - 2 * kr), hair, 0, DsTheme.LINE);
		c.text(key, kx + c.px(CHIP_PAD), c.baselineFor(key, ky + kh / 2), DsTheme.TEXT);
		return kw;
	}

	private void paintLead(Canvas c, int lx, int ly, int box, boolean compact) {
		int glyph = Math.max(6, Math.round(c.px(compact ? COMPACT_GLYPH : GLYPH) / 2.0F) * 2);
		int gx = lx + (box - glyph) / 2;
		int gy = ly + (box - glyph) / 2;
		switch (lead) {
			case FACE -> {
				face(c, notice.friend(), notice.name(), lx, ly, box);
				if (notice.kind() != Notice.Kind.ONLINE) {
					return;
				}
				// A friend coming online: the online status dot on the face's lower right corner, flush with its edges, ringed in the
				// card's colour so it reads on any skin: even sizes, so it is round and centred at every GUI scale. No other card has a
				// dot (a dot means a status, nothing else).
				int dot = dotPx(box);
				int ring = Math.max(1, c.px(1));
				int dx = lx + box - dot;
				int dy = ly + box - dot;
				c.roundRect(dx - ring, dy - ring, dot + 2 * ring, dot + 2 * ring, (dot + 2 * ring) / 2, DsTheme.SURFACE_2 | 0xFF000000);
				c.roundRect(dx, dy, dot, dot, dot / 2, DsTheme.SUCCESS);
			}
			case MARK -> c.mark(lx + (box - MaskAtlas.markWidth(glyph)) / 2, gy, glyph, 1.0F);
			case WARNING -> sign(c, DsIcon.ALERT_TRIANGLE, Icon.WARNING, gx, gy, glyph, DsTheme.TEXT);
			case CLIP -> sign(c, DsIcon.VIDEO, Icon.RECAP, gx, gy, glyph, DsTheme.TEXT_2);
			case CLIP_OFF -> sign(c, DsIcon.VIDEO, Icon.RECAP, gx, gy, glyph, DsTheme.TEXT_3);
		}
	}

	/**
	 * A sign from the kit's icon set, whole-pixel crisp from its atlases at GUI scales 1 to 4; above that (4K's automatic GUI
	 * scale is 9) the atlases would draw it at under half its square, so its drawn outline ({@code shape}) fills the square instead.
	 */
	private static void sign(Canvas c, DsIcon icon, Icon shape, int x, int y, int size, int argb) {
		if (c.unitScale() <= 4.5F) {
			DsIcons.drawPx(c, icon, x, y, size, argb);
		} else {
			c.icon(shape, x, y, size, argb);
		}
	}

	/** {@code uuid}'s face on a recessed tile, or {@code name}'s initial on the accent when there is no player to show. */
	private void face(Canvas c, @Nullable String uuid, String name, int x, int y, int size) {
		if (uuid != null && !uuid.isBlank()) {
			c.roundRect(x, y, size, size, Math.max(1, size / 6), DsTheme.WELL);
			Faces.of(c.frame(), uuid, x, y, size);
			return;
		}
		c.roundRect(x, y, size, size, Math.max(1, size / 6), DsTheme.ACCENT);
		if (initial == null) {
			initial = new TextLine(DsType.STRONG, name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(java.util.Locale.ROOT));
		}
		c.text(initial, x + (size - c.width(initial)) / 2, c.baselineFor(initial, y + size / 2), DsTheme.ACCENT_INK);
	}
}
