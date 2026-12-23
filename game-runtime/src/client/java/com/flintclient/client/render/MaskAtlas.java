package com.flintclient.client.render;

import com.flintclient.client.graphics.GpuResourceTracker;
import com.flintclient.client.platform.AtlasImage;
import com.flintclient.client.platform.GlyphRaster;
import com.flintclient.client.platform.Texture;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * One small texture holding every antialiased shape the Flint screens draw at the current GUI scale:
 * quarter discs for rounded corners, icons and the Flint mark. Shapes are white with coverage in alpha
 * (tinted when drawn), except the mark, which keeps its own colours.
 *
 * <p>Each shape is rasterised once and cached. With batching (the {@code atlasBatching} module), a shape
 * a frame asks for that isn't in the texture yet is written into free space in the atlas image, and the
 * changed rows are uploaded once, by {@link #endFrame()} at the end of the Flint screen's drawing. Screens
 * only collect the GUI's draws; Minecraft draws them afterwards ({@code GameRenderer.render} runs
 * {@code GuiRenderer} after {@code Gui.extractRenderState}, on this thread), so the upload lands before
 * anything samples the texture and a new shape shows in the frame that first asks for it. Shapes already
 * in the texture never move or change, so draws collected earlier in the frame are unaffected. A new
 * texture is only made when the atlas grows or is repacked (see {@link AtlasLayout}). A lookup outside a
 * Flint frame uploads straight away.
 *
 * <p>Without batching, a new texture (with a new id) is built from all cached shapes straight away
 * whenever a frame asks for a shape that isn't in it yet, so nothing is skipped. Either way, textures
 * replaced during a frame are released at the start of the next one, after the frame that used them has
 * been drawn.
 */
public final class MaskAtlas {
	/** A region of a texture, in pixels. */
	public record Entry(Texture texture, int u, int v, int width, int height, int textureWidth, int textureHeight) {
	}

	private record Key(String kind, int size, Object detail) {
	}

	private record Size(int height, int radius) {
	}

	private record Ring(int height, int radius, int border) {
	}

	private record Shape(int width, int height, int[] argb) {
	}

	/** A menu block as drawn at rest ({@link #block}): its size, edges and colours. */
	private record BlockKey(int w, int h, int r, int b, int band, int ring, int edgeTop, int edgeLow, int fillTop, int fillBottom,
		int light) {
	}

	/** Settled blocks, each its own small texture, the least recently drawn dropped past {@link #BLOCKS_KEPT}. */
	private final LinkedHashMap<BlockKey, Entry> blocks = new LinkedHashMap<>(16, 0.75F, true);
	private static final int BLOCKS_KEPT = 64;
	/** Blocks being rasterised on a worker (a few at a time); until one is ready it draws as separate pieces, as before. */
	private final Map<BlockKey, java.util.concurrent.CompletableFuture<int[]>> blocksPending = new HashMap<>();
	private static final int BLOCKS_PENDING = 8;

	/** A replaced texture waiting to be freed, with its size for the GPU resource count. */
	private record Retired(Texture texture, long bytes) {
	}

	private static final MaskAtlas INSTANCE = new MaskAtlas();
	private static final int MAX_WIDTH = 2048;

	/**
	 * Shapes rasterised ahead on Flint's warm-up thread ({@link #deferMissing}: a screen painted out of sight, see
	 * {@code control.rshift.MenuRehearsal}), by packed key, until {@link #adoptPrepared} or a frame that asks for one adds it
	 * (shapes are pure functions of their key, so one made ahead is the very one a frame would make).
	 */
	private final java.util.concurrent.ConcurrentHashMap<Long, Shape> prepared = new java.util.concurrent.ConcurrentHashMap<>();
	/** Keys being rasterised on the warm-up thread. */
	private final java.util.Set<Long> preparing = java.util.concurrent.ConcurrentHashMap.newKeySet();
	/** At most this many shapes wait made ahead (a bound on the memory they hold; a menu's shapes are a few dozen). */
	private static final int PREPARED_MAX = 512;
	/**
	 * The shapes the atlas held when it was last released ({@link #release}: a world joined), made again on the warm-up thread:
	 * a menu opened in the world before it was readied there adds them without rasterising any (QA 12-21: its first frame
	 * right after a join rasterised every shape of it). Taken by {@link #add}, or moved to {@link #prepared} by a silent paint.
	 */
	private final java.util.concurrent.ConcurrentHashMap<Long, Shape> kept = new java.util.concurrent.ConcurrentHashMap<>();
	/** Bumped as {@link #kept} is dropped: a shape still being made for an older one isn't kept. */
	private volatile int keptGeneration;
	/**
	 * While shapes made ahead are added ({@link #adoptPrepared}), the rows waiting for the end-of-frame upload stop the step at
	 * about this many bytes (a quarter of a megabyte: well under a millisecond's upload on a slow card).
	 */
	private static final long ADOPT_UPLOAD_BYTES = 256L * 1024L;
	/** While on (and only while the frame is silent): a shape not in the atlas isn't rasterised here; see {@link #deferMissing}. */
	private boolean deferring;
	/** Shapes a deferring lookup sent to the warm-up thread since {@link #deferMissing} was switched on. */
	private int deferred;
	/** Counts releases and GUI scale changes (everything cached went): a screen readied before one is to be readied again. */
	private int generation;
	private final Map<Key, Shape> shapes = new LinkedHashMap<>();
	private final Map<Key, Entry> entries = new HashMap<>();
	private final List<Retired> retired = new ArrayList<>();
	private final AtlasLayout layout = new AtlasLayout();
	private Texture current;
	private long currentBytes;
	/** The batched atlas's texture and the CPU copy new shapes are written into. */
	private @Nullable AtlasImage texture;
	private boolean batching;
	/** Between {@link #beginFrame} and {@link #endFrame}: new shapes wait for the end-of-frame upload. */
	private boolean framing;
	private int version;
	private int scale = -1;

	private MaskAtlas() {
	}

	public static MaskAtlas get() {
		return INSTANCE;
	}

