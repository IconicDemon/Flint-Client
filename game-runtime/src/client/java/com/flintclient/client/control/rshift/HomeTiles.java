package com.flintclient.client.control.rshift;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.CapeFrames;
import com.flintclient.client.control.feature.CosmeticKinds;
import com.flintclient.client.control.feature.DailyRewards;
import com.flintclient.client.control.feature.StoreCapes;
import com.flintclient.client.control.store.RewardsClient;
import com.flintclient.client.module.account.LauncherLink;
import com.flintclient.client.module.social.FriendsClient;
import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.module.social.SocialLink.Item;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.Faces;
import com.flintclient.client.platform.Images;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.MeritIcon;
import com.flintclient.client.render.Pixels;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsInk;
import com.flintclient.client.ui.kit.ds.DsLabel;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import com.google.gson.JsonObject;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.jspecify.annotations.Nullable;

/**
 * Home's bento tiles (direction A {@code 04-home-v2}): the Store's featured item filling the big tile, then Cosmetics (you, from
 * behind, wearing your cape), Social (who's online), Library (your packs) and Daily reward (the Merit, the week, Claim). One rule
 * for every small tile: its picture in the top 60 %, the title and one line at the bottom left. Every picture is a real one
 * (the Store's art, your skin, your friends' faces, your packs' icons, the Merit); with nothing to show a tile says why in its
 * line, never with an outline glyph. Render thread; the Store and the packs are read off it.
 */
final class HomeTiles {
	/** The tiles' inner padding (20 px). */
	static final float PAD = 10;

	private HomeTiles() {
	}

	/**
	 * One tile: its surface, a picture, its title (18 px) and one line (13 px) at the bottom left; hover lifts it 2 px. A line too
	 * long for a narrow tile fades out at its end (never cut with "…").
	 */
	abstract static class Tile extends Pressable {
		final DsLabel title;
		final DsLabel meta;
		float pointer;

		Tile(String title, @Nullable Runnable action) {
			super(action);
			this.title = add(new DsLabel(DsType.TITLE, title, DsInk.TEXT).fade(this::fill));
			this.meta = add(new DsLabel(DsType.CAPTION, "", DsInk.TEXT_3).fade(this::fill));
			name(title);
		}

		/** Home was shown: read what the tile shows again. */
		void shown() {
		}

		/** The lift under the pointer, 0 to 1 (HomeView moves the tile up by it, in units). */
		float lift() {
			return pointer;
		}

		void meta(String text) {
			if (!text.equals(meta.text())) {
				meta.setText(text);
			}
		}

		/** The tile's surface: the theme's own (opaque unless the Glass option is on), a step lighter under the pointer. */
		int fill() {
			return DsTheme.mix(DsTheme.SURFACE_1, DsTheme.SURFACE_2, pointer * 0.6F);
		}

		/** Whether the tile has real content to show now (Home shows at most three that do; never a placeholder). */
		boolean ready() {
			return true;
		}

		/** {@code text} as the line when it fits the tile whole, else {@code fallback} (never cut). */
		void metaOr(Canvas c, TextLine probe, String text, String fallback) {
			probe.set(text);
			meta(DsPaint.overflows(c, probe, Math.max(0, textRight() - x - PAD)) ? fallback : text);
		}

		/** Where the title and the line end. */
		float textRight() {
			return x + w - PAD;
		}

		@Override
		protected void layout() {
			float mh = DsType.lineHeight(DsType.CAPTION);
			float th = DsType.lineHeight(DsType.TITLE);
			float bottom = y + h - PAD;
			float tw = Math.max(0, textRight() - x - PAD);
			meta.setBounds(x + PAD, bottom - mh, tw, mh);
			title.setBounds(x + PAD, bottom - mh - th, tw, th);
		}

		@Override
		protected void paint(Canvas c) {
			// The kit already eases hover (in ~90 ms, out ~140 ms): a second ease here only made it lag.
			pointer = hover;
			float r = Ds.rCard();
			DsPaint.elevation(c, x, y, w, h, r, 1);
			DsPaint.surface(c, x, y, w, h, r, fill(), DsTheme.mix(DsTheme.LINE, DsTheme.LINE_STRONG, pointer));
			paintPicture(c);
			DsPaint.focusRing(c, x, y, w, h, r, focus);
		}

		/** The picture, in the top 60 % (pictureTop..pictureBottom). */
		abstract void paintPicture(Canvas c);

		/** One row of a list tile: its square picture at ({@code x}, {@code y}), {@code size} square; its words from {@code tx}, {@code tw} wide. */
		interface Row {
			void paint(int index, float x, float y, float size, float tx, float tw);
		}

		/** {@code n} rows (three at most) from the tile's top down to its title: a square picture (24 units at most) and words. */
		void rows(Canvas c, int n, Row row) {
			if (n <= 0) {
				return;
			}
			float top = y + PAD;
			float bottom = title.y() - Ds.S8;
			float gap = Ds.S8;
			float size = Math.max(8, Math.min(24, (bottom - top - 2 * gap) / 3));
			float tx = x + PAD + size + Ds.S12;
			float tw = Math.max(0, x + w - PAD - tx);
			for (int i = 0; i < n && i < 3; i++) {
				row.paint(i, x + PAD, top + i * (size + gap), size, tx, tw);
			}
		}

		float pictureTop() {
			return y + PAD;
		}

		float pictureBottom() {
			return y + h * 0.6F;
		}
	}

	// ---- Store: the featured item

	/** The Store's featured item: its art filling the tile, the Featured pill, its name, price and View in Store. */
	static final class StoreTile extends Tile {
		private static final long ASK_MILLIS = 5 * 60_000L;
		private static long askedAt = Long.MIN_VALUE / 4;
		private static volatile @Nullable Featured featured;
		private final TextLine pill = new TextLine(DsType.CAPTION, "Featured in the Store");
		private final TextLine name = new TextLine(DsType.HEADLINE, "");
		private final TextLine by = new TextLine(DsType.BODY, "");
		private final TextLine price = new TextLine(DsType.STRONG, "");
		private final DsButton view;
		private @Nullable Featured shownFor;
		/** The Store's featured picture shown, and the answer it was read from. */
		private @Nullable FeaturedArt art;
		private @Nullable JsonObject artFor;
		private String resting = "Capes, wings and more for Merits";

		/**
		 * The item the card shows, as the link answered: {@code featured} one of the Store's picks (Flint Admin's Featured list),
		 * else the newest item for sale; {@code owned} the account has it already.
		 */
		record Featured(Item item, String kind, String key, boolean featured, boolean owned, @Nullable JsonObject art) {
		}

		StoreTile(Runnable openStore) {
			super("Store", openStore);
			view = add(new DsButton("View in Store", DsButton.Kind.SECONDARY, openStore).size(DsButton.Size.SM));
		}

		/** Only with the featured item's art in hand (D3): no sparkle, no "open the app" placeholder. */
		@Override
		boolean ready() {
			Featured f = featured;
			if (f == null) {
				return false;
			}
			CosmeticShelf.Poster p = poster(f);
			return p != null && p.texture != null && p.boxW > 0 && p.boxH > 0;
		}

		@Override
		void shown() {
			SocialLink link = SocialLink.get();
			resting = link == null ? "Open the Flint app to see what's new" : "Capes, wings and more for Merits";
			long now = Clock.millis();
			if (now - askedAt < ASK_MILLIS) {
				return;
			}
			String who = FlintFriendsScreen.playing();
			if (link == null || who == null) {
				return;
			}
			askedAt = now;
			CompletableFuture.runAsync(() -> {
				try {
					SocialLink.StoreHome home = link.storeHome();
					SocialLink.Catalog catalog = link.storeCatalog(who);
					featured = pick(home, catalog);
				} catch (LauncherLink.LinkException | RuntimeException e) {
					FlintLog.LOGGER.debug("Flint home: the Store's featured item couldn't be read", e);
				}
			});
		}

