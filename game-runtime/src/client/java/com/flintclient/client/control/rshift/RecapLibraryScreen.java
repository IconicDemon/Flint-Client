package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.control.feature.clips.ClipInfo;
import com.flintclient.client.control.feature.clips.ClipService;
import com.flintclient.client.control.model.mods.ClipMods.Recap;
import com.flintclient.client.control.recap.Recaps;
import com.flintclient.client.control.rshift.MenuStyle.Label;
import com.flintclient.client.control.rshift.MenuStyle.Type;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Icon;
import com.flintclient.client.render.Palette;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ScrollView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Recap's library, a window of its own over the Right Shift menu (its top-right Recap button opens it): every saved clip as a
 * card (its picture, length, when, size and what it was recorded at), newest first. A card opens the clip in Recap's player; its
 * bin deletes it after a second press. The header says whether the save key works now (and why not) and opens the export folder.
 * The list is read off the game's thread and read again when the engine saves, renames or deletes a clip. Same window on every
 * Minecraft line.
 */
public final class RecapLibraryScreen extends WindowScreen {
	private final Page page;

	public RecapLibraryScreen(@Nullable Object parent) {
		super("Recap", parent, 1320, 820);
		this.page = new Page(this);
	}

	@Override
	protected Node content() {
		return page;
	}

	@Override
	protected void step() {
		page.step();
	}

	@Override
	protected void hidden() {
		super.hidden();
		page.stopListening();
	}

	/** Opens {@code clip} in the player; Back there comes back here. */
	void play(ClipInfo clip) {
		hostShow(new RecapPlayerScreen(this, clip));
	}

	// ---------- the page ----------

	private static final class Page extends Node {
		private static final float PAD = 32;
		private static final float HEADER = 72;
		private final RecapLibraryScreen screen;
		private final Label title = new Label(Type.PAGE_TITLE, "Recap");
		private final Label status = new Label(Type.ROW_NOTE, "");
		private final Label count = new Label(Type.PILL_NOTE, "");
		private final Label empty = new Label(Type.EMPTY, "No clips yet");
		private final Label emptyNote = new Label(Type.EMPTY_NOTE, "");
		private final PageControls.TextButton folder;
		private final Grid grid;
		private final ScrollView scroll;
		private List<ClipInfo> clips = List.of();
		private boolean loaded;
		private volatile boolean stale = true;
		private boolean loading;
		private @Nullable Runnable unlisten;
		private long nextStatus;
		private boolean recordingDot;

		Page(RecapLibraryScreen screen) {
			this.screen = screen;
			folder = add(new PageControls.TextButton("Export folder", Glyph.FOLDER, PageControls.Look.PLAIN, () -> Recaps.reveal(Recaps.exportFolder())));
			folder.tooltip("Opens the folder Export writes to");
			grid = new Grid(this);
			scroll = add(new ScrollView(grid));
			ClipService engine = Recaps.engine();
			if (engine != null) {
				try {
					unlisten = engine.addListener(e -> {
						if (e.kind() != ClipService.Event.Kind.STATUS) {
							stale = true;
						}
					});
				} catch (RuntimeException | LinkageError e) {
					unlisten = null;
				}
			}
			refreshStatus();
		}

		void stopListening() {
			Runnable r = unlisten;
			unlisten = null;
			if (r != null) {
				r.run();
			}
		}

		void step() {
			long now = Clock.millis();
			if (now >= nextStatus) {
				nextStatus = now + 500;
				refreshStatus();
			}
			if (stale && !loading) {
				stale = false;
				loading = true;
				Recaps.list().whenComplete((list, error) -> {
					// Taken up on the game's thread by the next step.
					pending = error != null ? List.of() : list;
				});
			}
			List<ClipInfo> arrived = pending;
			if (arrived != null) {
				pending = null;
				loading = false;
				loaded = true;
				clips = arrived;
				grid.set(clips);
				long bytes = 0;
				for (ClipInfo c : clips) {
					bytes += c.sizeBytes();
				}
				count.set(clips.isEmpty() ? "" : clips.size() + (clips.size() == 1 ? " clip · " : " clips · ") + Recaps.size(bytes));
				invalidate();
			}
		}

		private volatile @Nullable List<ClipInfo> pending;