	/**
	 * Batches new shapes into one upload per frame (the {@code atlasBatching} module). Set once at start-up,
	 * before anything is drawn.
	 */
	public static void useBatching(boolean on) {
		INSTANCE.batching = on;
	}

	/** Called at the start of every Flint frame: frees replaced textures and resets on a GUI scale change. */
	public void beginFrame(int guiScale) {
		freeRetired();
		if (guiScale != scale) {
			if (scale != -1) {
				// Other sizes from now on: what was kept from a release is never asked for.
				dropKept();
			}
			scale = guiScale;
			generation++;
			dropBlocks();
			shapes.clear();
			entries.clear();
			layout.clear();
			texture = null;
			retireCurrent();
		}
		if (batching) {
			// A frame that drew without reaching endFrame still gets its new shapes uploaded.
			flush();
			layout.nextFrame();
			framing = true;
		}
	}

	/** Called when a Flint screen has finished drawing: uploads the shapes this frame added, in one write. */
	public void endFrame() {
		if (framing) {
			flush();
			framing = false;
		}
	}

	/**
	 * Batches new shapes again after an {@link #endFrame} earlier in the same frame (the HUD ends its part
	 * before a Flint screen draws). Unlike {@link #beginFrame} it frees nothing: draws collected earlier in
	 * this frame may still use every texture. The next {@link #endFrame} uploads what was added. Without
	 * batching it does nothing (new shapes are uploaded straight away).
	 */
	public void resumeFrame() {
		if (batching) {
			framing = true;
		}
	}

	/**
	 * Uploads the shapes added so far in this frame now, and goes on batching. For an engine that draws as it goes (1.8.9's
	 * immediate mode draws a batch the moment it ends): its draws need their shapes in the texture before they are drawn, not
	 * at the end of the frame. Cheap when nothing is new.
	 */
	public void uploadPending() {
		if (framing && layout.dirty()) {
			flush();
		}
	}

	/** Between a begin (or resume) and the end of a frame part: new shapes wait for {@link #endFrame}. */
	boolean framing() {
		return framing;
	}

	/**
	 * Frees the texture, its image and every cached shape (the {@code menuResources} module, when a world is
	 * joined). The next Flint frame builds them again. Render thread.
	 */
	public void release() {
		generation++;
		// Shapes are pure functions of their keys: what the atlas held is made again on the warm-up thread, so a menu opened in
		// the world adds its shapes without rasterising them (at most the atlas's own shapes; what was made ahead stays too).
		long[] held = new long[layout.size()];
		int n = 0;
		for (AtlasLayout.Slot slot : layout.slots()) {
			if (n < held.length) {
				held[n++] = slot.key;
			}
		}
		keepAhead(held, n);
		dropBlocks();
		// The current texture goes last, as it always has.
		retireCurrent();
		freeRetired();
		texture = null;
		shapes.clear();
		entries.clear();
		layout.clear();
		framing = false;
		scale = -1;
	}

	// ---------- made ahead (MenuRehearsal) ----------

	/**
	 * While {@code on} (a silent frame only: {@code Frame.silent}), a shape the atlas hasn't got is not rasterised on this
	 * thread: it is made on Flint's warm-up thread and a stand-in of its size is returned for the silent drawing, so a screen
	 * painted out of sight costs the render thread no rasterising; {@link #adoptPrepared} adds the shapes later, a few at a
	 * time. A block picture ({@link #block}) is made on a worker either way. Render thread.
	 */
	public void deferMissing(boolean on) {
		deferring = on;
		if (on) {
			deferred = 0;
		}
	}

	/** Shapes sent to the warm-up thread since deferring was switched on (0: everything the paint asked for was there). */
	public int deferred() {
		return deferred;
	}

	/** Releases and GUI scale changes so far: when it changes, everything a screen was readied with is gone. */
	public int generation() {
		return generation;
	}

	/** Whether shapes or block pictures are still being made off the render thread, or made and not yet added. */
	public boolean pendingAhead() {
		if (!preparing.isEmpty() || !prepared.isEmpty()) {
			return true;
		}
		return !blocksPending.isEmpty();
	}

	/**
	 * Adds shapes made ahead, and block pictures made on a worker, to the atlas until {@code budgetNanos} have gone (at least
	 * one): what a screen's first opening would otherwise add in its own frame. Inside a Flint frame (the upload is batched to
	 * its end, as a frame's new shapes are). Returns how many are still waiting (being made, or made and not added). Render thread.
	 */
	public int adoptPrepared(long budgetNanos) {
		long start = System.nanoTime();
		if (batching) {
			for (var it = prepared.keySet().iterator(); it.hasNext(); ) {
				long key = it.next();
				if (layout.get(key) == null) {
					int textures = version;
					add(key);
					// A new texture (the atlas grew or was repacked: made and, at the frame's end, uploaded whole) is a step's whole
					// share, and so are rows enough for a long upload: the rest waits for the next step.
					if (version != textures || pendingUploadBytes() >= ADOPT_UPLOAD_BYTES) {
						return prepared.size() + preparing.size() + blocksPending.size();
					}
				} else {
					it.remove();
				}
				if (System.nanoTime() - start >= budgetNanos) {
					return prepared.size() + preparing.size() + blocksPending.size();
				}
			}
		}
		for (var it = blocksPending.entrySet().iterator(); it.hasNext(); ) {
			var pending = it.next();
			if (!pending.getValue().isDone()) {
				continue;
			}
			it.remove();
			try {
				adoptBlock(pending.getKey(), pending.getValue().join());
			} catch (RuntimeException failedJob) {
				// Made the usual way when next asked for.
			}
			if (System.nanoTime() - start >= budgetNanos) {
				break;
			}
		}
		return prepared.size() + preparing.size() + blocksPending.size();
	}

	/** The bytes the end-of-frame upload sends for the rows added so far (0 with none). */
	private long pendingUploadBytes() {
		return layout.dirty() ? (long) (layout.dirtyBottom() - layout.dirtyTop()) * layout.width() * 4L : 0L;
	}