		/**
		 * The Store's picks in their order (Flint Admin's Featured list): the first the account doesn't own, else the first one
		 * (owned: the card says so). Only when the Store features nothing: the newest item for sale, called new (never "Featured").
		 */
		static @Nullable Featured pick(SocialLink.StoreHome home, SocialLink.Catalog catalog) {
			Featured ownedPick = null;
			for (String id : home.featured()) {
				for (Item i : catalog.items()) {
					if (!i.id().equals(id) || i.art() < 0) {
						continue;
					}
					boolean owned = i.owned() || catalog.owned().contains(id);
					if (!owned) {
						return new Featured(i, CosmeticKinds.label(i.kind()), CosmeticShelf.key(i), true, false, catalog.featuredArt().get(id));
					}
					if (ownedPick == null) {
						ownedPick = new Featured(i, CosmeticKinds.label(i.kind()), CosmeticShelf.key(i), true, true, catalog.featuredArt().get(id));
					}
				}
			}
			if (ownedPick != null) {
				return ownedPick;
			}
			Item newest = null;
			for (Item i : catalog.items()) {
				if (i.unlock() == null && !i.owned() && !catalog.owned().contains(i.id()) && i.art() >= 0
					&& (newest == null || i.addedAt() > newest.addedAt())) {
					newest = i;
				}
			}
			return newest == null ? null : new Featured(newest, CosmeticKinds.label(newest.kind()), CosmeticShelf.key(newest), false, false, null);
		}

		private CosmeticShelf.@Nullable Poster poster(@Nullable Featured f) {
			if (f == null) {
				return null;
			}
			try {
				return CosmeticShelf.get().poster(f.key(), FlintFriendsScreen.playing(), f.item(), true);
			} catch (RuntimeException | LinkageError e) {
				return null;
			}
		}

		@Override
		float textRight() {
			return view.x() - Ds.S12;
		}

		@Override
		protected void layout() {
			float bw = view.prefWidth();
			view.setBounds(x + w - PAD - bw, y + h - PAD - Ds.H_SM, bw, Ds.H_SM);
			super.layout();
		}

		@Override
		protected void paint(Canvas c) {
			// The kit already eases hover (in ~90 ms, out ~140 ms): a second ease here only made it lag.
			pointer = hover;
			float r = Ds.rCard();
			DsPaint.elevation(c, x, y, w, h, r, 1);
			// The card's own surface, as every Home card (no picture stretched across it, no shade over it).
			DsPaint.surface(c, x, y, w, h, r, fill(), DsTheme.mix(DsTheme.LINE, DsTheme.LINE_STRONG, pointer));
			Featured f = featured;
			CosmeticShelf.Poster p = poster(f);
			if (f != null && p != null && p.texture != null && p.boxW > 0 && p.boxH > 0) {
				if (f != shownFor) {
					shownFor = f;
					pill.set(f.featured() ? "Featured in the Store" : "New in the Store");
					name.set(f.item().name());
					by.set(f.kind());
					long merits = f.item().price();
					price.set(f.owned() ? "Owned" : merits >= 0 ? String.format(Locale.ROOT, "%,d %s", merits, merits == 1 ? "Merit" : "Merits") : "");
				}
				paintArt(c, f, p);
				paintFeatured(c, f);
				title.setVisible(false);
				meta.setVisible(false);
			} else {
				paintResting(c);
				title.setVisible(true);
				meta.setVisible(true);
			}
			DsPaint.focusRing(c, x, y, w, h, r, focus);
		}

		/** The words under the picture: the name, what it is, its price (their height, units). */
		private float wordsHeight() {
			float priceH = price.text().isEmpty() ? 0 : DsType.lineHeight(DsType.STRONG) + Ds.S4;
			return priceH + DsType.lineHeight(DsType.BODY) + DsType.lineHeight(DsType.HEADLINE);
		}

		/** The featured picture of {@code f}, read once per picture (the same one kept while the Store answers the same). */
		private @Nullable FeaturedArt art(Featured f) {
			JsonObject json = f.art();
			if (json != artFor) {
				FeaturedArt was = art;
				artFor = json;
				StoreCapes<?> capes = StoreCapes.shared();
				FeaturedArt now = json == null || capes == null ? null : FeaturedArt.parse(f.item().id(), json, capes.client().endpoint());
				if (was != null && now != null && was.key.equals(now.key)) {
					now = was;
				} else if (was != null) {
					was.release();
				}
				art = now;
			}
			return art;
		}

		/**
		 * The item as the Store shows it: a cape's front whole (10:16, never cropped or stretched), centred between the pill and
		 * the words. An animated cape plays (its frames made at the size shown, from the Store's strips, as a Store card's
		 * hover); a still HD cape is its 16 px per unit front, enlarged at most 1.5x (smooth art stays clean there); pixel art is
		 * drawn at a whole scale, nearest. Anything else (wings, pets...) is its picture fit by aspect.
		 */
		private void paintArt(Canvas c, Featured f, CosmeticShelf.Poster p) {
			Texture tex = p.texture;
			if (tex == null) {
				return;
			}
			float top = y + PAD + 14 + Ds.S12;
			float bottom = y + h - PAD - wordsHeight() - Ds.S12;
			if (bottom - top < 16) {
				return;
			}
			int ax0 = c.px(x + PAD);
			int ax1 = c.px(x + w - PAD);
			int ay0 = c.px(top);
			int ay1 = c.px(bottom);
			int aw = ax1 - ax0;
			int ah = ay1 - ay0;
			int cx = (ax0 + ax1) / 2;
			int cy = (ay0 + ay1) / 2;
			// The Store's own featured picture when it has one (Flint Admin made it): the cape worn, seen from behind. Until its
			// frames are in, or when it can't be read, the cape's front.
			FeaturedArt art = art(f);
			if (art != null && art.draw(c, cx, cy, aw, ah, Kit.reduced() ? 0 : System.currentTimeMillis())) {
				return;
			}
			boolean cape = "cape".equals(f.item().kind());
			if (cape) {
				float fit = Math.min(aw / (float) CapeFrames.FRONT_WIDTH, ah / (float) CapeFrames.FRONT_HEIGHT);
				int frontW = Math.max(1, Math.round(CapeFrames.FRONT_WIDTH * fit));
				int frontH = Math.max(1, Math.round(CapeFrames.FRONT_HEIGHT * fit));
				CosmeticShelf shelf = CosmeticShelf.get();
				CosmeticShelf.Reel reel = null;
				try {
					reel = shelf.tileReel(f.key(), f.item(), true, frontW, frontH);
				} catch (RuntimeException | LinkageError e) {
					reel = null;
				}
				if (reel != null && reel.up() && reel.texture != null) {
					int frame = Kit.reduced() ? 0 : reel.animation.frameAt(System.currentTimeMillis());
					if (frame < 0 || frame >= reel.animation.frameCount()) {
						frame = 0;
					}
					if (reel.exact) {
						c.textureRegion(reel.texture, cx - frontW / 2, cy - frontH / 2, frontW, frontH, reel.u(frame), reel.v(frame), reel.frameW,
							reel.frameH, reel.width, reel.height, 0xFFFFFFFF);
					} else {
						whole(c, reel.texture, reel.u(frame), reel.v(frame), reel.frameW, reel.frameH, reel.width, reel.height, cx, cy, aw, ah);
					}
					return;
				}
			}
			if (p.smooth) {
				float s = Math.min(1.5F, Math.min(aw / (float) p.boxW, ah / (float) p.boxH));
				int dw = Math.max(1, Math.round(p.boxW * s));
				int dh = Math.max(1, Math.round(p.boxH * s));
				c.textureRegion(tex, cx - dw / 2, cy - dh / 2, dw, dh, p.boxX, p.boxY, p.boxW, p.boxH, p.width, p.height, 0xFFFFFFFF);
			} else {
				whole(c, tex, p.boxX, p.boxY, p.boxW, p.boxH, p.width, p.height, cx, cy, aw, ah);
			}
		}

