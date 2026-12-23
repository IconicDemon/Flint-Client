package com.flintclient.client.ui.screen;

import com.flintclient.client.module.news.WhatsNew;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Column;
import com.flintclient.client.ui.kit.Flow;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Wrap;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsBadge;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsCard;
import com.flintclient.client.ui.kit.ds.DsEmptyState;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsInk;
import com.flintclient.client.ui.kit.ds.DsLabel;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsTabs;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * What's new (direction A, 57): one panel over the menu. On the left the releases, newest first (the four latest, then
 * "Older versions" for the rest); on the right the chosen release: "Flint 1.0.9 · December 20, 2026 · installed", its title and
 * summary beside its cover (the owner's art, bundled at {@link WhatsNew#coverPath}; a release without one lays out without it),
 * up to four highlights, then its points grouped as New, Improved and Fixed with their counts, and its full notes where the
 * bundled file has them. Everything wraps (long translations included) and scrolls. Esc or the close button goes back to the
 * screen that opened it.
 */
public final class WhatsNewScreen extends DsScreen {
	/** The bundled covers' size (the launcher's 480 × 270 copies of the owner's 1920 × 1080 art). */
	private static final int COVER_W = 480;
	private static final int COVER_H = 270;
	/** Releases listed before "Older versions". */
	private static final int RECENT = 4;
	/** The panel's largest size (units): direction A's 760 × 440 at GUI 2 on 1080p. */
	private static final float PANEL_W = 760;
	private static final float PANEL_H = 440;
	private static final DateTimeFormatter LONG_DATE = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH);
	private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);

	private final @Nullable Object parent;
	private final List<WhatsNew.Note> notes;
	private final Map<String, Texture> covers = new HashMap<>();
	private int selected;
	private boolean expanded;

	private final Panel panel = new Panel();
	private final DsLabel heading = new DsLabel(DsType.TITLE, "What's new", DsInk.TEXT);
	private final Column nav = new Column(Ds.S8);
	private final DsScroll navScroll = new DsScroll(nav);
	private final DsLabel meta = new DsLabel(DsType.BODY, "", DsInk.TEXT_3);
	private final DsIconButton close = new DsIconButton(DsIcon.X, "Close (Esc)", this::closeRequested).kind(DsButton.Kind.GHOST).size(DsButton.Size.MD);
	private final Body body = new Body();
	private final DsScroll bodyScroll = new DsScroll(body);

	/**
	 * Opens on {@code note} (the title's card passes {@code WhatsNew.current()}); {@code parent} is the screen to go back to (an
	 * engine screen object: the title screen), or null for the game.
	 */
	public WhatsNewScreen(@Nullable Object parent, WhatsNew.@Nullable Note note) {
		super("What's new", 480, 280);
		this.parent = parent;
		// Opened: this version's notes are seen (the dots on Utilities and its What's new row go).
		com.flintclient.client.module.news.WhatsNewSeen.markSeen();
		List<WhatsNew.Note> all = new ArrayList<>(WhatsNew.all());
		int at = -1;
		if (note != null) {
			for (int i = 0; i < all.size(); i++) {
				if (all.get(i).version().equals(note.version())) {
					at = i;
					break;
				}
			}
			if (at < 0) {
				all.add(0, note);
				at = 0;
			}
		}
		this.notes = List.copyOf(all);
		this.selected = Math.max(0, at);
		this.expanded = selected >= RECENT;
	}

	@Override
	protected void build(Node root) {
		root.add(panel);
		root.add(heading);
		root.add(navScroll);
		root.add(meta);
		root.add(close);
		root.add(bodyScroll);
		meta.truncate(true);
		rebuildNav();
		show(selected, false);
	}

	@Override
	protected void layoutContent(float width, float height) {
		float pw = Math.min(PANEL_W, width - 2 * Ds.S32);
		float ph = Math.min(PANEL_H, height - 2 * Ds.S24);
		float px = (float) Math.floor((width - pw) / 2);
		float py = (float) Math.floor((height - ph) / 2);
		float side = pw >= 560 ? 140 : 120;
		panel.side = side;
		panel.setBounds(px, py, pw, ph);

		// The releases.
		float lx = px + Ds.S16;
		float lw = side - 2 * Ds.S16;
		float top = py + Ds.S24;
		float headingH = heading.prefHeight(lw - Ds.S16);
		heading.setBounds(lx + Ds.S16, top, lw - Ds.S16, headingH);
		float navY = top + headingH + Ds.S16;
		navScroll.setBounds(lx, navY, lw, py + ph - Ds.S16 - navY);

		// The chosen release.
		float cx = px + side + Ds.S32;
		float cw = pw - side - 2 * Ds.S32;
		float rowH = Ds.H_MD;
		close.setBounds(cx + cw - rowH, top, rowH, rowH);
		// One close control (owner-eye audit 12-20): the X, its tooltip naming Esc; no key cap beside it.
		float capX = close.x();
		float metaW = Math.max(0, capX - Ds.S16 - cx);
		float metaH = meta.prefHeight(metaW);
		meta.setBounds(cx, top + (rowH - metaH) / 2, metaW, metaH);
		float bodyY = top + rowH + Ds.S8;
		bodyScroll.setBounds(cx, bodyY, cw, py + ph - Ds.S16 - bodyY);
	}

	/** Back to the screen that opened this (the title screen), after the close motion. */
	@Override
	protected void finishClose() {
		if (parent != null && hostIsShown()) {
			hostShow(parent);
			return;
		}
		super.finishClose();
	}

	// ---------- the releases ----------

	private void rebuildNav() {
		nav.clearChildren();
		if (notes.isEmpty()) {
			return;
		}
		int count = expanded ? notes.size() : Math.min(RECENT, notes.size());
		String[] labels = new String[count];
		for (int i = 0; i < count; i++) {
			WhatsNew.Note note = notes.get(i);
			String date = date(note.date(), SHORT_DATE);
			labels[i] = date.isEmpty() ? note.version() : note.version() + " · " + date;
		}
		DsTabs tabs = new DsTabs(labels, Math.min(selected, count - 1), index -> show(index, true)).style(DsTabs.Style.NAV);
		tabs.name("Versions");
		nav.add(tabs);
		if (!expanded && notes.size() > RECENT) {
			Flow row = new Flow(0, 0);
			row.add(new DsButton("Older versions", DsButton.Kind.GHOST, () -> {
				expanded = true;
				rebuildNav();
			}).icon(DsIcon.HISTORY).size(DsButton.Size.MD));
			nav.add(row);
		}
	}

	/** Shows release {@code index} on the right; {@code animate} plays the page change. */
	private void show(int index, boolean animate) {
		body.clearChildren();
		bodyScroll.scrollToTop();
		if (notes.isEmpty()) {
			meta.setText("");
			body.add(new DsEmptyState(DsIcon.FILE_TEXT, "No release notes in this build",
				"This copy of Flint doesn't carry its release notes. The full notes for every version are on flintclient.com.")
				.action("Back to the menu", this::closeRequested));
			return;
		}
		selected = Math.max(0, Math.min(notes.size() - 1, index));
		WhatsNew.Note note = notes.get(selected);
		String date = date(note.date(), LONG_DATE);
		StringBuilder line = new StringBuilder("Flint ").append(note.version());
		if (!date.isEmpty()) {
			line.append(" · ").append(date);
		}
		if (note.installed()) {
			line.append(" · installed");
		}
		meta.setText(line.toString());

		body.add(new Hero(note, cover(note.version())));
		if (!note.highlights().isEmpty()) {
			Grid highlights = new Grid(Ds.S16, 110);
			for (WhatsNew.Highlight highlight : note.highlights()) {
				highlights.add(highlightCard(highlight));
			}
			body.add(highlights);
		}
		Grid groups = new Grid(Ds.S32, 130);
		addGroup(groups, "New", note.added());
		addGroup(groups, "Improved", note.improved());
		addGroup(groups, "Fixed", note.fixed());
		if (groups.childCount() > 0) {
			body.add(groups);
		}
		if (!note.sections().isEmpty()) {
			Column full = new Column(Ds.S12);
			full.add(new DsLabel(DsType.STRONG, "Full notes", DsInk.TEXT).wrap(true));
			for (WhatsNew.Section section : note.sections()) {
				Column part = new Column(Ds.S8);
				if (!section.heading().isEmpty()) {
					part.add(new DsLabel(DsType.LABEL, section.heading(), DsInk.TEXT_2).wrap(true));
				}
				for (String point : section.points()) {
					part.add(new Bullet(point));
				}
				full.add(part);
			}
			body.add(full);
		}
		if (note.points().isEmpty() && note.highlights().isEmpty() && note.sections().isEmpty() && note.summary().isEmpty()) {
			body.add(new DsEmptyState(DsIcon.FILE_TEXT, "No notes for this version",
				"This release was published without notes. Pick another version on the left."));
		}
		if (animate) {
			body.swap.snap(0);
			body.swap.to(1, DsMotion.BASE);
		}
	}

	private @Nullable Texture cover(String version) {
		if (covers.containsKey(version)) {
			return covers.get(version);
		}
		Texture texture = Texture.bundled(WhatsNew.coverPath(version));
		covers.put(version, texture);
		return texture;
	}

	private static DsCard highlightCard(WhatsNew.Highlight highlight) {
		DsCard card = new DsCard().padding(Ds.S16).gap(Ds.S4);
		card.add(new IconWell(icon(highlight.icon())));
		card.add(new DsLabel(DsType.STRONG, highlight.title(), DsInk.TEXT).wrap(true));
		if (!highlight.line().isEmpty()) {
			card.add(new DsLabel(DsType.BODY, highlight.line(), DsInk.TEXT_3).wrap(true));
		}
		card.name(highlight.title());
		return card;
	}

	private static void addGroup(Grid groups, String name, List<String> points) {
		if (points.isEmpty()) {
			return;
		}
		Column group = new Column(Ds.S12);
		Flow head = new Flow(Ds.S8, 0);
		head.add(new DsBadge(name, DsBadge.Kind.NEUTRAL));
		head.add(new DsLabel(DsType.CAPTION, Integer.toString(points.size()), DsInk.TEXT_3));
		group.add(head);
		for (String point : points) {
			group.add(new Bullet(point));
		}
		groups.add(group);
	}

	private static DsIcon icon(String name) {
		try {
			return DsIcon.valueOf(name);
		} catch (IllegalArgumentException e) {
			return DsIcon.SPARKLES;
		}
	}

	/** {@code iso} ("2026-12-17") written out; the text as it is when it isn't a date, empty when there is none. */
	private static String date(String iso, DateTimeFormatter format) {
		if (iso == null || iso.isEmpty()) {
			return "";
		}
		try {
			return LocalDate.parse(iso).format(format);
		} catch (RuntimeException e) {
			return iso;
		}
	}

	// ---------- layout pieces (kit components arranged; no look of their own beyond the tokens) ----------

	/** The panel: surface 1 with its line and elevation, the releases' column divided from the notes. */
	private static final class Panel extends Node {
		float side;

		@Override
		protected void paint(Canvas c) {
			float r = Ds.rPanel();
			DsPaint.elevation(c, x, y, w, h, r, 3);
			DsPaint.surface(c, x, y, w, h, r, DsTheme.SURFACE_1, DsTheme.LINE);
			int x0 = c.px(x + side);
			c.fill(x0, c.px(y) + DsPaint.hairline(c), x0 + DsPaint.hairline(c), c.px(y + h) - DsPaint.hairline(c), DsTheme.LINE);
		}
	}

	/** The notes column; a version change fades and rises it in. */
	private static final class Body extends Column {
		final DsMotion.Tween swap = new DsMotion.Tween(1);

		Body() {
			super(Ds.S24);
		}

		@Override
		protected void paintChildren(Canvas c) {
			float t = swap.value();
			if (t >= 0.999F) {
				super.paintChildren(c);
				return;
			}
			float previous = c.opacity();
			c.setOpacity(previous * t);
			c.pushOffset(0, c.px(DsMotion.rise(t)));
			super.paintChildren(c);
			c.popOffset();
			c.setOpacity(previous);
		}
	}

	/** The release's title and summary, its cover beside them (above them when narrow). */
	private static final class Hero extends Node {
		private final Column text = new Column(Ds.S8);
		private final @Nullable Cover cover;

		Hero(WhatsNew.Note note, @Nullable Texture texture) {
			text.add(new DsLabel(DsType.HEADLINE, note.title().isEmpty() ? "Flint " + note.version() : note.title(), DsInk.TEXT).wrap(true));
			if (!note.summary().isEmpty()) {
				text.add(new DsLabel(DsType.BODY, note.summary(), DsInk.TEXT_2).wrap(true));
			}
			add(text);
			cover = texture == null ? null : add(new Cover(texture));
		}

		private boolean stacked(float width) {
			return cover != null && width < 340;
		}

		private float coverW(float width) {
			return stacked(width) ? width : (float) Math.floor(width * 0.4F);
		}

		private float textW(float width) {
			if (cover == null || stacked(width)) {
				return Math.min(width, 320);
			}
			return Math.min(320, width - coverW(width) - Ds.S48);
		}

		@Override
		public float prefHeight(float width) {
			float textH = text.prefHeight(textW(width));
			if (cover == null) {
				return textH;
			}
			float coverH = coverW(width) * COVER_H / COVER_W;
			return stacked(width) ? coverH + Ds.S16 + textH : Math.max(coverH, textH);
		}

		@Override
		protected void layout() {
			float tw = textW(w);
			float textH = text.prefHeight(tw);
			if (cover == null) {
				text.setBounds(x, y, tw, textH);
				return;
			}
			float cw = coverW(w);
			float ch = cw * COVER_H / COVER_W;
			if (stacked(w)) {
				cover.setBounds(x, y, cw, ch);
				text.setBounds(x, y + ch + Ds.S16, tw, textH);
			} else {
				cover.setBounds(x + w - cw, y, cw, ch);
				text.setBounds(x, y + Math.max(0, (ch - textH) / 2), tw, textH);
			}
		}
	}

	/** A release's cover, with the card radius and line. */
	private static final class Cover extends Node {
		private final Texture texture;

		Cover(Texture texture) {
			this.texture = texture;
		}

		@Override
		protected void paint(Canvas c) {
			int x0 = c.px(x);
			int y0 = c.px(y);
			int pw = c.px(x + w) - x0;
			int ph = c.px(y + h) - y0;
			c.texture(texture, x0, y0, pw, ph, COVER_W, COVER_H, 0xFFFFFFFF);
			c.roundCorners(x0, y0, pw, ph, c.px(Ds.rCard()), DsTheme.SURFACE_1);
			DsPaint.surface(c, x, y, w, h, Ds.rCard(), 0, DsTheme.LINE);
		}
	}

	/** A highlight's icon in its well. */
	private static final class IconWell extends Node {
		private static final float SIZE = Ds.H_MD;
		private final DsIcon icon;

		IconWell(DsIcon icon) {
			this.icon = icon;
		}

		@Override
		public float prefHeight(float width) {
			return SIZE + Ds.S8;
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.surface(c, x, y, SIZE, SIZE, Ds.rControl(), DsTheme.WELL, DsTheme.LINE);
			DsIcons.drawCentered(c, icon, x + SIZE / 2, y + SIZE / 2, Ds.ICON_SM, DsTheme.TEXT);
		}
	}

	/** One point: a dot and its wrapped text. */
	private static final class Bullet extends Node {
		private static final float INDENT = Ds.S12;
		private final Wrap text;

		Bullet(String point) {
			this.text = new Wrap(DsType.BODY, point);
			name(point);
		}

		@Override
		public float prefHeight(float width) {
			return text.height(measure(), Math.max(1, width - INDENT));
		}

		@Override
		protected void paint(Canvas c) {
			float dot = 2;
			float cy = y + text.lineHeight() / 2;
			DsPaint.surface(c, x + Ds.S4 - dot / 2, cy - dot / 2, dot, dot, Ds.PILL, DsTheme.TEXT_4, 0);
			text.paint(c, x + INDENT, y, w - INDENT, DsTheme.TEXT_2);
		}
	}

	/** Equal columns (as many as fit at {@code minColumn} units; four fall back to two), rows as tall as their tallest. */
	private static final class Grid extends Node {
		private final float gap;
		private final float minColumn;

		Grid(float gap, float minColumn) {
			this.gap = gap;
			this.minColumn = minColumn;
		}

		private int columns(float width) {
			int n = Math.max(1, childCount());
			while (n > 1 && (width - (n - 1) * gap) / n < minColumn) {
				n = n == 4 ? 2 : n - 1;
			}
			return n;
		}

		private float columnWidth(float width, int columns) {
			return (float) Math.floor((width - (columns - 1) * gap) / columns);
		}

		@Override
		public float prefHeight(float width) {
			int columns = columns(width);
			float cw = columnWidth(width, columns);
			float total = 0;
			for (int start = 0; start < childCount(); start += columns) {
				float rowH = 0;
				for (int i = start; i < Math.min(childCount(), start + columns); i++) {
					rowH = Math.max(rowH, child(i).prefHeight(cw));
				}
				total += (start > 0 ? gap : 0) + rowH;
			}
			return total;
		}

		@Override
		protected void layout() {
			int columns = columns(w);
			float cw = columnWidth(w, columns);
			float top = y;
			for (int start = 0; start < childCount(); start += columns) {
				int end = Math.min(childCount(), start + columns);
				float rowH = 0;
				for (int i = start; i < end; i++) {
					rowH = Math.max(rowH, child(i).prefHeight(cw));
				}
				for (int i = start; i < end; i++) {
					child(i).setBounds(x + (i - start) * (cw + gap), top, cw, rowH);
				}
				top += rowH + gap;
			}
		}
	}
}