	/** Makes {@code keys[0..n)} again on the warm-up thread into {@link #kept} (what was kept before is dropped). Render thread. */
	private void keepAhead(long[] keys, int n) {
		dropKept();
		if (n == 0) {
			return;
		}
		int keeping = keptGeneration;
		long[] todo = java.util.Arrays.copyOf(keys, Math.min(n, PREPARED_MAX));
		com.flintclient.client.platform.Services.warmUp(() -> {
			for (long key : todo) {
				if (keptGeneration != keeping) {
					return;
				}
				try {
					kept.put(key, rasterisePacked(key));
				} catch (Throwable e) {
					// Rasterised the usual way when a frame asks for it.
				}
			}
		});
	}

	private void dropKept() {
		keptGeneration++;
		kept.clear();
	}

	/** Sends {@code key}'s shape to the warm-up thread (once), for {@link #adoptPrepared}. */
	private void prepareAhead(long key) {
		if (prepared.size() >= PREPARED_MAX || !preparing.add(key)) {
			return;
		}
		deferred++;
		com.flintclient.client.platform.Services.warmUp(() -> {
			try {
				prepared.put(key, rasterisePacked(key));
			} catch (Throwable e) {
				// Rasterised the usual way when a frame asks for it.
			} finally {
				preparing.remove(key);
			}
		});
	}

	/** A stand-in for {@code key}'s shape at its size, for a silent frame only (nothing samples it). */
	private Entry standIn(long key) {
		int a = MaskKey.a(key);
		int w = a;
		int h = a;
		switch (MaskKey.kind(key)) {
			case MaskKey.ROUND_RECT, MaskKey.RING -> h = MaskKey.b(key);
			case MaskKey.MARK -> w = markWidth(a);
			default -> {
			}
		}
		return new Entry(current, 0, 0, w, h, Math.max(1, layout.width()), Math.max(1, layout.height()));
	}

	private void dropBlocks() {
		blocksPending.clear(); // pictures still being made are for the old size: they are dropped when done
		for (Entry e : blocks.values()) {
			retired.add(new Retired(e.texture(), GpuResourceTracker.rgba8(e.width(), e.height())));
		}
		blocks.clear();
	}

	/**
	 * A menu block at rest as one image, made once: what {@code MenuStyle.block} draws as up to three rounded gradients and a
	 * ring (about 21 draws, each a GUI element Minecraft allocates and sorts every frame) composited into one picture of the
	 * same pixels, drawn as one quad. {@code ring} &gt; 0: an outline of that colour {@code b} px wide under a see-through fill
	 * (the fill's edge layer is then skipped); otherwise the edge gradient fills the whole block under the inset fill. The
	 * top light is a {@code band} px gradient from {@code light} to clear, inset like the fill.
	 */
	public @Nullable Entry block(int w, int h, int r, int b, int band, int ring, int edgeTop, int edgeLow, int fillTop, int fillBottom,
		int light) {
		BlockKey key = new BlockKey(w, h, r, b, band, ring, edgeTop, edgeLow, fillTop, fillBottom, light);
		Entry e = blocks.get(key);
		if (e != null) {
			return e;
		}
		// Made on a worker (a big block is a few milliseconds of arithmetic: a menu's first opening made dozens on the render
		// thread); null until it is ready, and the caller draws the block as before meanwhile.
		java.util.concurrent.CompletableFuture<int[]> pending = blocksPending.get(key);
		if (pending == null) {
			if (blocksPending.size() < BLOCKS_PENDING) {
				java.util.concurrent.CompletableFuture<int[]> job = new java.util.concurrent.CompletableFuture<>();
				blocksPending.put(key, job);
				com.flintclient.client.platform.Services.background(() -> {
					try {
						job.complete(blockPixels(key));
					} catch (Throwable t) {
						job.completeExceptionally(t);
					}
				});
			}
			return null;
		}
		if (!pending.isDone()) {
			return null;
		}
		blocksPending.remove(key);
		int[] argb;
		try {
			argb = pending.join();
		} catch (RuntimeException failedJob) {
			return null;
		}
		return adoptBlock(key, argb);
	}

	/** A finished block picture into a texture of its own, kept with the settled blocks. */
	private Entry adoptBlock(BlockKey key, int[] argb) {
		long began = System.nanoTime();
		try {
			return adoptBlockNow(key, argb);
		} finally {
			com.flintclient.client.ui.kit.OpenCost.atlasTexture(System.nanoTime() - began);
		}
	}

	private Entry adoptBlockNow(BlockKey key, int[] argb) {
		int w = key.w();
		int h = key.h();
		AtlasImage image = new AtlasImage(w, h);
		for (int py = 0; py < h; py++) {
			for (int px = 0; px < w; px++) {
				int c = argb[py * w + px];
				if (c != 0) {
					image.setPixel(px, py, c);
				}
			}
		}
		Texture texture = image.register("dynamic/mask_block_" + (++version));
		image.upload(0, h);
		GpuResourceTracker.get().register(GpuResourceTracker.Kind.ATLAS, GpuResourceTracker.rgba8(w, h));
		Entry e = new Entry(texture, 0, 0, w, h, w, h);
		blocks.put(key, e);
		if (blocks.size() > BLOCKS_KEPT) {
			var eldest = blocks.entrySet().iterator();
			Entry gone = eldest.next().getValue();
			eldest.remove();
			// Draws collected this frame may still use it: freed at the next frame's start, as replaced atlases are.
			retired.add(new Retired(gone.texture(), GpuResourceTracker.rgba8(gone.width(), gone.height())));
		}
		return e;
	}