		/** Pixel art fit whole at the largest whole scale ({@code w} × {@code h} of its texels), centred on ({@code cx}, {@code cy}). */
		private static void whole(Canvas c, Texture tex, int u, int v, int w, int h, int texW, int texH, int cx, int cy, int aw, int ah) {
			float fit = Math.min(aw / (float) w, ah / (float) h);
			float s = fit >= 1 ? (float) Math.floor(fit) : fit;
			int dw = Math.max(1, Math.round(w * s));
			int dh = Math.max(1, Math.round(h * s));
			c.textureRegion(tex, cx - dw / 2, cy - dh / 2, dw, dh, u, v, w, h, texW, texH, 0xFFFFFFFF);
		}

		private void paintFeatured(Canvas c, Featured f) {
			// The pill, top left, on the card's own surface.
			float pillW = DsPaint.width(c, pill) + 2 * Ds.S12;
			float pillH = 14;
			DsPaint.surface(c, x + PAD, y + PAD, pillW, pillH, pillH / 2, DsTheme.SURFACE_2, DsTheme.LINE);
			DsPaint.text(c, pill, x + PAD + Ds.S12, y + PAD + pillH / 2, 0, DsTheme.TEXT_2);
			// The foot: the name, what it is, its price in Merits (or Owned).
			float bottom = y + h - PAD;
			float right = view.x() - Ds.S12;
			float tw = Math.max(0, right - x - PAD);
			float priceH = price.text().isEmpty() ? 0 : DsType.lineHeight(DsType.STRONG);
			float byH = DsType.lineHeight(DsType.BODY);
			float nameH = DsType.lineHeight(DsType.HEADLINE);
			float at = bottom - priceH;
			if (priceH > 0) {
				float px = x + PAD;
				if (!f.owned()) {
					int merit = Math.round(c.px(11.5F));
					MeritIcon.draw(c, c.px(x + PAD) + merit / 2, c.px(at + priceH / 2), merit, DsTheme.TEXT);
					px += 11.5F + Ds.S8;
				}
				DsPaint.text(c, price, px, at + priceH / 2, Math.max(0, right - px), f.owned() ? DsTheme.TEXT_3 : DsTheme.TEXT);
				at -= Ds.S4;
			}
			DsPaint.text(c, by, x + PAD, at - byH / 2, tw, DsTheme.TEXT_3);
			DsPaint.text(c, name, x + PAD, at - byH - nameH / 2, tw, DsTheme.TEXT);
		}

		/** No featured item to show (no Flint app link, or still asking): the Merit, big, and what the Store has. */
		private void paintResting(Canvas c) {
			float cx = x + w / 2;
			float cy = y + (h * 0.6F) / 2 + PAD;
			int size = Math.round(c.px(23));
			MeritIcon.draw(c, c.px(cx), c.px(cy), size, 0xFFFFFFFF);
			meta(resting);
		}

		@Override
		void paintPicture(Canvas c) {
		}
	}

	// ---- Cosmetics: you, from behind, wearing your cape

	/** You on a small stage at the right, three-quarter from behind (your cape shows), and what you wear. */
	static final class CosmeticsTile extends Tile {
		private @Nullable Texture cape;
		private @Nullable String capeFor;
		private @Nullable Item wornShown;
		private boolean wornSet;
		private boolean previewFailed;
		private @Nullable Canvas drawOn;
		private final TextLine probe = new TextLine(DsType.CAPTION, "");
		private int dx;
		private int dy;
		private int dw;
		private int dh;
		/** The player's turn: slow and even by the clock, dragged by hand (TileSpin); 155 (as the card stood before) to start. */
		private final TileSpin spin = new TileSpin(155);
		private float yaw = 155;
		private final Runnable draw = () -> {
			Canvas on = drawOn;
			if (on != null) {
				MenuHost.previewPlayer(on.frame(), null, false, cape, dx, dy, dw, dh, yaw, 6.0F);
			}
		};

		CosmeticsTile(Runnable open) {
			super("Cosmetics", open);
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			boolean took = super.mouseDown(mx, my, button);
			if (took) {
				spin.press(mx, Clock.nanos());
			}
			return took;
		}

		@Override
		public void mouseDrag(float mx, float my) {
			spin.drag(mx, w, Clock.nanos());
		}

		@Override
		public void mouseUp(float mx, float my, int button) {
			// A press that moved past a few units turned the player: only a click (no drag) opens Cosmetics.
			if (button == Kit.LEFT_BUTTON && !spin.release(Clock.nanos())) {
				return;
			}
			super.mouseUp(mx, my, button);
		}

		@Override
		void shown() {
			try {
				CosmeticShelf.warmUp();
			} catch (RuntimeException | LinkageError e) {
				// Nothing to warm: the tile shows you without a cape.
			}
		}

		@Override
		void paintPicture(Canvas c) {
			try {
				CosmeticShelf.pumpShared();
			} catch (RuntimeException | LinkageError e) {
				// The shelf isn't there on this line: no cape.
			}
			Item worn = wornCape();
			if (!wornSet || worn != wornShown) {
				wornSet = true;
				wornShown = worn;
				metaOr(c, probe, worn != null ? "Wearing " + worn.name() : "Capes and wings", "Capes and wings");
			}
			// The stage: the player alone, no shadow, light or halo behind it, centred in the card above its title and line (the
			// figure never stands over the words, on any theme or size).
			float stageW = Math.min(110, w * 0.5F);
			float sx = x + (w - stageW) / 2;
			float top = y + PAD;
			float bottom = Math.max(top + 16, title.y() - Ds.S4);
			float cx = sx + stageW / 2;
			if (!previewFailed) {
				// "Menu animations" off or reduced motion: it stands still (a drag still turns it).
				yaw = spin.yaw(Clock.nanos(), Kit.reduced());
				drawOn = c;
				dx = c.px(sx);
				dy = c.px(top);
				dw = c.px(sx + stageW) - dx;
				dh = c.px(bottom) - dy;
				try {
					com.flintclient.client.control.feature.CosmeticPreview.drawWearingAsIs(java.util.Map.<String, Item>of(), draw);
				} catch (RuntimeException | LinkageError e) {
					previewFailed = true;
					FlintLog.LOGGER.warn("Flint home: the player preview failed; Cosmetics shows your face instead", e);
				} finally {
					drawOn = null;
				}
			}
			if (previewFailed) {
				int size = Math.round(c.px(32));
				Faces.own(c.frame(), c.px(cx) - size / 2, c.px(y + h * 0.3F) - size / 2, size);
			}
		}

