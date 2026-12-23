package com.flintclient.client.render;

import com.flintclient.client.module.social.chat.EmojiData;
import com.flintclient.client.platform.Images;
import com.flintclient.client.platform.Texture;
import java.io.IOException;
import java.io.InputStream;
import org.jspecify.annotations.Nullable;

/**
 * The chat's colour emoji: Noto Emoji's 32 px pictures (Apache 2.0; META-INF/licenses/Apache-2.0-NotoEmoji.txt) packed by
 * tools/emoji_atlas into pages of 32 × 32 cells ({@code assets/flintclient/emoji/page<n>.png}). A page is read and decoded on
 * a thread of its own the first time one of its emoji is drawn, and uploaded as one texture on the next frame; until then the
 * emoji's place stays empty (a frame or two). Nothing is loaded by a game that never shows an emoji. Render thread.
 */
public final class EmojiAtlas {
	public static final int CELL = 32;
	public static final int GRID = 32;
	public static final int PER_PAGE = GRID * GRID;
	private static final int MAX_PAGES = 8;
	private static final Page[] PAGES = new Page[MAX_PAGES];

	private EmojiAtlas() {
	}

	private static final class Page {
		volatile @Nullable Pixels pixels;
		volatile boolean failed;
		@Nullable Texture texture;
		int width;
		int height;
	}

	/** The cell of an emoji as typed, or -1 when the atlas has no picture of it (it is then drawn as text). */
	public static int cell(String emoji) {
		return EmojiData.get().cell(emoji);
	}

	/**
	 * Draws emoji cell {@code cell} into the {@code size × size} pixel box at ({@code x}, {@code y}), at {@code alpha} (0-255).
	 * False when its page isn't ready yet (or can't be read): the place stays empty.
	 */
	public static boolean draw(Canvas canvas, int cell, int x, int y, int size, int alpha) {
		if (cell < 0 || size <= 0) {
			return false;
		}
		int index = cell / PER_PAGE;
		if (index >= MAX_PAGES) {
			return false;
		}
		Texture texture = texture(index);
		if (texture == null) {
			return false;
		}
		Page page = PAGES[index];
		int local = cell % PER_PAGE;
		int u = (local % GRID) * CELL;
		int v = (local / GRID) * CELL;
		if (v + CELL > page.height) {
			return false;
		}
		canvas.textureRegion(texture, x, y, size, size, u, v, CELL, CELL, page.width, page.height, (Math.max(0, Math.min(255, alpha)) << 24) | 0xFFFFFF);
		return true;
	}

	public static boolean draw(Canvas canvas, int cell, int x, int y, int size) {
		return draw(canvas, cell, x, y, size, 255);
	}

	/** Whether cell {@code cell}'s page is on the GPU (asks for it if not). */
	public static boolean ready(int cell) {
		return cell >= 0 && cell / PER_PAGE < MAX_PAGES && texture(cell / PER_PAGE) != null;
	}

	private static @Nullable Texture texture(int index) {
		Page page = PAGES[index];
		if (page == null) {
			page = new Page();
			PAGES[index] = page;
			load(index, page);
			return null;
		}
		if (page.texture == null) {
			Pixels ready = page.pixels;
			if (ready == null) {
				return null;
			}
			page.texture = Texture.upload("emoji/page" + index, ready.width(), ready.height(), ready.argb(), true);
			page.width = ready.width();
			page.height = ready.height();
			page.pixels = null;
		}
		return page.texture;
	}

	private static void load(int index, Page page) {
		Thread thread = new Thread(() -> {
			try (InputStream in = EmojiAtlas.class.getResourceAsStream("/assets/flintclient/emoji/page" + index + ".png")) {
				if (in == null) {
					page.failed = true;
					return;
				}
				Pixels decoded = Images.decode(in.readAllBytes());
				if (decoded == null) {
					page.failed = true;
				} else {
					page.pixels = decoded;
				}
			} catch (IOException | RuntimeException | OutOfMemoryError e) {
				page.failed = true;
			}
		}, "Flint emoji page " + index);
		thread.setDaemon(true);
		thread.start();
	}

	/** Frees the pages' textures (they load again when next drawn). Render thread. */
	public static void release() {
		for (int i = 0; i < MAX_PAGES; i++) {
			Page page = PAGES[i];
			if (page != null && page.texture != null) {
				page.texture.release();
			}
			PAGES[i] = null;
		}
	}
}