	/** The block's pixels: each layer as the GPU blends it (source over), composited in order (straight alpha out). */
	private static int[] blockPixels(BlockKey k) {
		int w = k.w;
		int h = k.h;
		float[] rr = new float[w * h];
		float[] gg = new float[w * h];
		float[] bb = new float[w * h];
		float[] aa = new float[w * h];
		int r = Math.max(0, Math.min(k.r, Math.min(w, h) / 2));
		if (k.ring != 0) {
			// The outline (Canvas.ring's mask: the outer rounded rectangle less the inner one).
			for (int py = 0; py < h; py++) {
				for (int px = 0; px < w; px++) {
					float outer = Sdf.coverage(roundRectDistance(px + 0.5F, py + 0.5F, w, h, r));
					float inner = Sdf.coverage(roundRectDistance(px + 0.5F - k.b, py + 0.5F - k.b, w - 2 * k.b, h - 2 * k.b, Math.max(0, r - k.b)));
					over(rr, gg, bb, aa, py * w + px, k.ring, Math.max(0, outer - inner));
				}
			}
		} else {
			layer(rr, gg, bb, aa, w, 0, 0, w, h, r, k.edgeTop, k.edgeLow);
		}
		int ib = k.b;
		int ir = Math.max(0, r - ib);
		layer(rr, gg, bb, aa, w, ib, ib, w - 2 * ib, h - 2 * ib, ir, k.fillTop, k.fillBottom);
		if (k.band > 0) {
			layer(rr, gg, bb, aa, w, ib, ib, w - 2 * ib, k.band, ir, k.light, k.light & 0x00FFFFFF);
		}
		int[] out = new int[w * h];
		for (int i = 0; i < out.length; i++) {
			float a = aa[i];
			if (a <= 0.0F) {
				continue;
			}
			out[i] = (Math.round(a * 255) << 24) | (Math.round(rr[i] / a * 255) << 16) | (Math.round(gg[i] / a * 255) << 8)
				| Math.round(bb[i] / a * 255);
		}
		return out;
	}

	/**
	 * One rounded vertical gradient (Canvas.roundGradient: the middle and sides as gradients, each corner one colour at its
	 * middle height, rounded by the same coverage as the corner masks) over the pixels so far, premultiplied.
	 */
	private static void layer(float[] rr, float[] gg, float[] bb, float[] aa, int stride, int x0, int y0, int w, int h, int r,
		int top, int bottom) {
		if (w <= 0 || h <= 0) {
			return;
		}
		r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
		int cornerTop = Palette.lerp(top, bottom, r / 2.0F / h);
		int cornerBottom = Palette.lerp(top, bottom, (h - r / 2.0F) / h);
		for (int py = 0; py < h; py++) {
			int row = Palette.lerp(top, bottom, (py + 0.5F) / h);
			for (int px = 0; px < w; px++) {
				boolean cornerX = px < r || px >= w - r;
				boolean cornerY = py < r || py >= h - r;
				int color = cornerX && cornerY ? (py < r ? cornerTop : cornerBottom) : row;
				float coverage = cornerX && cornerY ? Sdf.coverage(roundRectDistance(px + 0.5F, py + 0.5F, w, h, r)) : 1.0F;
				over(rr, gg, bb, aa, (y0 + py) * stride + x0 + px, color, coverage);
			}
		}
	}

	private static void over(float[] rr, float[] gg, float[] bb, float[] aa, int i, int argb, float coverage) {
		float a = (argb >>> 24) / 255.0F * coverage;
		if (a <= 0.0F) {
			return;
		}
		float keep = 1 - a;
		rr[i] = ((argb >> 16) & 255) / 255.0F * a + rr[i] * keep;
		gg[i] = ((argb >> 8) & 255) / 255.0F * a + gg[i] * keep;
		bb[i] = (argb & 255) / 255.0F * a + bb[i] * keep;
		aa[i] = a + aa[i] * keep;
	}

	/** A quarter disc of radius {@code radius} px (the top-left corner of a rounded rectangle). */
	public Entry corner(int radius) {
		return batching ? find(MaskKey.of(MaskKey.CORNER, radius, 0, 0, 0)) : lookup(new Key("corner", radius, null));
	}

	/** The outside of a quarter disc: drawn over a square corner in the surrounding colour, it rounds it. */
	public Entry notch(int radius) {
		return batching ? find(MaskKey.of(MaskKey.NOTCH, radius, 0, 0, 0)) : lookup(new Key("notch", radius, null));
	}

	/** A whole rounded rectangle at its exact pixel size (one quad instead of corners and fills). */
	public Entry roundRect(int width, int height, int radius) {
		return batching ? find(MaskKey.of(MaskKey.ROUND_RECT, width, height, radius, 0)) : lookup(new Key("rrect", width, new Size(height, radius)));
	}

	/** The border of a rounded rectangle ({@code border} px wide) at its exact pixel size. */
	public Entry ring(int width, int height, int radius, int border) {
		return batching ? find(MaskKey.of(MaskKey.RING, width, height, radius, border)) : lookup(new Key("ring", width, new Ring(height, radius, border)));
	}

	/** A quarter of a {@code border}-px ring of outer radius {@code radius} (for large outlines). */
	public Entry ringCorner(int radius, int border) {
		return batching ? find(MaskKey.of(MaskKey.RING_CORNER, radius, 0, 0, border)) : lookup(new Key("ringcorner", radius, border));
	}

	public Entry icon(Icon icon, int sizePx) {
		return batching ? find(MaskKey.of(MaskKey.ICON, sizePx, icon.ordinal(), 0, 0)) : lookup(new Key("icon", sizePx, icon));
	}

	/**
	 * A solid icon. It shares the ICON kind with the line icons ({@code c} = 1 marks the solid set, which
	 * line icons never use), so the packed key layout and its free kind stay as they are.
	 */
	public Entry filledIcon(FilledIcon icon, int sizePx) {
		return batching ? find(MaskKey.of(MaskKey.ICON, sizePx, icon.ordinal(), 1, 0)) : lookup(new Key("filled", sizePx, icon));
	}

	/** A mod card's line icon ({@link CardIcons}): the ICON kind with {@code c} = 2. */
	public Entry cardIcon(int index, int sizePx) {
		return batching ? find(MaskKey.of(MaskKey.ICON, sizePx, index, 2, 0)) : lookup(new Key("card", sizePx, index));
	}

	/** A Font Awesome Solid glyph, one em of {@code sizePx} ({@link GlyphRaster}): the ICON kind with {@code c} = 3. */
	public Entry glyph(int codepoint, int sizePx) {
		return batching ? find(MaskKey.of(MaskKey.ICON, sizePx, codepoint, 3, 0)) : lookup(new Key("glyph", sizePx, codepoint));
	}