		/** The cape the account wears (its list as the shelf last read it), with its texture made for the stage. */
		private @Nullable Item wornCape() {
			String who = FlintFriendsScreen.playing();
			CosmeticShelf shelf;
			try {
				shelf = CosmeticShelf.get();
			} catch (RuntimeException | LinkageError e) {
				return null;
			}
			SocialLink.Cosmetics list = shelf.list(who);
			String id = list == null ? null : list.worn("cape");
			if (id == null) {
				cape = null;
				capeFor = null;
				return null;
			}
			Item item = shelf.ownedItem(id);
			if (item != null && !CosmeticShelf.key(item).equals(capeFor)) {
				CosmeticShelf.CapeArt art = shelf.capeArt(item);
				if (art != null) {
					capeFor = CosmeticShelf.key(item);
					cape = Texture.upload("home/cape", art.image().width(), art.image().height(), art.image().argb(), false);
				}
			}
			return item;
		}
	}

	// ---- Your HUD: the live layout in miniature

	/**
	 * Your HUD as it is now: on the card's one surface, a stage with the same real Minecraft day as every preview box (sharp, the
	 * same in and out of a world) the whole screen as large as the card holds it, centred, with
	 * Minecraft's hotbar (your items), hearts, food and experience bar at their real places and proportions, and every enabled HUD
	 * mod where it is saved, at its real size: an accent box with its pixel icon and its live reading ("118 FPS"; its name when it
	 * has none) where the box is wide enough. Opens
	 * the HUD editor; hover lifts it like every card. No glow.
	 */
	static final class HudTile extends Tile {
		/** How often the mods' places are measured again (they only change in the HUD editor). */
		private static final long MEASURE_NANOS = 500_000_000L;
		private static final int HOTBAR_BACK = 0xFF2B2B2B;
		private static final int SLOT_LINE = 0xFF8B8B8B;
		private static final int SLOT_INNER = 0xFF1B1B1B;
		private static final int HEART = 0xFFDB2B2B;
		private static final int HEART_DARK = 0xFF6E0F0F;
		private static final int FOOD = 0xFFC77A35;
		private static final int FOOD_EMPTY = 0xFF3A2A1C;
		private static final int XP_BACK = 0xFF15200C;
		private static final int XP = 0xFF80FF20;
		private final java.util.function.Supplier<Catalog> catalog;
		private final float[] rect = new float[4];
		/** The window onto the game (units: x, y, w, h), worked out each frame. */
		private final float[] window = new float[4];
		private final PreviewBackdrop.Stage scene = new PreviewBackdrop.Stage("home_hud_scene");
		private float[] rects = new float[0];
		private int[] indexes = new int[0];
		private TextLine[] names = new TextLine[0];
		private Catalog.@Nullable Mod[] mods = new Catalog.Mod[0];
		private int count = -1;
		private long measuredAt;
		private float screenW = 1;
		private float screenH = 1;
		private int metaFor = Integer.MIN_VALUE;
		/** The zoom (units per GUI unit) and where the screen's top left lands (units), set each frame by {@link #frameZoom}. */
		private float zoom = 1;
		private float originX;
		private float originY;
		/** Each shown mod's live reading ("118 FPS"), as last put in its label; null: its name. */
		private @Nullable String[] readings = new String[0];
		/** Each shown mod's chip in the window (units: x, y, w, h), placed each frame by {@link #paintMods}. */
		private float[] chips = new float[0];

		HudTile(Runnable open, java.util.function.Supplier<Catalog> catalog) {
			super("Your HUD", open);
			this.catalog = catalog;
		}

		@Override
		void shown() {
			measuredAt = 0;
		}

		/** Every enabled mod's saved rectangle (GUI units) on the player's screen, measured again twice a second. */
		private void measure(Canvas c) {
			long now = System.nanoTime();
			if (count >= 0 && now - measuredAt < MEASURE_NANOS) {
				return;
			}
			measuredAt = now;
			screenW = Math.max(1, com.flintclient.client.platform.HudData.guiWidth());
			screenH = Math.max(1, com.flintclient.client.platform.HudData.guiHeight());
			int n = com.flintclient.client.control.hud.render.HudRenderer.moduleCount();
			if (indexes.length < n) {
				rects = new float[4 * n];
				indexes = new int[n];
				names = new TextLine[n];
				mods = new Catalog.Mod[n];
				readings = new String[n];
			}
			List<com.flintclient.client.control.model.ModuleDescriptor> all = com.flintclient.client.control.model.ModuleRegistry.all();
			Catalog cat = catalog.get();
			int k = 0;
			for (int i = 0; i < n; i++) {
				if (!com.flintclient.client.control.hud.render.HudRenderer.placedRect(c, i, screenW, screenH, rect) || rect[2] <= 0 || rect[3] <= 0) {
					continue;
				}
				System.arraycopy(rect, 0, rects, 4 * k, 4);
				if (indexes[k] != i || names[k] == null) {
					String id = all.get(i).id();
					Catalog.Mod mod = cat == null ? null : cat.modFor(id);
					mods[k] = mod;
					names[k] = new TextLine(DsType.CAPTION, mod != null ? mod.name() : all.get(i).name());
					readings[k] = null;
				}
				// The live reading when there is one (the label shows what the HUD shows), else the mod's name.
				String reading = com.flintclient.client.control.hud.render.HudRenderer.summary(all.get(i).id());
				if (reading != null && !reading.isEmpty() && !reading.equals(readings[k])) {
					readings[k] = reading;
					names[k].set(reading);
				}
				indexes[k] = i;
				k++;
			}
			count = k;
		}

		/**
		 * The window (units): {x, y, w, h}: the whole screen at its own aspect, as large as the picture area (down to the title)
		 * holds it, centred in it; the card's surface letterboxes the rest. Nothing of the screen is cut.
		 */
		private boolean stage(float[] out) {
			float top = pictureTop();
			float bottom = title.y() - Ds.S8;
			float roomW = w - 2 * PAD;
			float roomH = Math.max(0, bottom - top);
			float aspect = screenW / screenH;
			float sw = Math.min(roomW, roomH * aspect);
			float sh = sw / aspect;
			out[0] = x + PAD + (roomW - sw) / 2;
			out[1] = top + (roomH - sh) / 2;
			out[2] = sw;
			out[3] = sh;
			return sw >= 8 && sh >= 8;
		}

		/** One scale for the whole screen in the window (units per GUI unit), its top left at the window's. */
		private void frameZoom(float sx, float sy, float sw, float sh) {
			zoom = sw / screenW;
			originX = sx;
			originY = sy;
		}

		@Override
		void paintPicture(Canvas c) {
			measure(c);
			if (count != metaFor) {
				metaFor = count;
				meta(count == 1 ? "1 mod on your screen" : count > 1 ? count + " mods on your screen" : "Place mods on your screen");
			}
			float[] s = window;
			if (!stage(s)) {
				return;
			}
			float sx = s[0];
			float sy = s[1];
			float sw = s[2];
			float sh = s[3];
			// The stage: the same real Minecraft day as every preview box, sharp, on the card's one surface (no cut, band or seam).
			int wx0 = c.px(sx);
			int wy0 = c.px(sy);
			int ww = c.px(sx + sw) - wx0;
			int wh = c.px(sy + sh) - wy0;
			int wr = c.px(Ds.rControl());
			scene.drawRounded(c, wx0, wy0, ww, wh, wr);
			c.ring(wx0, wy0, ww, wh, wr, DsPaint.hairline(c), DsTheme.LINE);
			frameZoom(sx, sy, sw, sh);
			c.pushClip(c.px(sx), c.px(sy), c.px(sx + sw), c.px(sy + sh));
			try {
				paintVanilla(c, originX, originY, screenW * zoom, screenH * zoom, zoom);
				paintMods(c, originX, originY, zoom);
			} finally {
				c.popClip();
			}
		}