		private void refreshStatus() {
			String why = Recaps.recordingNote();
			String key = KeyNames.display(Recaps.settings().text(Recap.SAVE_KEY));
			int seconds = Recaps.settings().integer(Recap.LENGTH);
			recordingDot = why == null;
			status.set(why == null ? "Recording · " + key + " keeps the last " + seconds + " s" : why);
			emptyNote.set(why == null ? "Press " + key + " in game to keep the last " + seconds + " seconds." : "Clips you save with "
				+ key + " show here. " + why + ".");
		}

		void deleted(ClipInfo clip) {
			RecapThumbs.forget(clip);
			List<ClipInfo> next = new ArrayList<>(clips);
			next.remove(clip);
			pending = next;
			Recaps.delete(clip).whenComplete((v, e) -> stale = true);
		}

		@Override
		protected void layout() {
			float left = x + d(PAD);
			float right = x + w - d(PAD);
			float fw = folder.prefWidth();
			float bh = d(48);
			folder.setBounds(right - fw, y + d(PAD) + (d(HEADER) - bh) / 2, fw, bh);
			float top = y + d(PAD) + d(HEADER) + d(16);
			scroll.setBounds(left, top, right - left, y + h - d(PAD) / 2 - top);
			scroll.setVisible(!clips.isEmpty());
		}

		@Override
		protected void paint(Canvas c) {
			float left = x + d(PAD);
			float cy = y + d(PAD) + d(HEADER) / 2;
			// Recap's mark in an accent tile, the title and the recorder's state under it.
			float tile = d(56);
			MenuStyle.box(c, left, cy - tile / 2, tile, tile, MenuStyle.radius(), Palette.withAlpha(MenuStyle.ACCENT, 0.14F));
			MenuStyle.icon(c, Icon.RECAP, left + tile / 2, cy, d(30), MenuStyle.ACCENT);
			float tx = left + tile + d(20);
			float room = folder.x() - d(24) - tx;
			MenuStyle.fitted(c, title, tx, cy - d(13), MenuStyle.TEXT, room);
			float sx = tx;
			if (recordingDot) {
				float dot = d(8);
				float blink = 0.775F + 0.225F * (float) Math.cos((Clock.millis() % 1600L) / 1600.0 * 2 * Math.PI);
				MenuStyle.box(c, sx, cy + d(15) - dot / 2, dot, dot, dot / 2, Palette.withAlpha(MenuStyle.RED, blink));
				sx += dot + d(10);
			}
			MenuStyle.fitted(c, status, sx, cy + d(15), MenuStyle.NEUTRAL, room - (sx - tx));
			if (!count.text().isEmpty()) {
				float cw = count.width(c);
				MenuStyle.text(c, count, folder.x() - d(24) - Math.min(cw, room / 2), cy - d(13), MenuStyle.LABEL);
			}
			// The rule under the header.
			int ry = c.px(y + d(PAD) + d(HEADER) + d(4));
			c.fill(c.px(left), ry, c.px(x + w - d(PAD)), ry + Math.max(1, c.px(d(1))), MenuStyle.HEADER_RULE);
			if (loaded && clips.isEmpty()) {
				float mid = y + d(PAD) + d(HEADER) + (h - d(PAD) - d(HEADER)) / 2;
				MenuStyle.icon(c, Icon.RECAP, x + w / 2, mid - d(64), d(72), Palette.withAlpha(MenuStyle.TEXT, 0.18F));
				MenuStyle.centered(c, empty, x + w / 2, mid + d(8), MenuStyle.TEXT, w - 2 * d(PAD));
				MenuStyle.centered(c, emptyNote, x + w / 2, mid + d(40), MenuStyle.NEUTRAL, w - 2 * d(PAD));
			}
		}
	}

	// ---------- the grid ----------

	private static final class Grid extends Node {
		private static final float MIN_CARD = 280;
		private static final float GAP = 20;
		private static final float TEXT = 74;
		private final Page page;

		Grid(Page page) {
			this.page = page;
		}

		void set(List<ClipInfo> clips) {
			clearChildren();
			for (ClipInfo clip : clips) {
				add(new Card(page, clip));
			}
			invalidate();
		}