	/**
	 * A Font Awesome Solid glyph as {@link #glyph}, but its ink centred in the {@code sizePx} square both ways (an icon on its own
	 * in a tile sits in the tile's optical middle, whatever its shape): the ICON kind with {@code c} = 4.
	 */
	public Entry centredGlyph(int codepoint, int sizePx) {
		return batching ? find(MaskKey.of(MaskKey.ICON, sizePx, codepoint, 4, 0)) : lookup(new Key("glyphc", sizePx, codepoint));
	}

	/** The Flint mark, {@code heightPx} tall, in its own colours. */
	public Entry mark(int heightPx) {
		return mark(heightPx, false);
	}

	/**
	 * The Flint mark rasterised from the brand vector at exactly {@code heightPx} device pixels ({@link #markWidth} wide), one texel
	 * a pixel, cached per size and theme; {@code creamCore}: its core in the brand's cream whatever the theme (the title's lockup
	 * over its dark night scene), else the theme's own core (ink on a light theme).
	 */
	public Entry mark(int heightPx, boolean creamCore) {
		int theme = markTheme(creamCore);
		return batching ? find(MaskKey.of(MaskKey.MARK, heightPx, theme, 0, 0)) : lookup(new Key("mark", heightPx, theme));
	}

	public static int markWidth(int heightPx) {
		return Math.round(heightPx * Logo.ASPECT);
	}

	private Entry lookup(Key key) {
		Entry entry = entries.get(key);
		if (entry != null) {
			return entry;
		}
		long began = System.nanoTime();
		shapes.computeIfAbsent(key, MaskAtlas::rasterise);
		rebuild();
		com.flintclient.client.ui.kit.OpenCost.shape(System.nanoTime() - began);
		return entries.get(key);
	}

	private void rebuild() {
		int atlasWidth = 256;
		for (Shape shape : shapes.values()) {
			atlasWidth = Math.max(atlasWidth, Math.min(MAX_WIDTH, shape.width + 2));
		}
		// Shelf packing with a one-pixel gap so neighbouring shapes never bleed into each other.
		int x = 1;
		int y = 1;
		int row = 0;
		Map<Key, int[]> at = new LinkedHashMap<>();
		for (Map.Entry<Key, Shape> e : shapes.entrySet()) {
			Shape shape = e.getValue();
			if (x + shape.width + 1 > atlasWidth) {
				x = 1;
				y += row + 1;
				row = 0;
			}
			at.put(e.getKey(), new int[] {x, y});
			x += shape.width + 1;
			row = Math.max(row, shape.height);
		}
		int atlasHeight = y + row + 1;
		AtlasImage image = new AtlasImage(atlasWidth, atlasHeight);
		String path = "dynamic/mask_atlas_" + (++version);
		entries.clear();
		List<Map.Entry<Key, int[]>> placed = new ArrayList<>(at.entrySet());
		for (Map.Entry<Key, int[]> e : placed) {
			Shape shape = shapes.get(e.getKey());
			int u = e.getValue()[0];
			int v = e.getValue()[1];
			for (int py = 0; py < shape.height; py++) {
				for (int px = 0; px < shape.width; px++) {
					int argb = shape.argb[py * shape.width + px];
					if (argb != 0) {
						image.setPixel(u + px, v + py, argb);
					}
				}
			}
		}
		image.upload(0, atlasHeight);
		Texture registered = image.register(path);
		for (Map.Entry<Key, int[]> e : placed) {
			Shape shape = shapes.get(e.getKey());
			entries.put(e.getKey(), new Entry(registered, e.getValue()[0], e.getValue()[1], shape.width, shape.height, atlasWidth, atlasHeight));
		}
		makeCurrent(registered, GpuResourceTracker.rgba8(atlasWidth, atlasHeight));
	}

	/** {@code texture} was just registered ({@code bytes} big): it becomes current, and the one before is freed next frame. */
	private void makeCurrent(Texture texture, long bytes) {
		GpuResourceTracker.get().register(GpuResourceTracker.Kind.ATLAS, bytes);
		retireCurrent();
		current = texture;
		currentBytes = bytes;
	}

	private void retireCurrent() {
		if (current != null) {
			retired.add(new Retired(current, currentBytes));
			current = null;
		}
	}

	/** Frees the textures replaced so far (an index loop: this runs every frame and allocates nothing). */
	private void freeRetired() {
		for (int i = 0; i < retired.size(); i++) {
			Retired old = retired.get(i);
			old.texture().release();
			GpuResourceTracker.get().release(GpuResourceTracker.Kind.ATLAS, old.bytes());
		}
		retired.clear();
	}

	// ---------- batched path ----------

	private Entry find(long key) {
		AtlasLayout.Slot slot = layout.get(key);
		if (slot != null) {
			return slot.entry;
		}
		if (deferring && com.flintclient.client.platform.Frame.silent()) {
			// Painted out of sight: nothing is rasterised or added here (an add can grow the texture, a step of its own), only asked
			// for: made on the warm-up thread, or taken from what a release kept, and added by adoptPrepared.
			Shape kept = this.kept.get(key);
			if (kept != null) {
				if (prepared.size() < PREPARED_MAX) {
					this.kept.remove(key);
					if (prepared.putIfAbsent(key, kept) == null) {
						deferred++;
					}
				}
			} else if (!prepared.containsKey(key)) {
				prepareAhead(key);
			}
			return standIn(key);
		}
		return add(key);
	}

	private Entry add(long key) {
		long began = System.nanoTime();
		Shape shape = prepared.remove(key);
		if (shape == null) {
			shape = kept.remove(key);
		}
		boolean ready = shape != null;
		if (shape == null) {
			shape = rasterisePacked(key);
		}
		// Rows written this frame but not uploaded yet: the current texture still needs them if it's replaced.
		int pendingTop = layout.dirtyTop();
		int pendingBottom = layout.dirtyBottom();
		int usedBefore = layout.usedHeight();
		AtlasLayout.Change change = layout.add(key, shape.width, shape.height);
		long replacing = 0;
		if (change != AtlasLayout.Change.NONE) {
			long at = System.nanoTime();
			replaceTexture(change, pendingTop, pendingBottom, usedBefore);
			replacing = System.nanoTime() - at;
			com.flintclient.client.ui.kit.OpenCost.atlasTexture(replacing);
		}
		AtlasLayout.Slot slot = layout.get(key);
		AtlasImage pixels = texture;
		for (int py = 0; py < shape.height; py++) {
			for (int px = 0; px < shape.width; px++) {
				int argb = shape.argb[py * shape.width + px];
				if (argb != 0) {
					pixels.setPixel(slot.u + px, slot.v + py, argb);
				}
			}
		}
		slot.entry = new Entry(current, slot.u, slot.v, shape.width, shape.height, layout.width(), layout.height());
		long took = System.nanoTime() - began - replacing;
		if (ready) {
			com.flintclient.client.ui.kit.OpenCost.shapeReady(took);
		} else {
			com.flintclient.client.ui.kit.OpenCost.shape(took);
		}
		if (!framing) {
			flush();
		}
		return slot.entry;
	}

