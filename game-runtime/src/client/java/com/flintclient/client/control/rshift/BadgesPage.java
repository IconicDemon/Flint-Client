package com.flintclient.client.control.rshift;

import com.flintclient.client.control.feature.FlintPlayers;
import com.flintclient.client.platform.Faces;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.PixelFace;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Cosmetics → Badges, 1.0.9 v2 (design badges-v2, owner 12-20): the mark before the player's name, picked from the badges the
 * account has. Badges aren't Store items, so only owned ones show. One choice: a click on a card wears that badge (its radio
 * fills); other Flint players see the pick within a minute.
 * <ul>
 * <li>The studio: the Store's stage ({@link Studio}), the account's own player from the front (live) at about three fifths of
 * the stage's height, and above its head, with a clear gap, the nametag other players see: the badge's mark, then the name, in
 * Minecraft's font.</li>
 * <li>The list: "Your badges · N", then the cards three to a row where they fit (two, then one, on narrower windows): the mark
 * at a whole multiple of its 10 × 16 pixels ({@link BadgeArt}), the name, who has it (two lines where one is too short, never
 * cut), "Equipped" on the worn one, and the radio.</li>
 * <li>Under the cards: where badges come from, or why a pick failed.</li>
 * </ul>
 * In the wardrobe ({@code framed} false) the page draws only into the two boxes {@link #place} gives it, the studio where the
 * other Cosmetics tabs have their stage card and the list in the column under the tabs; the rest is the wardrobe's. Framed,
 * it draws its own panel with "Badges", a line and a close button, centred in its bounds. Units as the kit's.
 */
final class BadgesPage extends Node {
	/** What the wardrobe does for the page: equips through the Flint app, says whether a pick is on its way, and closes. */
	interface Host {
		void wear(FlintPlayers.Tag tag);

		boolean sending();

		@Nullable String error();

		void close();
	}

	// ---------- sizes (units) ----------
	private static final float PANEL_W = 760;
	private static final float PANEL_H = 370;
	private static final float EDGE = 16;
	private static final float PAD = 20;
	private static final float TOP_FRAMED = 63.5F;
	private static final float STUDIO_W = 220;
	private static final float STUDIO_BOTTOM = 36.5F;
	private static final float COLUMN_GAP = 20;
	private static final float HEAD_H = 24;
	private static final float CARD_H = 58;
	private static final float CARD_GAP = 8;
	/** A card's least width: three to a row only where each is at least this wide. */
	private static final float CARD_MIN_W = 170;
	private static final float WELL = 36;
	private static final float RADIO = 10;
	private static final float FOOT_H = 24;
	/** The player's height asked for, over the stage's (drawn about 0.61 of it), and where its feet stand. */
	private static final float PLAYER = 0.57F;
	private static final float FEET = 0.86F;
	/** How much taller the live player is drawn than the height asked for (26.4 and 1.8.9 alike, a little margin). */
	private static final float DRAWN_OVER = 1.03F;

	private final Host host;
	private final boolean framed;
	private final TextLine title = DsType.line(DsType.HEADLINE, "Badges");
	private final TextLine subtitle = DsType.line(DsType.BODY, "The mark before your name. Other Flint players see it within a minute.");
	private final TextLine yours = DsType.line(DsType.TITLE, "Your badges");
	private final TextLine only = DsType.line(DsType.BODY, "Only badges you've earned are shown.");
	private final TextLine caption = DsType.line(DsType.BODY, "How other players see you");
	private final TextLine info = DsType.line(DsType.BODY, "Badges come from Flint, not the Store.");
	private final TextLine sendingLine = DsType.line(DsType.BODY, "Equipping…");
	private final TextLine errorLine = DsType.line(DsType.BODY, "");
	private final @Nullable DsIconButton close;
	private final List<Card> cards = new ArrayList<>();
	private List<FlintPlayers.Tag> shownOwned = List.of();
	private FlintPlayers.@Nullable Tag shownWorn;
	private FlintPlayers.Tag selected;
	private boolean shownSending;
	private @Nullable String shownError;
	// The nametag: Minecraft's font at a whole pixel scale, remade when the scale or the name changes.
	private @Nullable TextLine nametag;
	private int nametagScale;
	private String nametagName = "";
	// ---------- the boxes the wardrobe gives (units; NaN: not placed, split the bounds) ----------
	private float placedStudioX = Float.NaN;
	private float placedStudioY;
	private float placedStudioW;
	private float placedStudioH;
	private float placedListX;
	private float placedListY;
	private float placedListW;
	private float placedListH;
	// ---------- layout ----------
	private float panelX;
	private float panelY;
	private float panelW;
	private float panelH;
	private float studioX;
	private float studioY;
	private float studioW;
	private float studioH;
	/** Room under the studio for its caption (framed: the design's line under the stage; in the wardrobe, inside the stage). */
	private boolean captionBelow;
	private float colX;
	private float colY;
	private float colW;
	private float colH;
	private float headCY;
	private float gridTop;
	private float footCY;

	BadgesPage(Host host, boolean framed) {
		this.host = host;
		this.framed = framed;
		this.selected = FlintPlayers.worn();
		close = framed ? add(new DsIconButton(DsIcon.X, "Close", host::close)) : null;
		refresh();
	}

	/**
	 * The wardrobe's two boxes (units, inside this page's bounds): the studio, where the other Cosmetics tabs have their stage
	 * card, and the list column under the tabs. Called after {@code setBounds} at every layout.
	 */
	void place(float studioX, float studioY, float studioW, float studioH, float listX, float listY, float listW, float listH) {
		placedStudioX = studioX;
		placedStudioY = studioY;
		placedStudioW = studioW;
		placedStudioH = studioH;
		placedListX = listX;
		placedListY = listY;
		placedListW = listW;
		placedListH = listH;
		layoutBoxes();
	}

	/** A click on a card: that badge shows on the player and is worn (one choice, no separate Equip). */
	private void pick(FlintPlayers.Tag tag) {
		selected = tag;
		if (tag != FlintPlayers.worn() && !host.sending()) {
			host.wear(tag);
		}
		refresh();
	}

	// ---------- state ----------

	/** Whether what the page shows is out of date: the owned badges, the worn one, a pick on its way or its error. */
	private boolean stale() {
		return !FlintPlayers.owned().equals(shownOwned) || FlintPlayers.worn() != shownWorn || host.sending() != shownSending
			|| !Objects.equals(host.error(), shownError);
	}

	/** Remakes the cards when the owned badges change, and the words for the pick. */
	private void refresh() {
		List<FlintPlayers.Tag> owned = FlintPlayers.owned();
		FlintPlayers.Tag worn = FlintPlayers.worn();
		if (!owned.equals(shownOwned)) {
			shownOwned = List.copyOf(owned);
			for (Card card : cards) {
				remove(card);
			}
			cards.clear();
			for (FlintPlayers.Tag tag : shownOwned) {
				cards.add(add(new Card(tag)));
			}
			if (!shownOwned.contains(selected)) {
				selected = shownOwned.contains(worn) ? worn : shownOwned.isEmpty() ? FlintPlayers.Tag.DEFAULT : shownOwned.get(0);
			}
			yours.set("Your badges · " + shownOwned.size());
			invalidate();
		}
		boolean sending = host.sending();
		if (worn != shownWorn) {
			// A pick that went through (or one made elsewhere): the preview follows what is worn now.
			if (!sending) {
				selected = worn;
			}
			shownWorn = worn;
		}
		String error = host.error();
		if (error != null && !Objects.equals(error, shownError) && !sending) {
			// A pick that failed: the preview goes back to what is worn.
			selected = worn;
		}
		shownSending = sending;
		shownError = error;
		errorLine.set(error == null ? "" : error);
		invalidate();
	}

	// ---------- layout ----------

	@Override
	protected void layout() {
		layoutBoxes();
	}

	/** How many cards to a row in {@code width} units: three where each is at least {@link #CARD_MIN_W} wide, else two, else one. */
	static int columns(float width) {
		for (int n = 3; n > 1; n--) {
			if ((width - (n - 1) * CARD_GAP) / n >= CARD_MIN_W) {
				return n;
			}
		}
		return width >= 2 * 120 + CARD_GAP ? 2 : 1;
	}

	private void layoutBoxes() {
		if (framed) {
			panelW = Math.max(1, Math.min(PANEL_W, w - 2 * EDGE));
			panelH = Math.max(1, Math.min(PANEL_H, h - EDGE));
			panelX = x + (w - panelW) / 2;
			panelY = y + (h - panelH) / 2;
			// The studio narrows first, keeping the cards readable.
			studioW = Math.max(120, Math.min(STUDIO_W, (panelW - 2 * PAD) * 0.30F));
			studioX = panelX + PAD;
			studioY = panelY + TOP_FRAMED;
			studioH = Math.max(80, panelH - TOP_FRAMED - STUDIO_BOTTOM);
			captionBelow = true;
			colX = studioX + studioW + COLUMN_GAP;
			colY = studioY;
			colW = Math.max(1, panelX + panelW - PAD - colX);
			colH = panelY + panelH - colY - 12;
		} else if (!Float.isNaN(placedStudioX)) {
			studioX = placedStudioX;
			studioY = placedStudioY;
			studioW = placedStudioW;
			studioH = placedStudioH;
			captionBelow = false;
			colX = placedListX;
			colY = placedListY;
			colW = placedListW;
			colH = placedListH;
		} else {
			studioW = Math.max(120, Math.min(STUDIO_W, w * 0.30F));
			studioX = x;
			studioY = y;
			studioH = h;
			captionBelow = false;
			colX = x + studioW + COLUMN_GAP;
			colY = y;
			colW = Math.max(1, x + w - colX);
			colH = h;
		}
		headCY = colY + HEAD_H / 2 - 2;
		gridTop = colY + HEAD_H + Ds.S8;
		int cols = columns(colW);
		float cardW = (colW - (cols - 1) * CARD_GAP) / cols;
		int rows = Math.max(1, (cards.size() + cols - 1) / cols);
		// The cards keep their height while they fit; in a short window they give way (never under the words' two lines).
		float room = colY + colH - FOOT_H - Ds.S16 - gridTop;
		float cardH = Math.max(44, Math.min(CARD_H, (room - (rows - 1) * CARD_GAP) / rows));
		for (int i = 0; i < cards.size(); i++) {
			int col = i % cols;
			int row = i / cols;
			cards.get(i).setBounds(colX + col * (cardW + CARD_GAP), gridTop + row * (cardH + CARD_GAP), cardW, cardH);
		}
		// Where badges come from: right under the cards (no empty panel between).
		footCY = gridTop + rows * cardH + (rows - 1) * CARD_GAP + Ds.S16 + FOOT_H / 2;
		DsIconButton x0 = close;
		if (x0 != null) {
			float cs = x0.prefWidth();
			x0.setBounds(panelX + panelW - 15 - cs, panelY + 34 - cs / 2, cs, cs);
		}
	}

	// ---------- drawing ----------

	@Override
	protected void paint(Canvas c) {
		if (stale()) {
			refresh();
		}
		if (framed) {
			float r = 10;
			DsPaint.elevation(c, panelX, panelY, panelW, panelH, r, 3);
			DsPaint.surface(c, panelX, panelY, panelW, panelH, r, DsTheme.alpha(DsTheme.SURFACE_1, 0.97F), DsTheme.LINE);
			float tx = panelX + PAD;
			DsIconButton x0 = close;
			float room = (x0 != null ? x0.x() : panelX + panelW) - Ds.S16 - tx;
			DsPaint.text(c, title, tx, panelY + 28, room, DsTheme.TEXT);
			DsPaint.text(c, subtitle, tx, panelY + 41.5F, room, DsTheme.TEXT_2);
		}
		paintStudio(c);
		// The list's heading row: how many, and that only earned ones show (where it fits beside).
		float yw = DsPaint.width(c, yours);
		DsPaint.text(c, yours, colX, headCY, colW, DsTheme.TEXT);
		if (colW - yw - Ds.S24 >= DsPaint.width(c, only)) {
			DsPaint.textRight(c, only, colX + colW, headCY, colW - yw - Ds.S24, DsTheme.TEXT_3);
		}
		// Under the cards: where badges come from, a pick on its way, or why it failed.
		boolean failed = !errorLine.text().isEmpty();
		if (failed) {
			DsIcons.drawCentered(c, DsIcon.ALERT_CIRCLE, colX + 5, footCY, 8, DsTheme.DANGER);
			DsPaint.text(c, errorLine, colX + 15, footCY, Math.max(0, colW - 15), DsTheme.DANGER);
		} else {
			DsPaint.text(c, host.sending() ? sendingLine : info, colX, footCY, colW, DsTheme.TEXT_3);
		}
	}

	/**
	 * The studio card, as the other Cosmetics tabs' (the Store's stage, the contact shadow, the account's own player live from
	 * the front) and above the player's head, with a clear gap, the nametag other players see, in Minecraft's font.
	 */
	private void paintStudio(Canvas c) {
		float r = Ds.rCard();
		DsPaint.elevation(c, studioX, studioY, studioW, studioH, r, 1);
		int x0 = c.px(studioX);
		int y0 = c.px(studioY);
		int x1 = c.px(studioX + studioW);
		int y1 = c.px(studioY + studioH);
		int rp = c.px(r);
		int sw = x1 - x0;
		int sh = y1 - y0;
		if (sw <= 0 || sh <= 0) {
			return;
		}
		float cx = (x0 + x1) / 2.0F;
		// The player about three fifths of the stage tall, its feet 86 % down (the Cosmetics stage's box: MenuHost.previewPlayer
		// stands it 2.1 blocks in its box, its feet 0.95 blocks under the box's middle).
		float renderH = Math.min(sh * (captionBelow ? 0.52F : PLAYER), sw * 1.35F);
		float feetY = y0 + sh * (captionBelow ? 0.90F : FEET);
		int boxH = Math.max(8, Math.round(renderH / 0.905F));
		int boxW = Math.min(sw, Math.round(boxH * 0.8F));
		int boxX = Math.round(cx - boxW / 2.0F);
		int boxY = Math.round(feetY - boxH / 2.0F - boxH / 2.1F * 0.95F);
		Studio.stage(c, x0, y0, x1, y1, rp);
		Studio.contact(c, cx, feetY, renderH * 0.36F);
		boolean drawn;
		try {
			drawn = MenuHost.previewPlayer(c.frame(), AccountSkin.texture(), AccountSkin.slim(), null, boxX, boxY, boxW, boxH, MenuHost.storeYaw(20), 0);
		} catch (RuntimeException | LinkageError e) {
			drawn = false;
		}
		c.ring(x0, y0, sw, sh, rp, Math.max(1, DsPaint.hairline(c)), DsTheme.LINE);
		// The nametag floats above the head (the drawn head's top, with a clear gap), never on it.
		float headTop = drawn ? feetY - renderH * DRAWN_OVER : y0 + sh * 0.30F;
		float gap = Math.max(c.px(12), sh * 0.04F);
		paintNametag(c, Math.round(cx), Math.round(headTop - gap), y0 + c.px(8));
		if (captionBelow) {
			// S12 clear of the stage's edge (never touching it).
			DsPaint.textCentered(c, caption, studioX + studioW / 2, studioY + studioH + Ds.S12 + DsType.lineHeight(DsType.BODY) / 2,
				studioW + COLUMN_GAP, DsTheme.TEXT_3);
		} else {
			DsPaint.textCentered(c, caption, studioX + studioW / 2, studioY + studioH - Ds.S12 - DsType.lineHeight(DsType.BODY) / 2,
				studioW - Ds.S16, DsTheme.TEXT_3);
		}
	}

	/**
	 * The nametag as other players see it: the badge's mark and the name in Minecraft's font, on a nametag's dark plate (a
	 * little darker on a light theme, so the white name stays readable), its bottom at {@code bottom}, its top at least at
	 * {@code minTop} (window pixels).
	 */
	private void paintNametag(Canvas c, int cx, int bottom, int minTop) {
		int s = Math.max(1, Math.round(c.unitScale() * 1.5F));
		String name = Faces.ownName();
		TextLine tag = nametag;
		if (tag == null || s != nametagScale || !name.equals(nametagName)) {
			tag = new TextLine(PixelFace.fixed(s), name);
			nametag = tag;
			nametagScale = s;
			nametagName = name;
		}
		int markScale = Math.max(1, s * 2 / 3);
		int markW = BadgeArt.W * markScale;
		int markH = BadgeArt.H * markScale;
		int gap = s * 2;
		int textW = c.width(tag);
		int lineH = 9 * s;
		int padX = s * 2;
		int padY = s;
		int w = padX + markW + gap + textW + padX;
		int h = Math.max(markH, lineH) + 2 * padY;
		int left = cx - w / 2;
		int top = Math.max(minTop, bottom - h);
		int cy = top + h / 2;
		c.fill(left, top, left + w, top + h, DsTheme.light() ? 0x99000000 : 0x55000000);
		BadgeArt.paintAsIs(c, selected, left + padX, cy - markH / 2, markScale);
		c.text(tag, left + padX + markW + gap, c.baselineFor(tag, cy), 0xFFFFFFFF);
	}

	// ---------- a badge's card ----------

	/** One owned badge: its mark on the plain card, name, who has it (one or two lines), "Equipped" on the worn one, the radio. */
	private final class Card extends Pressable {
		private final FlintPlayers.Tag tag;
		private final TextLine name;
		private final String whoText;
		private final TextLine who;
		private final TextLine who2 = DsType.line(DsType.BODY, "");
		private final TextLine equipped = DsType.line(DsType.BODY, "Equipped");
		/** The width the description was split for (units; -1: not yet). */
		private float splitFor = -1;

		Card(FlintPlayers.Tag tag) {
			super(null);
			this.tag = tag;
			this.name = DsType.line(DsType.TITLE, BadgeArt.name(tag));
			this.whoText = BadgeArt.description(tag);
			this.who = DsType.line(DsType.BODY, whoText);
			setAction(() -> pick(tag));
			name(BadgeArt.name(tag) + " badge");
		}

		@Override
		public String narration() {
			return BadgeArt.name(tag) + ", " + whoText + (tag == FlintPlayers.worn() ? ", equipped" : "")
				+ (tag == selected ? ", selected" : "") + ", radio button";
		}

		/** The description on one line where it fits {@code room}, else broken at the last space that fits (two lines). */
		private void split(Canvas c, float room) {
			if (room == splitFor) {
				return;
			}
			splitFor = room;
			who.set(whoText);
			who2.set("");
			if (!DsPaint.overflows(c, who, room)) {
				return;
			}
			int best = -1;
			for (int i = whoText.indexOf(' '); i > 0; i = whoText.indexOf(' ', i + 1)) {
				who.set(whoText.substring(0, i));
				if (DsPaint.overflows(c, who, room)) {
					break;
				}
				best = i;
			}
			if (best > 0) {
				who.set(whoText.substring(0, best));
				who2.set(whoText.substring(best + 1));
			} else {
				who.set(whoText);
			}
		}

		@Override
		protected void paint(Canvas c) {
			boolean on = tag == selected;
			float r = 7;
			int fill = DsTheme.over(DsTheme.SURFACE_2, DsTheme.alpha(DsTheme.FG, 0.055F * hover));
			DsPaint.surface(c, x, y, w, h, r, fill, 0);
			int x0 = c.px(x);
			int y0 = c.px(y);
			int pw = c.px(x + w) - x0;
			int ph = c.px(y + h) - y0;
			int rp = Math.min(c.px(r), Math.min(pw, ph) / 2);
			// One selected state: the radio (the card keeps its plain line).
			c.ring(x0, y0, pw, ph, rp, Math.max(1, DsPaint.hairline(c)), on ? DsTheme.LINE_STRONG : DsTheme.LINE);
			float wellSize = Math.min(WELL, h - 16);
			BadgeArt.mark(c, tag, x + 10, y + (h - wellSize) / 2, wellSize);
			float tx = x + 10 + wellSize + 10;
			float radioCX = x + w - 16;
			float right = radioCX - RADIO / 2 - Ds.S12;
			if (tag == FlintPlayers.worn()) {
				// The worn one: "Equipped" in quiet words before the radio.
				float ew = DsPaint.width(c, equipped);
				DsPaint.text(c, equipped, right - ew, y + h / 2, ew + 1, DsTheme.TEXT_3);
				right -= ew + Ds.S8;
			}
			float room = Math.max(0, right - tx);
			split(c, room);
			boolean two = !who2.text().isEmpty();
			float nameH = DsType.lineHeight(DsType.TITLE);
			float bodyH = DsType.lineHeight(DsType.BODY);
			float block = nameH + 2 + bodyH * (two ? 2 : 1);
			float top = y + (h - block) / 2;
			DsPaint.text(c, name, tx, top + nameH / 2, room, DsTheme.TEXT);
			DsPaint.text(c, who, tx, top + nameH + 2 + bodyH / 2, room, DsTheme.TEXT_2);
			if (two) {
				DsPaint.text(c, who2, tx, top + nameH + 2 + bodyH * 1.5F, room, DsTheme.TEXT_2);
			}
			// The radio.
			int rcx = c.px(radioCX);
			int rcy = c.px(y + h / 2);
			int d = c.px(RADIO);
			int b = Math.max(1, Math.round(c.unitScale() * 0.75F));
			c.ring(rcx - d / 2, rcy - d / 2, d, d, d / 2, b, on ? DsTheme.ACCENT : DsTheme.LINE_STRONG);
			if (on) {
				int dot = c.px(RADIO * 0.5F);
				c.roundRect(rcx - dot / 2, rcy - dot / 2, dot, dot, dot / 2, DsTheme.ACCENT);
			}
			DsPaint.focusRing(c, x, y, w, h, r, focus);
		}
	}
}