		private int columns(float width) {
			return Math.max(1, (int) ((width + d(GAP)) / (d(MIN_CARD) + d(GAP))));
		}

		private float cardW(float width) {
			int cols = columns(width);
			return (width - d(GAP) * (cols - 1)) / cols;
		}

		private float cardH(float width) {
			return cardW(width) * 9 / 16 + d(TEXT);
		}

		@Override
		public float prefHeight(float width) {
			int n = childCount();
			if (n == 0) {
				return 0;
			}
			int rows = (n + columns(width) - 1) / columns(width);
			return rows * cardH(width) + (rows - 1) * d(GAP) + d(8);
		}

		@Override
		protected void layout() {
			int cols = columns(w);
			float cw = cardW(w);
			float ch = cardH(w);
			for (int i = 0; i < childCount(); i++) {
				int col = i % cols;
				int row = i / cols;
				child(i).setBounds(x + col * (cw + d(GAP)), y + row * (ch + d(GAP)), cw, ch);
			}
		}
	}

	/** One clip: its picture (length at its corner, a play mark under the pointer, the bin), its name, when and its size. */
	private static final class Card extends Pressable {
		private final Page page;
		private final ClipInfo clip;
		private final Label name;
		private final Label meta;
		private final Label length;
		private final Label pov = new Label(Type.BADGE, "POV");
		private final Bin bin;

		Card(Page page, ClipInfo clip) {
			super(() -> page.screen.play(clip));
			this.page = page;
			this.clip = clip;
			this.name = new Label(Type.SENTENCE, Recaps.title(clip));
			String when = clip.title().isBlank() ? "" : Recaps.date(clip.createdEpochMs()) + " · ";
			this.meta = new Label(Type.ROW_NOTE, when + clip.height() + "p" + " · " + clip.fps() + " FPS · " + Recaps.size(clip.sizeBytes())
				+ (clip.server().isEmpty() || clip.server().equals("singleplayer") ? "" : " · " + clip.server()));
			this.length = new Label(Type.BADGE, Recaps.time(clip.durationMs()));
			this.bin = add(new Bin(this));
			name("Play " + Recaps.title(clip) + ", " + Recaps.time(clip.durationMs()));
		}

		@Override
		protected void layout() {
			float s = d(36);
			bin.setBounds(x + w - d(10) - s, y + d(10), s, s);
		}

		@Override
		protected void paint(Canvas c) {
			float rad = MenuStyle.radius();
			int fill = Palette.lerp(MenuStyle.CARD, MenuStyle.CARD_HOVER, hover);
			int x0 = c.px(x);
			int y0 = c.px(y);
			int pw = c.px(x + w) - x0;
			int ph = c.px(y + h) - y0;
			int rp = c.px(rad);
			c.roundRect(x0, y0, pw, ph, rp, fill);
			c.ring(x0, y0, pw, ph, rp, Math.max(1, c.px(d(1))), Palette.lerp(MenuStyle.CARD_EDGE, Palette.withAlpha(MenuStyle.ACCENT, 0.7F), hover));
			// The picture, 16:9, inset; covered by the thumbnail (cropped to fit), else a quiet tile with Recap's mark.
			float inset = d(6);
			int tx = c.px(x + inset);
			int ty = c.px(y + inset);
			int tw = c.px(x + w - inset) - tx;
			int th = Math.round(tw * 9 / 16F);
			int tr = Math.max(1, rp - c.px(inset) / 2);
			RecapThumbs.Thumb thumb = RecapThumbs.of(clip);
			if (thumb != null) {
				cover(c, thumb, tx, ty, tw, th);
			} else {
				c.fill(tx, ty, tx + tw, ty + th, 0xFF15161A);
				MenuStyle.icon(c, Icon.RECAP, (tx + tw / 2F) / c.scale(), (ty + th / 2F) / c.scale(), d(34), Palette.withAlpha(MenuStyle.TEXT, 0.2F));
			}
			if (hover > 0.01F) {
				// Under the pointer: the picture dims a little and a play mark rises in its middle.
				c.fill(tx, ty, tx + tw, ty + th, Palette.withAlpha(0xFF000000, 0.32F * hover));
				float pcx = (tx + tw / 2F) / c.scale();
				float pcy = (ty + th / 2F) / c.scale();
				float disc = d(56);
				MenuStyle.box(c, pcx - disc / 2, pcy - disc / 2, disc, disc, disc / 2, Palette.withAlpha(MenuStyle.ACCENT, 0.92F * hover));
				Glyph.PLAY.draw(c, pcx + d(2), pcy, d(20), Palette.withAlpha(0xFFFFFFFF, hover));
			}
			c.roundCorners(tx, ty, tw, th, tr, fill);
			// The length at the picture's bottom right, POV at its bottom left when the clip has POV data.
			float bx = (tx + tw) / (float) c.scale() - d(10);
			float by = (ty + th) / (float) c.scale() - d(10);
			float lw = length.width(c) + d(14);
			float lh = d(22);
			MenuStyle.box(c, bx - lw, by - lh, lw, lh, d(6), 0xCC000000);
			MenuStyle.centered(c, length, bx - lw / 2, by - lh / 2, 0xFFFFFFFF, lw);
			if (clip.povSidecar() != null) {
				float pwv = pov.width(c) + d(14);
				float px = tx / (float) c.scale() + d(10);
				MenuStyle.box(c, px, by - lh, pwv, lh, d(6), Palette.withAlpha(MenuStyle.ACCENT, 0.9F));
				MenuStyle.centered(c, pov, px + pwv / 2, by - lh / 2, 0xFFFFFFFF, pwv);
			}
			// The name and the details under the picture.
			float textTop = (ty + th) / (float) c.scale() + d(10);
			float room = w - 2 * d(14);
			MenuStyle.fitted(c, name, x + d(14), textTop + d(14), MenuStyle.TEXT, room);
			MenuStyle.fitted(c, meta, x + d(14), textTop + d(40), MenuStyle.NEUTRAL, room);
			MenuStyle.focusRing(c, x, y, w, h, rad, focus);
		}

