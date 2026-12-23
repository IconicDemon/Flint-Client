package com.flintclient.client.control.rshift.chat;

import com.flintclient.client.module.social.chat.ChatFiles;
import com.flintclient.client.module.social.chat.Screenshots;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsEmptyState;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * "Send a screenshot": the player's most recent screenshots as a short list (a 16:9 thumbnail, the file's name, when it was
 * taken and its size), newest first; a click hands the file to {@code onPick} (then {@code ChatFiles.send}). One over 5 MB is
 * listed but can't be picked (its tooltip says why). No screenshots: an empty state saying how to take one. The same on every
 * line (pure JDK folder reading). Kit tokens; popover or sheet content, {@link #WIDTH} wide.
 */
public final class ScreenshotPickerNode extends Node {
	/** The popover's width (340 px before the 12-20 type ramp; grown with it, plus the scroll gutter). */
	public static final float WIDTH = 224;
	public static final int MAX = 12;
	static final float THUMB_W = 40;
	static final float THUMB_H = 22.5F;
	/** The share of the screen's height the list may take before it scrolls (it opens above the composer). */
	static final float SCREEN_SHARE = 0.5F;
	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US);

	private final Consumer<Path> onPick;
	private List<Screenshots.Shot> shots = List.of();
	/** The folder's listing, read on a background thread (a big folder never stalls the game); null once its rows are in. */
	private java.util.concurrent.@org.jspecify.annotations.Nullable CompletableFuture<List<Screenshots.Shot>> loading;
	/** The rows, in a scroll: twelve of them are taller than a 720p screen's popover room. */
	private @org.jspecify.annotations.Nullable DsScroll scroll;

	public ScreenshotPickerNode(Consumer<Path> onPick) {
		this.onPick = onPick;
		java.util.concurrent.Executor background = ChatFiles.get().downloads();
		loading = java.util.concurrent.CompletableFuture.supplyAsync(() -> Screenshots.recent(MAX), background)
			.exceptionally(e -> List.of());
		// The rows come in on the game's thread between frames (never added while the popover paints), laid out before they show.
		var listing = loading;
		listing.thenAccept(found -> com.flintclient.client.platform.Services.onRenderThread(() -> {
			if (loading == listing) {
				loading = null;
				fill(found);
			}
		}));
		name("Send a screenshot");
	}

	/** The rows once the listing is in (the game's thread): the newest screenshots, or the empty state. */
	private void fill(List<Screenshots.Shot> found) {
		shots = found;
		if (shots.isEmpty()) {
			add(new DsEmptyState(null, "No screenshots yet", "Press F2 while playing to take one."));
		} else {
			ShotList list = new ShotList();
			for (Screenshots.Shot shot : shots) {
				list.add(new ShotRow(shot));
			}
			scroll = add(new DsScroll(list));
		}
		invalidate();
	}


	/** A row: the name over "when · size" with A's padding (56 px over a 40 px pair before the ramp), the thumbnail inside. */
	static float row() {
		return Math.max(THUMB_H + Ds.S8, DsType.lineHeight(DsType.LABEL) + DsType.lineHeight(DsType.CAPTION) + Ds.S20);
	}

	public boolean empty() {
		return loading == null && shots.isEmpty();
	}

	@Override
	public float prefWidth() {
		return WIDTH;
	}

	@Override
	public float prefHeight(float width) {
		if (loading != null) {
			// Listing the folder (a moment): the room of one row, so the popover doesn't jump far when the rows come in.
			return Ds.S8 * 2 + row();
		}
		if (shots.isEmpty()) {
			return childCount() == 0 ? 0 : child(0).prefHeight(width);
		}
		float full = Ds.S8 * 2 + shots.size() * row();
		KitScreen s = screen();
		if (s == null) {
			return full;
		}
		// At most a share of the screen (never under three rows): the rest scrolls.
		float most = Math.max(Ds.S8 * 2 + 3 * row(), s.uiHeight() * SCREEN_SHARE);
		return Math.min(full, most);
	}

	@Override
	protected void layout() {
		if (scroll == null) {
			if (childCount() > 0) {
				child(0).setBounds(x, y, w, child(0).prefHeight(w));
			}
			return;
		}
		scroll.setBounds(x + Ds.S4, y + Ds.S8, Math.max(0, w - Ds.S4), Math.max(0, h - 2 * Ds.S8));
	}

	/** The rows one under another, each {@link #row()} tall. */
	private static final class ShotList extends Node {
		@Override
		public float prefHeight(float width) {
			return childCount() * row();
		}

		@Override
		protected void layout() {
			float ry = y;
			for (int i = 0; i < childCount(); i++) {
				child(i).setBounds(x, ry, w, row());
				ry += row();
			}
		}
	}

	private final class ShotRow extends Pressable {
		private final Screenshots.Shot shot;
		private final TextLine name;
		private final TextLine meta;
		private ChatFiles.@org.jspecify.annotations.Nullable Picture thumb;
		private int thumbPx = -1;

		ShotRow(Screenshots.Shot shot) {
			super(null);
			this.shot = shot;
			this.name = new TextLine(DsType.LABEL, shot.name());
			String when = WHEN.format(Instant.ofEpochMilli(shot.modified()).atZone(ZoneId.systemDefault()));
			this.meta = new TextLine(DsType.CAPTION, when + " \u00B7 " + ChatFiles.size(shot.size()));
			setAction(() -> onPick.accept(shot.path()));
			if (shot.tooLarge()) {
				setDisabled(ChatFiles.errorText("too_large"));
			}
			name(shot.name());
		}

		@Override
		protected void paint(Canvas c) {
			boolean on = enabled();
			if (on && hover > 0) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.alpha(DsTheme.HOVER, hover), 0);
			}
			float tx = x + Ds.S4;
			float ty = y + (h - THUMB_H) / 2;
			int size = c.px(THUMB_W);
			ChatFiles.Picture pic = thumb;
			if (pic == null || thumbPx != size) {
				pic = ChatFiles.get().thumb(shot, size, c.px(THUMB_H));
				thumb = pic;
				thumbPx = size;
			}
			Texture tex = pic.texture();
			DsPaint.surface(c, tx, ty, THUMB_W, THUMB_H, Ds.rTag(), DsTheme.WELL, 0);
			if (tex != null) {
				// Covered by the picture, centred and fitted (screenshots are about 16:9).
				float s = Math.min((c.px(tx + THUMB_W) - c.px(tx)) / (float) pic.width(), (c.px(ty + THUMB_H) - c.px(ty)) / (float) pic.height());
				int pw = Math.round(pic.width() * s);
				int ph = Math.round(pic.height() * s);
				int px = c.px(tx) + (c.px(tx + THUMB_W) - c.px(tx) - pw) / 2;
				int py = c.px(ty) + (c.px(ty + THUMB_H) - c.px(ty) - ph) / 2;
				c.texture(tex, px, py, pw, ph, pic.width(), pic.height(), on ? 0xFFFFFFFF : 0x80FFFFFF);
			}
			float lx = tx + THUMB_W + Ds.S8;
			float maxW = x + w - Ds.S8 - lx;
			// The name over the meta line, the pair centred in the row.
			float lt = DsType.lineHeight(DsType.LABEL);
			float lb = DsType.lineHeight(DsType.CAPTION);
			float top = y + (h - lt - lb) / 2;
			DsPaint.text(c, name, lx, top + lt / 2, maxW, on ? DsTheme.TEXT : DsTheme.TEXT_4);
			DsPaint.text(c, meta, lx, top + lt + lb / 2, maxW, on ? DsTheme.TEXT_3 : DsTheme.TEXT_4);
			DsPaint.focusRing(c, x, y, w, h, Ds.rControl(), focus);
		}

		@Override
		public String narration() {
			return withReason(shot.name());
		}
	}
}