		/** Minecraft's own HUD at its real places (GUI units scaled by {@code k}), in its real colours, at full opacity. */
		private void paintVanilla(Canvas c, float sx, float sy, float sw, float sh, float k) {
			float left = sx + (float) Math.floor(screenW / 2 - 91) * k;
			float base = sy + sh;
			// Hotbar: 182 x 22, nine 20-unit slots; your items in them when they are big enough to read.
			box(c, left, base - 22 * k, 182 * k, 22 * k, HOTBAR_BACK);
			int itemPx = (int) (c.px(16 * k) / 16F) * 16;
			for (int i = 0; i < 9; i++) {
				float cx = left + (1 + i * 20) * k;
				box(c, cx, base - 21 * k, 20 * k, 20 * k, SLOT_LINE);
				box(c, cx + k, base - 20 * k, 18 * k, 18 * k, SLOT_INNER);
				if (itemPx >= 16) {
					Object stack = com.flintclient.client.platform.HudData.inventoryItem(i);
					if (stack != null) {
						int px = c.px(cx + 10 * k) - itemPx / 2;
						int py = c.px(base - 11 * k) - itemPx / 2;
						com.flintclient.client.platform.ItemPainter.item(c.frame(), stack, px, py, itemPx, null, false);
					}
				}
			}
			// Experience bar: 182 x 5 over the hotbar, filled to the player's progress (a sample third when unknown).
			box(c, left, base - 29 * k, 182 * k, 5 * k, XP_BACK);
			box(c, left + k, base - 28 * k, 180 * k * 0.36F, 3 * k, XP);
			// Hearts (ten, left) and food (ten, right): 9-unit icons 8 apart, at least a pixel gap between them.
			int food = Math.max(0, Math.min(20, com.flintclient.client.platform.HudData.food()));
			for (int i = 0; i < 10; i++) {
				icon(c, left + i * 8 * k, base - 39 * k, k, HEART, HEART_DARK);
				boolean full = 2 * (i + 1) <= food || food == 0;
				icon(c, left + (182 - 9 - i * 8) * k, base - 39 * k, k, full ? FOOD : FOOD_EMPTY, FOOD_EMPTY);
			}
			// The crosshair, white, centred.
			float mid = sx + sw / 2;
			float cy = sy + sh / 2;
			float arm = Math.max(1.5F, 4.5F * k);
			int t = Math.max(1, c.px(k));
			c.fill(c.px(mid - arm), c.px(cy) - t / 2, c.px(mid + arm), c.px(cy) - t / 2 + t, 0xE6FFFFFF);
			c.fill(c.px(mid) - t / 2, c.px(cy - arm), c.px(mid) - t / 2 + t, c.px(cy + arm), 0xE6FFFFFF);
		}

		/** One 9-unit HUD icon as a crisp block: its colour inside a darker rim, a pixel gap to the next. */
		private static void icon(Canvas c, float x, float y, float k, int fill, int rim) {
			int x0 = c.px(x);
			int y0 = c.px(y);
			int size = Math.max(2, c.px(x + 8 * k) - x0 - 1);
			c.fill(x0, y0, x0 + size, y0 + size, rim);
			if (size >= 4) {
				c.fill(x0 + 1, y0 + 1, x0 + size - 1, y0 + size - 1, fill);
			} else {
				c.fill(x0, y0, x0 + size, y0 + size - 1, fill);
			}
		}

		/**
		 * Every enabled HUD mod where it is saved, as a readable chip: its pixel icon and its live reading, at least its real box,
		 * grown away from the screen edge it sits nearest (so a corner mod stays in its corner) and pushed clear of the chips
		 * before it. The chips stay inside the window.
		 */
		private void paintMods(Canvas c, float sx, float sy, float k) {
			// An opaque tinted fill (the window's game never washes through it), the accent only in the outline.
			int fill = DsTheme.mix(DsTheme.solid(DsTheme.SURFACE_2) | 0xFF000000, DsTheme.ACCENT | 0xFF000000, 0.28F);
			float wx = window[0];
			float wy = window[1];
			float ww = window[2];
			float wh = window[3];
			float inset = 2;
			float gap = 2;
			int iconPx = 16;
			float iconW = iconPx / (float) c.scale();
			float chipH = Math.max(DsType.lineHeight(DsType.CAPTION), iconW) + 2 * 2;
			if (chips.length < 4 * count) {
				chips = new float[4 * count];
			}
			for (int i = 0; i < count; i++) {
				float bx = sx + rects[4 * i] * k;
				float by = sy + rects[4 * i + 1] * k;
				float bw = Math.max(3, rects[4 * i + 2] * k);
				float bh = Math.max(3, rects[4 * i + 3] * k);
				TextLine name = names[i];
				float content = Ds.S4 + (mods[i] != null ? iconW + Ds.S4 : 0) + (name != null ? DsPaint.width(c, name) + Ds.S4 : 0);
				float cw = Math.min(ww - 2 * inset, Math.max(bw, content));
				float ch = Math.min(wh - 2 * inset, Math.max(bh, chipH));
				boolean right = bx + bw / 2 > wx + ww / 2;
				boolean below = by + bh / 2 > wy + wh / 2;
				float cx = right ? bx + bw - cw : bx;
				float cy = below ? by + bh - ch : by;
				cx = Math.max(wx + inset, Math.min(wx + ww - inset - cw, cx));
				cy = Math.max(wy + inset, Math.min(wy + wh - inset - ch, cy));
				// Clear of the chips before it: up from the bottom half, down from the top half.
				for (int pass = 0; pass < 3; pass++) {
					boolean moved = false;
					for (int j = 0; j < i; j++) {
						float jx = chips[4 * j];
						float jy = chips[4 * j + 1];
						float jw = chips[4 * j + 2];
						float jh = chips[4 * j + 3];
						if (cx < jx + jw + gap && jx < cx + cw + gap && cy < jy + jh + gap && jy < cy + ch + gap) {
							cy = below ? jy - gap - ch : jy + jh + gap;
							moved = true;
						}
					}
					if (!moved) {
						break;
					}
				}
				cy = Math.max(wy + inset, Math.min(wy + wh - inset - ch, cy));
				chips[4 * i] = cx;
				chips[4 * i + 1] = cy;
				chips[4 * i + 2] = cw;
				chips[4 * i + 3] = ch;
			}
			for (int i = 0; i < count; i++) {
				float cx = chips[4 * i];
				float cy = chips[4 * i + 1];
				float cw = chips[4 * i + 2];
				float ch = chips[4 * i + 3];
				DsPaint.surface(c, cx, cy, cw, ch, Math.min(Ds.rControl() / 2, ch / 3), fill, DsTheme.ACCENT);
				Catalog.Mod mod = mods[i];
				float textX = cx + Ds.S4;
				if (mod != null && c.px(ch) >= iconPx + 2) {
					float icx = cx + Ds.S4 + iconW / 2;
					if (ModIcons.drawPx(c, mod, icx, cy + ch / 2, iconPx, ModIcons.tint(1F))
						|| ItemArt.drawTexture(c, ItemArt.of(mod.key()), icx, cy + ch / 2, 16 * ItemArt.nearestScale(16, iconPx))) {
						textX = icx + iconW / 2 + Ds.S4;
					}
				}
				TextLine name = names[i];
				if (name != null && !DsPaint.overflows(c, name, cx + cw - Ds.S4 - textX)) {
					DsPaint.text(c, name, textX, cy + ch / 2, 0, DsTheme.TEXT);
				}
			}
		}
	}

	/** A flat block at least a pixel each way. */
	private static void box(Canvas c, float x, float y, float w, float h, int ink) {
		int x0 = c.px(x);
		int y0 = c.px(y);
		c.fill(x0, y0, Math.max(x0 + 1, c.px(x + w)), Math.max(y0 + 1, c.px(y + h)), ink);
	}