		/** The thumbnail covering the box (cropped to its shape, as CSS's cover). */
		private static void cover(Canvas c, RecapThumbs.Thumb t, int x, int y, int w, int h) {
			float box = w / (float) h;
			float pic = t.width() / (float) t.height();
			int sw = t.width();
			int sh = t.height();
			int u = 0;
			int v = 0;
			if (pic > box) {
				sw = Math.round(t.height() * box);
				u = (t.width() - sw) / 2;
			} else if (pic < box) {
				sh = Math.round(t.width() / box);
				v = (t.height() - sh) / 2;
			}
			c.textureRegion(t.texture(), x, y, w, h, u, v, sw, sh, t.width(), t.height(), 0xFFFFFFFF);
		}

		float hoverAmount() {
			return hover;
		}
	}

	/** The card's bin: shown with the pointer on the card; the first press asks (it turns red), the second deletes. */
	private static final class Bin extends Pressable {
		private final Card card;
		private long armedAt = -1;

		Bin(Card card) {
			super(null);
			this.card = card;
			setAction(this::pressed);
			name("Delete clip");
			tooltip("Delete");
		}

		private boolean armed() {
			return armedAt >= 0 && Clock.millis() - armedAt < 3000;
		}

		private void pressed() {
			if (armed()) {
				armedAt = -1;
				card.page.deleted(card.clip);
			} else {
				armedAt = Clock.millis();
				tooltip("Press again to delete");
			}
		}

		@Override
		public String narration() {
			return armed() ? "Press again to delete " + card.clip.id() : accessibleName() + ", button";
		}

		@Override
		protected void paint(Canvas c) {
			float shown = Math.max(card.hoverAmount(), Math.max(hover, focus));
			boolean armed = armed();
			if (!armed && shown < 0.01F) {
				return;
			}
			float k = armed ? 1 : shown;
			int fill = armed ? MenuStyle.RED : Palette.lerp(0xB3000000, 0xE6000000, hover);
			MenuStyle.box(c, x, y, w, h, w / 2, Palette.withAlpha(fill, k * ((fill >>> 24) / 255F)));
			Glyph.TRASH.draw(c, x + w / 2, y + h / 2, d(16), Palette.withAlpha(0xFFFFFFFF, k));
		}
	}

	static String lower(String s) {
		return s.toLowerCase(Locale.ROOT);
	}
}