	/** Moves to a new texture of the layout's size, carrying the kept shapes' pixels over from the old one. */
	private void replaceTexture(AtlasLayout.Change change, int pendingTop, int pendingBottom, int usedBefore) {
		AtlasImage old = texture;
		// Draws already collected this frame sample the old texture, so it gets its pending rows first.
		if (old != null && pendingBottom > pendingTop) {
			upload(old, pendingTop, pendingBottom);
		}
		// Created without an upload: the end-of-frame flush uploads the used rows once.
		AtlasImage next = new AtlasImage(layout.width(), layout.height());
		if (old != null) {
			if (change == AtlasLayout.Change.GROWN) {
				next.copyRows(old, usedBefore);
			} else {
				for (AtlasLayout.Slot slot : layout.slots()) {
					if (slot.fromU >= 0) {
						next.copyRect(old, slot.fromU, slot.fromV, slot.u, slot.v, slot.width, slot.height);
					}
				}
			}
		}
		Texture registered = next.register("dynamic/mask_atlas_" + (++version));
		makeCurrent(registered, GpuResourceTracker.rgba8(layout.width(), layout.height()));
		texture = next;
		for (AtlasLayout.Slot slot : layout.slots()) {
			slot.entry = new Entry(registered, slot.u, slot.v, slot.width, slot.height, layout.width(), layout.height());
		}
	}

	private void flush() {
		if (texture != null && layout.dirty()) {
			long began = System.nanoTime();
			upload(texture, layout.dirtyTop(), layout.dirtyBottom());
			com.flintclient.client.ui.kit.OpenCost.upload(System.nanoTime() - began);
		}
		layout.clean();
	}

	/** Uploads rows [top, bottom) of an atlas image in one write. */
	private static void upload(AtlasImage texture, int top, int bottom) {
		texture.upload(top, bottom);
	}

	/** Without batching: the shape for a record key (the original path). */
	private static Shape rasterise(Key key) {
		return switch (key.kind) {
			case "corner" -> cornerPixels(key.size);
			case "rrect" -> {
				Size size = (Size) key.detail;
				yield roundRectPixels(key.size, size.height(), size.radius());
			}
			case "ring" -> {
				Ring ring = (Ring) key.detail;
				yield ringPixels(key.size, ring.height(), ring.radius(), ring.border());
			}
			case "ringcorner" -> ringCornerPixels(key.size, (Integer) key.detail);
			case "notch" -> notchPixels(key.size);
			case "icon" -> iconPixels((Icon) key.detail, key.size);
			case "filled" -> filledPixels((FilledIcon) key.detail, key.size);
			case "card" -> cardPixels((Integer) key.detail, key.size);
			case "glyph" -> new Shape(key.size, key.size, GlyphRaster.pixels((Integer) key.detail, key.size));
			case "glyphc" -> new Shape(key.size, key.size, centred(GlyphRaster.pixels((Integer) key.detail, key.size), key.size));
			case "mark" -> markPixels(key.size, key.detail instanceof Integer theme ? theme : 0);
			default -> throw new IllegalArgumentException("Unknown mask " + key.kind);
		};
	}

	/** With batching: the shape for a packed key. */
	private static Shape rasterisePacked(long key) {
		int a = MaskKey.a(key);
		return switch (MaskKey.kind(key)) {
			case MaskKey.CORNER -> cornerPixels(a);
			case MaskKey.NOTCH -> notchPixels(a);
			case MaskKey.ROUND_RECT -> roundRectPixels(a, MaskKey.b(key), MaskKey.c(key));
			case MaskKey.RING -> ringPixels(a, MaskKey.b(key), MaskKey.c(key), MaskKey.d(key));
			case MaskKey.RING_CORNER -> ringCornerPixels(a, MaskKey.d(key));
			case MaskKey.ICON -> switch (MaskKey.c(key)) {
				case 0 -> iconPixels(Icon.values()[MaskKey.b(key)], a);
				case 1 -> filledPixels(FilledIcon.values()[MaskKey.b(key)], a);
				case 3 -> new Shape(a, a, GlyphRaster.pixels(MaskKey.b(key), a));
				case 4 -> new Shape(a, a, centred(GlyphRaster.pixels(MaskKey.b(key), a), a));
				default -> cardPixels(MaskKey.b(key), a);
			};
			case MaskKey.MARK -> markPixels(a, MaskKey.b(key));
			default -> throw new IllegalArgumentException("Unknown mask kind " + MaskKey.kind(key));
		};
	}