	// ---- Performance: frames per second and the frame limits

	/**
	 * Performance: the frames per second now, the last 20 seconds as a line (kept all the time in a world by
	 * {@link com.flintclient.client.control.hud.render.FpsHistory}, so it is full when the menu opens; newest at the right, a faint
	 * baseline where there is no reading yet), its low and average, and the two frame limits as real switches (General › Limit
	 * when unfocused, Limit when idle). The card opens Settings › Performance. A flat fill under the line, no glow.
	 */
	static final class PerfTile extends Tile {
		private final TextLine fps = new TextLine(DsType.DISPLAY, "—");
		private final TextLine unit = new TextLine(DsType.LABEL, "FPS");
		private final TextLine stats = new TextLine(DsType.LABEL, "");
		private final TextLine[] labels = {new TextLine(DsType.LABEL, "Limit when unfocused"), new TextLine(DsType.LABEL, "Limit when idle")};
		private final Rows.Access[] access = {
			Rows.Access.of(new Catalog.Row("Limit when unfocused", "toggle", null, com.flintclient.client.control.model.GameOptions.LIMIT_UNFOCUSED, true)),
			Rows.Access.of(new Catalog.Row("Limit when idle", "toggle", null, com.flintclient.client.control.model.GameOptions.LIMIT_IDLE, true))};
		private final com.flintclient.client.ui.kit.ds.DsToggle[] toggles = new com.flintclient.client.ui.kit.ds.DsToggle[2];
		private int shownFps = Integer.MIN_VALUE;
		private int shownLow = Integer.MIN_VALUE;
		private int shownAvg = Integer.MIN_VALUE;

		PerfTile(Runnable open) {
			super("Performance", open);
			for (int i = 0; i < 2; i++) {
				Rows.Access a = access[i];
				toggles[i] = add(new com.flintclient.client.ui.kit.ds.DsToggle(Boolean.TRUE.equals(a.get()), on -> {
					a.set(on);
					com.flintclient.client.ui.kit.ds.DsSound.click();
				}));
				toggles[i].name(labels[i].text());
			}
			meta("Frame limits and graphics");
		}

		@Override
		void shown() {
			for (int i = 0; i < 2; i++) {
				toggles[i].setOn(Boolean.TRUE.equals(access[i].get()));
			}
		}

		@Override
		protected void layout() {
			super.layout();
			float rowH = Ds.H_SM;
			float bottom = title.y() - Ds.S8;
			for (int i = 0; i < 2; i++) {
				float tw = toggles[i].prefWidth();
				float th = toggles[i].prefHeight(tw);
				float ry = bottom - (2 - i) * rowH;
				toggles[i].setBounds(x + w - PAD - tw, ry + (rowH - th) / 2, tw, th);
			}
		}

		@Override
		void paintPicture(Canvas c) {
			com.flintclient.client.control.hud.render.FpsHistory.menuFrame(System.nanoTime());
			int n = com.flintclient.client.control.hud.render.FpsHistory.count();
			int now = com.flintclient.client.control.hud.render.FpsHistory.latest();
			if (now != shownFps) {
				shownFps = now;
				fps.set(now < 0 ? "—" : Integer.toString(now));
			}
			int low = Integer.MAX_VALUE;
			int high = 1;
			long sum = 0;
			for (int i = 0; i < n; i++) {
				int v = com.flintclient.client.control.hud.render.FpsHistory.at(i);
				low = Math.min(low, v);
				high = Math.max(high, v);
				sum += v;
			}
			int avg = n == 0 ? -1 : Math.round(sum / (float) n);
			if (n == 0) {
				low = -1;
			}
			if (low != shownLow || avg != shownAvg) {
				shownLow = low;
				shownAvg = avg;
				stats.set(n == 0 ? "" : "Low " + low + " · Avg " + avg);
			}
			float top = pictureTop();
			float fh = DsType.lineHeight(DsType.DISPLAY);
			DsPaint.text(c, fps, x + PAD, top + fh / 2, 0, DsTheme.TEXT);
			float fw = DsPaint.width(c, fps);
			DsPaint.text(c, unit, x + PAD + fw + Ds.S8, top + fh / 2 + 1, 0, DsTheme.TEXT_3);
			float statsLeft = x + PAD + fw + Ds.S8 + DsPaint.width(c, unit) + Ds.S16;
			if (n > 0 && !DsPaint.overflows(c, stats, x + w - PAD - statsLeft)) {
				DsPaint.textRight(c, stats, x + w - PAD, top + fh / 2 + 1, 0, DsTheme.TEXT_3);
			}
			float rowH = Ds.H_SM;
			float bottom = title.y() - Ds.S8;
			float graphTop = top + fh + Ds.S12;
			float graphBottom = bottom - 2 * rowH - Ds.S12;
			if (graphBottom - graphTop >= Ds.S16) {
				paintGraph(c, x + PAD, graphTop, w - 2 * PAD, graphBottom - graphTop, n, low, high);
			}
			for (int i = 0; i < 2; i++) {
				float ry = bottom - (2 - i) * rowH;
				if (ry < top + fh) {
					toggles[i].setVisible(false);
					continue;
				}
				toggles[i].setVisible(true);
				if (toggles[i].on() != Boolean.TRUE.equals(access[i].get())) {
					toggles[i].setOn(Boolean.TRUE.equals(access[i].get()));
				}
				DsPaint.text(c, labels[i], x + PAD, ry + rowH / 2, Math.max(0, toggles[i].x() - Ds.S8 - x - PAD), DsTheme.TEXT_2);
			}
		}

		/**
		 * The readings as a line about 1.5 px thick (one pixel column at a time, joined to the column before), across the whole
		 * graph: newest at the right edge, and while fewer than the history keeps have come in, the first one carried flat to the
		 * left edge ({@link PerfGraph}). Under the line only, a light tint of the accent (the area under it, not a block). Scaled
		 * around the readings (a steady rate at mid-height).
		 */
		private static void paintGraph(Canvas c, float gx, float gy, float gw, float gh, int n, int low, int high) {
			int x0 = c.px(gx);
			int x1 = c.px(gx + gw);
			int y0 = c.px(gy);
			int y1 = c.px(gy + gh);
			int hair = DsPaint.hairline(c);
			c.fill(x0, y1 - hair, x1, y1, DsTheme.LINE);
			if (n < 1 || x1 - x0 < 2) {
				return;
			}
			int size = com.flintclient.client.control.hud.render.FpsHistory.SIZE;
			// The axis around the readings with headroom both ways, so a steady rate is a line at mid-height, not a slab pinned
			// to the top (fit review 12-22): the span is the readings' own, at least a fifth of the highest (and 10).
			float span = Math.max(high - low, Math.max(10, high * 0.2F));
			float floor = Math.max(0, (high + low) / 2.0F - span);
			float max = floor + 2 * span;
			int thick = Math.max(2, Math.round(c.scale() * 0.75F));
			int line = DsTheme.ACCENT;
			// The area under the line: the accent at a tenth, see-through over the card (fit review 12-22: an opaque fill read as a
			// dark block under the line).
			int under = DsTheme.alpha(DsTheme.ACCENT | 0xFF000000, 0.10F);
			int prevY = Integer.MIN_VALUE;
			float last = x1 - 1 - x0;
			for (int px = x0; px < x1; px++) {
				float v = PerfGraph.valueAt((px - x0) / Math.max(1, last), n, size, com.flintclient.client.control.hud.render.FpsHistory::at);
				int y = Math.round(y1 - hair - (y1 - hair - y0) * Math.max(0, Math.min(1, (v - floor) / (max - floor))));
				c.fill(px, y, px + 1, y1 - hair, under);
				int lo = prevY == Integer.MIN_VALUE ? y : Math.min(prevY, y);
				int hi = prevY == Integer.MIN_VALUE ? y : Math.max(prevY, y);
				c.fill(px, lo - thick / 2, px + 1, hi - thick / 2 + thick, line);
				prevY = y;
			}
		}
	}

	// ---- Social: your friends

	/** Three friends, online first: their faces (32 px at 1080p), names and whether they're on; the line counts who's online. */
	static final class SocialTile extends Tile {
		private final List<SocialLink.Friend> shown = new ArrayList<>(3);
		private final TextLine[] names = {new TextLine(DsType.LABEL, ""), new TextLine(DsType.LABEL, ""), new TextLine(DsType.LABEL, "")};
		private final TextLine[] states = {new TextLine(DsType.CAPTION, ""), new TextLine(DsType.CAPTION, ""), new TextLine(DsType.CAPTION, "")};
		private int metaOnline = Integer.MIN_VALUE;

		SocialTile(Runnable open) {
			super("Social", open);
		}

		private static SocialLink.@Nullable Friends friends() {
			FriendsClient client = FriendsClient.existing();
			return client == null ? null : client.friends();
		}

		/** Signed in to Friends with at least one friend: otherwise Home leaves the card out (no "Signing in" placeholder). */
		@Override
		boolean ready() {
			SocialLink.Friends f = friends();
			return f != null && !f.friends().isEmpty();
		}

		@Override
		void paintPicture(Canvas c) {
			SocialLink.Friends friends = friends();
			shown.clear();
			int online = 0;
			if (friends != null) {
				for (SocialLink.Friend f : friends.friends()) {
					if (f.online()) {
						online++;
						if (shown.size() < 3) {
							shown.add(f);
						}
					}
				}
				for (SocialLink.Friend f : friends.friends()) {
					if (shown.size() >= 3) {
						break;
					}
					if (!f.online()) {
						shown.add(f);
					}
				}
			}
			rows(c, shown.size(), (i, rx, ry, size, tx, tw) -> {
				SocialLink.Friend f = shown.get(i);
				Faces.of(c.frame(), f.uuid(), c.px(rx), c.px(ry), c.px(rx + size) - c.px(rx));
				if (!f.name().equals(names[i].text())) {
					names[i].set(f.name());
				}
				String state = f.online() ? "Online" : "Offline";
				if (!state.equals(states[i].text())) {
					states[i].set(state);
				}
				float lh = DsType.lineHeight(DsType.LABEL);
				float ch = DsType.lineHeight(DsType.CAPTION);
				float top = ry + (size - lh - ch) / 2;
				DsPaint.text(c, names[i], tx, top + lh / 2, tw, DsTheme.TEXT);
				float dot = 4;
				if (f.online()) {
					DsPaint.surface(c, tx, top + lh + ch / 2 - dot / 2, dot, dot, dot / 2, FriendsPage.statusInk("online"), 0);
				}
				DsPaint.text(c, states[i], tx + (f.online() ? dot + Ds.S4 : 0), top + lh + ch / 2, tw, DsTheme.TEXT_3);
			});
			if (online != metaOnline) {
				metaOnline = online;
				meta(online == 0 ? "No friends online" : online + " online");
			}
		}
	}

	// ---- Library: your packs

	/** Three of your resource packs' own icons, flat, 64 px; the line counts packs and shaders. */
	static final class LibraryTile extends Tile {
		private static volatile @Nullable Packs packs;
		private static long readAt = Long.MIN_VALUE / 4;
		private final List<Texture> icons = new ArrayList<>(3);
		private final List<TextLine> names = new ArrayList<>(3);
		private @Nullable Packs iconsFor;
		private @Nullable Packs metaFor;
		private boolean metaSet;

		/** What the game folder holds: pack and shader counts, and up to three packs' icons (decoded off the render thread). */
		record Packs(int packs, int shaders, List<Pixels> icons, List<String> names) {
		}

		LibraryTile(Runnable open) {
			super("Library", open);
		}

		@Override
		void shown() {
			long now = Clock.millis();
			if (now - readAt < 10_000) {
				return;
			}
			readAt = now;
			CompletableFuture.runAsync(() -> {
				try {
					packs = read(net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir());
				} catch (RuntimeException | LinkageError e) {
					FlintLog.LOGGER.debug("Flint home: the packs couldn't be read", e);
				}
			});
		}

		private static Packs read(Path game) {
			List<Path> all = list(game.resolve("resourcepacks"));
			int shaders = list(game.resolve("shaderpacks")).size();
			// The packs in use first (options.txt's resourcePacks), then the rest by name.
			List<String> enabled = enabledPacks(game.resolve("options.txt"));
			all.sort((a, b) -> {
				int ia = enabled.indexOf("file/" + a.getFileName());
				int ib = enabled.indexOf("file/" + b.getFileName());
				ia = ia < 0 ? Integer.MAX_VALUE : ia;
				ib = ib < 0 ? Integer.MAX_VALUE : ib;
				return ia != ib ? Integer.compare(ia, ib) : a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString());
			});
			List<Pixels> icons = new ArrayList<>(3);
			List<String> names = new ArrayList<>(3);
			for (Path p : all) {
				if (icons.size() >= 3) {
					break;
				}
				Pixels icon = icon(p);
				if (icon != null) {
					icons.add(icon);
					names.add(packName(p));
				}
			}
			return new Packs(all.size(), shaders, icons, names);
		}

		/** A pack's name as Minecraft lists it: the file name without ".zip" and its colour codes. */
		private static String packName(Path p) {
			String n = p.getFileName().toString();
			if (n.toLowerCase(Locale.ROOT).endsWith(".zip")) {
				n = n.substring(0, n.length() - 4);
			}
			return n.replaceAll("\u00a7.", "").replace('_', ' ').trim();
		}