	/**
	 * A {@code size} square mask with its ink (every pixel with any coverage) moved by whole pixels so its box sits in the
	 * middle both ways (an odd pixel left over goes right and down); the coverage itself is kept, so its edges stay as smooth
	 * as drawn. All clear stays all clear. Pure.
	 */
	static int[] centred(int[] argb, int size) {
		int left = size;
		int top = size;
		int right = -1;
		int bottom = -1;
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				if ((argb[y * size + x] >>> 24) != 0) {
					left = Math.min(left, x);
					right = Math.max(right, x);
					top = Math.min(top, y);
					bottom = Math.max(bottom, y);
				}
			}
		}
		if (right < 0) {
			return argb;
		}
		int dx = (size - (right - left + 1) + 1) / 2 - left;
		int dy = (size - (bottom - top + 1) + 1) / 2 - top;
		if (dx == 0 && dy == 0) {
			return argb;
		}
		int[] out = new int[size * size];
		for (int y = top; y <= bottom; y++) {
			for (int x = left; x <= right; x++) {
				out[(y + dy) * size + x + dx] = argb[y * size + x];
			}
		}
		return out;
	}

	private static Shape cornerPixels(int r) {
		int[] argb = new int[r * r];
		for (int py = 0; py < r; py++) {
			for (int px = 0; px < r; px++) {
				// Distance from the pixel centre to the circle centred at the quarter's inner corner.
				float dx = r - (px + 0.5F);
				float dy = r - (py + 0.5F);
				argb[py * r + px] = white(Sdf.coverage((float) Math.sqrt(dx * dx + dy * dy) - r));
			}
		}
		return new Shape(r, r, argb);
	}

	private static Shape roundRectPixels(int w, int h, int radius) {
		float r = Math.min(radius, Math.min(w, h) / 2.0F);
		int[] argb = new int[w * h];
		for (int py = 0; py < h; py++) {
			for (int px = 0; px < w; px++) {
				argb[py * w + px] = white(Sdf.coverage(roundRectDistance(px + 0.5F, py + 0.5F, w, h, r)));
			}
		}
		return new Shape(w, h, argb);
	}

	private static Shape ringPixels(int w, int h, int radius, int b) {
		float r = Math.min(radius, Math.min(w, h) / 2.0F);
		int[] argb = new int[w * h];
		for (int py = 0; py < h; py++) {
			for (int px = 0; px < w; px++) {
				float outer = Sdf.coverage(roundRectDistance(px + 0.5F, py + 0.5F, w, h, r));
				float inner = Sdf.coverage(roundRectDistance(px + 0.5F - b, py + 0.5F - b, w - 2 * b, h - 2 * b, Math.max(0, r - b)));
				argb[py * w + px] = white(Math.max(0, outer - inner));
			}
		}
		return new Shape(w, h, argb);
	}

	private static Shape ringCornerPixels(int r, int b) {
		int[] argb = new int[r * r];
		for (int py = 0; py < r; py++) {
			for (int px = 0; px < r; px++) {
				float dx = r - (px + 0.5F);
				float dy = r - (py + 0.5F);
				float dist = (float) Math.sqrt(dx * dx + dy * dy);
				argb[py * r + px] = white(Math.max(0, Sdf.coverage(dist - r) - Sdf.coverage(dist - (r - b))));
			}
		}
		return new Shape(r, r, argb);
	}

	private static Shape notchPixels(int r) {
		int[] argb = new int[r * r];
		for (int py = 0; py < r; py++) {
			for (int px = 0; px < r; px++) {
				float dx = r - (px + 0.5F);
				float dy = r - (py + 0.5F);
				argb[py * r + px] = white(1.0F - Sdf.coverage((float) Math.sqrt(dx * dx + dy * dy) - r));
			}
		}
		return new Shape(r, r, argb);
	}

	private static Shape iconPixels(Icon icon, int size) {
		Sdf.Path path = icon.path();
		float unit = size / Icon.UNITS;
		float half = Icon.STROKE / 2.0F;
		int[] argb = new int[size * size];
		for (int py = 0; py < size; py++) {
			for (int px = 0; px < size; px++) {
				float d = path.distance((px + 0.5F) / unit, (py + 0.5F) / unit) - half;
				argb[py * size + px] = white(Sdf.coverage(d * unit));
			}
		}
		return new Shape(size, size, argb);
	}

	/** A card icon's outline, as {@link #iconPixels} with the cards' stroke. */
	private static Shape cardPixels(int index, int size) {
		Sdf.Path path = CardIcons.path(index);
		float unit = size / Icon.UNITS;
		float half = CardIcons.STROKE / 2.0F;
		int[] argb = new int[size * size];
		for (int py = 0; py < size; py++) {
			for (int px = 0; px < size; px++) {
				float d = path.distance((px + 0.5F) / unit, (py + 0.5F) / unit) - half;
				argb[py * size + px] = white(Sdf.coverage(d * unit));
			}
		}
		return new Shape(size, size, argb);
	}

	/** The polygon grown by half a stroke, so it covers the same area as the outline of the same shape. */
	private static Shape filledPixels(FilledIcon icon, int size) {
		Sdf.Polygon polygon = icon.polygon();
		float unit = size / Icon.UNITS;
		float half = Icon.STROKE / 2.0F;
		int[] argb = new int[size * size];
		for (int py = 0; py < size; py++) {
			for (int px = 0; px < size; px++) {
				float d = polygon.signedDistance((px + 0.5F) / unit, (py + 0.5F) / unit) - half;
				argb[py * size + px] = white(Sdf.coverage(d * unit));
			}
		}
		return new Shape(size, size, argb);
	}

	/** A line icon's pixels (white, coverage in alpha), as the atlas stores them; for tests and previews. */
	static int[] iconArgb(Icon icon, int size) {
		return iconPixels(icon, size).argb;
	}

	/** A solid icon's pixels, as {@link #iconArgb}. */
	static int[] filledArgb(FilledIcon icon, int size) {
		return filledPixels(icon, size).argb;
	}

	/** The mark's colours per theme seen this session (index 0: the brand's own, Ember); a few at most, one per theme. */
	private static final List<int[]> MARK_THEMES = new java.util.concurrent.CopyOnWriteArrayList<>(List.of(new int[] {Logo.DARK, Logo.LIGHT, Logo.CORE}));

	/**
	 * The mark's colours for the player's theme ({@link Palette}): the brand's amber on Ember; on another theme its facets in the
	 * theme's accent (pressed and hover shades). Its index is part of the mark's cache key.
	 */
	static int markTheme() {
		// Light if either half of the theme says so (the kit's DsTheme can be ahead of Palette for a frame, or alone in a QA hook):
		// a light theme's core is ink, never the brand's cream.
		boolean kitLight = com.flintclient.client.ui.kit.ds.DsTheme.light();
		boolean light = Palette.light() || kitLight;
		int text = Palette.light() ? Palette.TEXT : kitLight ? com.flintclient.client.ui.kit.ds.DsTheme.TEXT : Palette.TEXT;
		int[] colours = markColoursFor(Palette.ember(), light, Palette.ACCENT_PRESS, Palette.ACCENT_HOVER, text);
		if (colours == MARK_THEMES.get(0)) {
			return 0;
		}
		return themeIndex(colours);
	}

	/** {@link #markTheme()}, with the core in the brand's cream when {@code creamCore} (the facets stay the theme's). */
	static int markTheme(boolean creamCore) {
		int theme = markTheme();
		if (!creamCore) {
			return theme;
		}
		return themeIndex(withCreamCore(MARK_THEMES.get(Math.clamp(theme, 0, MARK_THEMES.size() - 1))));
	}

	/** {@code colours} with the core in the brand's cream (a new array). Pure. */
	static int[] withCreamCore(int[] colours) {
		return new int[] {colours[0], colours[1], Logo.CORE};
	}

	private static int themeIndex(int[] colours) {
		for (int i = 0; i < MARK_THEMES.size(); i++) {
			if (java.util.Arrays.equals(MARK_THEMES.get(i), colours)) {
				return i;
			}
		}
		MARK_THEMES.add(colours);
		return MARK_THEMES.size() - 1;
	}

	/** The mark's raster for {@code heightPx}, {width, height}: what {@link #mark} uploads and draws one texel a pixel (tests). */
	static int[] markRasterSize(int heightPx) {
		Shape shape = markPixels(heightPx, 0);
		return new int[] {shape.width(), shape.height()};
	}

	/**
	 * The mark's facet colours (RGB) for the player's theme, the dark facet, the light one and the core: the cached array, never to be
	 * written (title hook: its pixel mark, one call a frame as {@link #mark}).
	 */
	public static int[] markFacets() {
		return MARK_THEMES.get(Math.clamp(markTheme(), 0, MARK_THEMES.size() - 1));
	}

	/**
	 * The mark's colours for a theme: the brand's own (amber facets, cream core) only on a dark theme with Flint's orange accent;
	 * otherwise {@link #markColours}, whose core is the theme's ink on a light theme. Pure.
	 */
	static int[] markColoursFor(boolean ember, boolean light, int accentPress, int accentHover, int text) {
		return ember && !light ? MARK_THEMES.get(0) : markColours(light, accentPress, accentHover, text);
	}

	/**
	 * A non-Ember theme's mark colours (RGB): the dark and light facets in the accent's pressed and hover shades, the core in the
	 * brand's cream on a dark theme and in the theme's own text colour on a light one (a cream core vanishes on Ice Cream's
	 * panels, as the launcher's {@code --logo-core} knows). Pure.
	 */
	static int[] markColours(boolean light, int accentPress, int accentHover, int text) {
		return new int[] {accentPress & 0xFFFFFF, accentHover & 0xFFFFFF, light ? text & 0xFFFFFF : Logo.CORE};
	}

	private static Shape markPixels(int height, int theme) {
		int[] colours = MARK_THEMES.get(Math.clamp(theme, 0, MARK_THEMES.size() - 1));
		Sdf.Polygon[] facets = Logo.facets(colours[0], colours[1], colours[2]);
		int width = markWidth(height);
		float unit = height / Logo.HEIGHT;
		int[] argb = new int[width * height];
		for (int py = 0; py < height; py++) {
			for (int px = 0; px < width; px++) {
				float lx = Logo.LEFT + (px + 0.5F) / unit;
				float ly = Logo.TOP + (py + 0.5F) / unit;
				float r = 0;
				float g = 0;
				float b = 0;
				float a = 0;
				// The facets are painted in order, compositing "over" with premultiplied colour.
				for (Sdf.Polygon facet : facets) {
					float c = Sdf.coverage(facet.signedDistance(lx, ly) * unit);
					if (c <= 0) {
						continue;
					}
					r = ((facet.argb() >> 16) & 255) / 255.0F * c + r * (1 - c);
					g = ((facet.argb() >> 8) & 255) / 255.0F * c + g * (1 - c);
					b = (facet.argb() & 255) / 255.0F * c + b * (1 - c);
					a = c + a * (1 - c);
				}
				if (a > 0) {
					int rgb = (Math.round(r / a * 255) << 16) | (Math.round(g / a * 255) << 8) | Math.round(b / a * 255);
					argb[py * width + px] = (Math.round(a * 255) << 24) | rgb;
				}
			}
		}
		return new Shape(width, height, argb);
	}

	/** Signed distance from (px, py) to a w×h rounded rectangle at the origin with corner radius r. */
	static float roundRectDistance(float px, float py, float w, float h, float r) {
		float qx = Math.abs(px - w / 2.0F) - (w / 2.0F - r);
		float qy = Math.abs(py - h / 2.0F) - (h / 2.0F - r);
		float ox = Math.max(qx, 0);
		float oy = Math.max(qy, 0);
		return (float) Math.sqrt(ox * ox + oy * oy) + Math.min(Math.max(qx, qy), 0) - r;
	}

	private static int white(float coverage) {
		int alpha = Math.round(coverage * 255);
		return alpha == 0 ? 0 : (alpha << 24) | 0xFFFFFF;
	}

	/** The Flint mark from the brand SVG (512-unit canvas), cropped to its bounds. */
	static final class Logo {
		static final float LEFT = 161;
		static final float TOP = 60;
		static final float HEIGHT = 350;
		static final float ASPECT = 190.0F / 350.0F;
		/** The brand's colours: the dark facet, the light one and the core. */
		static final int DARK = 0xB45309;
		static final int LIGHT = 0xD97706;
		static final int CORE = 0xFEF3E2;

		/** The three facets, in the given colours (RGB). */
		static Sdf.Polygon[] facets(int dark, int light, int core) {
			return new Sdf.Polygon[] {
				new Sdf.Polygon(new float[] {256, 351, 256, 161}, new float[] {60, 228, 312, 228}, dark),
				new Sdf.Polygon(new float[] {256, 351, 256}, new float[] {60, 228, 186}, light),
				new Sdf.Polygon(new float[] {239, 318, 239, 194}, new float[] {172, 284, 410, 284}, core),
			};
		}

		private Logo() {
		}
	}
}