		private static List<Path> list(Path dir) {
			List<Path> out = new ArrayList<>();
			if (!Files.isDirectory(dir)) {
				return out;
			}
			try (var s = Files.list(dir)) {
				s.filter(p -> Files.isDirectory(p) || p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")).forEach(out::add);
			} catch (java.io.IOException | RuntimeException e) {
				// None read.
			}
			return out;
		}

		private static List<String> enabledPacks(Path options) {
			List<String> out = new ArrayList<>();
			try {
				for (String line : Files.readAllLines(options)) {
					if (line.startsWith("resourcePacks:")) {
						for (String part : line.substring(14).replace("[", "").replace("]", "").split(",")) {
							String id = part.trim().replace("\"", "");
							if (!id.isEmpty()) {
								// Minecraft lists the top pack last.
								out.add(0, id.startsWith("file/") ? id : "file/" + id);
							}
						}
					}
				}
			} catch (java.io.IOException | RuntimeException e) {
				// No options: alphabetical.
			}
			return out;
		}

		private static @Nullable Pixels icon(Path pack) {
			try {
				byte[] png = null;
				if (Files.isDirectory(pack)) {
					Path f = pack.resolve("pack.png");
					if (Files.isRegularFile(f) && Files.size(f) < 4_000_000) {
						png = Files.readAllBytes(f);
					}
				} else {
					try (ZipFile zip = new ZipFile(pack.toFile())) {
						ZipEntry e = zip.getEntry("pack.png");
						if (e != null && e.getSize() < 4_000_000) {
							try (InputStream in = zip.getInputStream(e)) {
								png = in.readAllBytes();
							}
						}
					}
				}
				if (png == null) {
					return null;
				}
				Pixels px = Images.decode(png);
				return px != null && px.width() > 0 && px.width() <= 512 && px.height() <= 512 ? px : null;
			} catch (java.io.IOException | RuntimeException e) {
				return null;
			}
		}

		/** Only with packs that have their own picture to show: otherwise Home leaves the card out. */
		@Override
		boolean ready() {
			Packs got = packs;
			return got != null && !got.icons().isEmpty();
		}

		@Override
		void paintPicture(Canvas c) {
			Packs got = packs;
			if (got != null && got != iconsFor) {
				iconsFor = got;
				icons.clear();
				names.clear();
				for (int i = 0; i < got.icons().size(); i++) {
					Pixels p = got.icons().get(i);
					icons.add(Texture.upload("home/pack" + i, p.width(), p.height(), p.argb(), p.width() > 64));
					names.add(new TextLine(DsType.LABEL, got.names().get(i)));
				}
			}
			// The packs in use: their own pack.png (48 px at 1080p) and their names (D8).
			rows(c, icons.size(), (i, rx, ry, size, tx, tw) -> {
				Pixels p = got != null && i < got.icons().size() ? got.icons().get(i) : null;
				if (p == null || i >= names.size()) {
					return;
				}
				int px = c.px(rx);
				int py = c.px(ry);
				int ps = c.px(rx + size) - px;
				c.texture(icons.get(i), px, py, ps, ps, p.width(), p.height(), 0xFFFFFFFF);
				c.roundCorners(px, py, ps, ps, Math.round(c.px(3)), 0);
				DsPaint.surface(c, rx, ry, size, size, 3, 0, DsTheme.alpha(DsTheme.TEXT, 0.12F));
				DsPaint.text(c, names.get(i), tx, ry + size / 2, tw, DsTheme.TEXT);
			});
			if (metaSet && got == metaFor) {
				return;
			}
			metaSet = true;
			metaFor = got;
			if (got == null || got.packs() == 0 && got.shaders() == 0) {
				meta("Packs and shaders");
			} else {
				meta(got.packs() + (got.packs() == 1 ? " pack" : " packs") + " · " + got.shaders() + (got.shaders() == 1 ? " shader" : " shaders"));
			}
		}
	}

	// ---- Daily reward

	/** The Merit (46 px), today's "+N", the week as seven bars, and Claim: the one primary on Home. */
	static final class RewardTile extends Tile {
		private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
		private final DailyRewards rewards = DailyRewards.get();
		private final TextLine plus = new TextLine(DsType.HEADLINE, "");
		private final TextLine today = new TextLine(DsType.CAPTION, "Merits today");
		private final TextLine[] dayLines = {new TextLine(DsType.CAPTION, "1"), new TextLine(DsType.CAPTION, "2"), new TextLine(DsType.CAPTION, "3"),
			new TextLine(DsType.CAPTION, "4"), new TextLine(DsType.CAPTION, "5"), new TextLine(DsType.CAPTION, "6"), new TextLine(DsType.CAPTION, "7")};
		private final DsButton claim;
		private String resetAt = "";
		private long resetFor = Long.MIN_VALUE;
		private final TextLine longMeta = new TextLine(DsType.CAPTION, "");
		private String shortMeta = "";
		private int metaDay = -1;
		private String metaReset = "";

		/** Only with today's rewards read: otherwise Home leaves the card out (no skeleton week). */
		@Override
		boolean ready() {
			return rewards.rewards() != null;
		}

		RewardTile(Runnable open) {
			super("Daily reward", open);
			claim = add(new DsButton("Claim", DsButton.Kind.PRIMARY, () -> rewards.claim(System.currentTimeMillis())).size(DsButton.Size.SM));
		}

		@Override
		protected void layout() {
			float bw = Math.max(40, claim.prefWidth());
			claim.setBounds(x + w - PAD - bw, y + h - PAD - Ds.H_SM, bw, Ds.H_SM);
			super.layout();
		}

		@Override
		float textRight() {
			return claim.visible() ? claim.x() - Ds.S8 : super.textRight();
		}

		@Override
		void paintPicture(Canvas c) {
			long now = System.currentTimeMillis();
			rewards.update(now);
			RewardsClient.Rewards data = rewards.rewards();
			boolean can = rewards.claimable(now);
			claim.setVisible(data != null && (can || rewards.claiming()));
			if (claim.visible()) {
				claim.loading(rewards.claiming());
			}
			float top = pictureTop();
			float merit = 23;
			int mpx = Math.round(c.px(merit));
			MeritIcon.draw(c, c.px(x + PAD + merit / 2), c.px(top + merit / 2), mpx, 0xFFFFFFFF);
			float tx = x + PAD + merit + Ds.S12;
			int reward = data == null ? 0 : can ? data.nextReward() : Math.max(rewards.claimedReward(), data.nextReward());
			plus.set(data == null ? "" : "+" + reward);
			float ph = DsType.lineHeight(DsType.HEADLINE);
			float ch = DsType.lineHeight(DsType.CAPTION);
			if (data != null) {
				float block = ph + ch;
				float by = top + (merit - block) / 2;
				DsPaint.text(c, plus, tx, by + ph / 2, Math.max(0, x + w - PAD - tx), DsTheme.TEXT);
				today.set(can ? "Merits today" : "Merits tomorrow");
				DsPaint.text(c, today, tx, by + ph + ch / 2, Math.max(0, x + w - PAD - tx), DsTheme.TEXT_3);
			}
			// The week (D4): seven cells (36 px at 1080p) with their day; the claimed ones in the accent, today outlined.
			float cellsY = top + merit + Ds.S12;
			float room = w - 2 * PAD;
			float cellGap = Ds.S4;
			float cell = Math.max(10, Math.min(18, (room - 6 * cellGap) / 7));
			int day = data == null ? 0 : ((Math.max(1, can ? data.nextDay() : data.streak()) - 1) % 7) + 1;
			int done = data == null ? 0 : can ? day - 1 : day;
			for (int i = 0; i < 7; i++) {
				float cx = x + PAD + i * (cell + cellGap);
				boolean claimed = i < done;
				boolean todayCell = i == done && can;
				int fillInk = claimed ? DsTheme.ACCENT : DsTheme.WELL;
				int edge = todayCell ? DsTheme.ACCENT : claimed ? 0 : DsTheme.LINE;
				DsPaint.surface(c, cx, cellsY, cell, cell, Ds.rControl(), fillInk, edge);
				DsPaint.textCentered(c, dayLines[i], cx + cell / 2, cellsY + cell / 2, cell, claimed ? DsTheme.ACCENT_INK : todayCell ? DsTheme.TEXT : DsTheme.TEXT_3);
			}
			if (data == null) {
				meta(switch (rewards.state()) {
					case LOADING -> "Checking today's reward...";
					case OFFLINE -> "Offline: rewards come back with the connection";
					case NO_ACCOUNT, STORE_ACCOUNT -> "Sign in with the Flint app for Merits";
					default -> "Check in each day for Merits";
				});
				return;
			}
			long next = data.nextClaimAt();
			if (next != resetFor) {
				resetFor = next;
				resetAt = next > 0 ? AT.format(Instant.ofEpochMilli(next).atZone(ZoneId.systemDefault())) : "";
			}
			if (day != metaDay || !resetAt.equals(metaReset)) {
				metaDay = day;
				metaReset = resetAt;
				longMeta.set("Day " + day + " of 7" + (resetAt.isEmpty() ? "" : " · resets daily at " + resetAt));
				shortMeta = "Day " + day + " of 7";
			}
			float right = textRight();
			meta(DsPaint.overflows(c, longMeta, Math.max(0, right - x - PAD)) ? shortMeta : longMeta.text());
		}


	}
}
