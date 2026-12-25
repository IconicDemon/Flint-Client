package com.flintclient.client.render;

import com.flintclient.client.FlintClient;
import com.flintclient.client.graphics.Preparations;
import com.flintclient.client.platform.FontSets;
import com.mojang.blaze3d.font.GlyphProvider;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/**
 * The {@code fontPreload} module: after each resource reload and each GUI scale change, every Flint text
 * role's TrueType file is read, its FreeType face created and its glyphs loaded on Minecraft's worker
 * threads, so the frame that first draws a role only builds the font set (glyph tables and texture pages,
 * which stay on the render thread, as today). A role asked for before a worker has started on it is made
 * right there, exactly as without the module; one a worker is on is waited for.
 *
 * <p>Why the workers may do this: it is what FontManager's own reload does for every font on the same
 * executor. The file is read into the provider's own memory, the face is created under FreeType's library
 * lock, and each glyph load is synchronised on its face and published through a volatile field. Drawing a
 * glyph for the first time (its upload) loads it into the face again without that lock, so a provider
 * reaches the render thread only once its job has finished ({@link Preparations}), and a stale one is
 * closed only once its job has ended. Closing happens under the library lock too.
 *
 * <p>Off (the module not running), every call here does nothing and font sets are made as before. These
 * calls run inside FontManager's reload and close and Minecraft's resize, so a failure here turns the
 * module off for the session instead of reaching them. Render thread only.
 */
public final class FontPreload {
	private static final Preparations<Identifier, GlyphProvider> PREPARED = new Preparations<>();
	/** Each prepared face's fallback (Inter behind Nunito Sans), by the face's name; kept in step with {@link #PREPARED}. */
	private static final Preparations<Identifier, GlyphProvider> FALLBACKS = new Preparations<>();
	private static boolean enabled;
	private static boolean timing;
	/** Whether FontManager already has a font set by that name; null until its first reload. */
	private static @Nullable Predicate<Identifier> created;

	private FontPreload() {
	}

	/** Turns the module on; set once at start-up, before the first resource reload. */
	public static void enable() {
		enabled = true;
	}

	/** Whether the module is on: fonts are prepared on workers before they are made. */
	public static boolean on() {
		return enabled;
	}

	/** The developer font timing log ({@code dev.fontTiming}). */
	public static void logTimings() {
		timing = true;
	}

	public static boolean timing() {
		return timing;
	}

	/** From the start of FontManager.apply: anything prepared read the resources being replaced. */
	public static void reloadStarting() {
		if (enabled) {
			try {
				PREPARED.expire();
				FALLBACKS.expire();
			} catch (RuntimeException | LinkageError e) {
				turnOff(e);
			}
		}
	}

	/** From the end of FontManager.apply, with its own font-set lookup. */
	public static void reloaded(Predicate<Identifier> fontSetExists) {
		created = fontSetExists;
		if (enabled) {
			try {
				prepare(Minecraft.getInstance().getWindow().getGuiScale());
			} catch (RuntimeException | LinkageError e) {
				turnOff(e);
			}
		}
	}

	/** From Minecraft.resizeGui, with the GUI scale it's about to apply (often unchanged). */
	public static void guiScaleChosen(int guiScale) {
		if (enabled && created != null) {
			try {
				prepare(guiScale);
			} catch (RuntimeException | LinkageError e) {
				turnOff(e);
			}
		}
	}

	/** Fonts are made on the render thread from now on; what was prepared is dropped (closed once its job ends). */
	private static void turnOff(Throwable e) {
		FlintClient.LOGGER.warn("Flint font preparation failed; it's off for the rest of this session", e);
		enabled = false;
		try {
			PREPARED.expire();
			FALLBACKS.expire();
		} catch (RuntimeException | LinkageError ignored) {
			// Already failing: what's left is closed at shutdown, or not at all.
		}
	}

	private static void prepare(int guiScale) {
		// As Canvas and FlintFonts.forScale name the fonts: at least 1, larger than MAX_SCALE shares it.
		int scale = Math.clamp(Math.max(1, guiScale), 1, FlintFonts.MAX_SCALE);
		// Flint's main menu and its pages draw at their own size (MenuScale), often a fractional one: their faces too.
		float menu = com.flintclient.client.ui.MenuScale.pixels();
		Predicate<Identifier> exists = created;
		// The font setting's face too: a change to Space Grotesk (or Sora) prepares its fonts ahead as well.
		int key = (scale * 10_000 + Math.round(menu * 100.0F)) * 3 + UiFont.faceKey();
		if (exists == null || !PREPARED.switchTo(key)) {
			return;
		}
		FALLBACKS.switchTo(key);
		ResourceManager resources = Minecraft.getInstance().getResourceManager();
		for (FlintFonts role : FlintFonts.values()) {
			if (!role.menuRole()) {
				continue;
			}
			start(role.forScale(scale), exists, resources);
			if (TextLine.whole(menu)) {
				start(role.forScale(Math.round(menu)), exists, resources);
			} else {
				start(TextLine.atScale(role, menu).forScale(1), exists, resources);
			}
		}
	}

	private static void start(com.flintclient.client.platform.FontRef font, Predicate<Identifier> exists, ResourceManager resources) {
		Identifier id = ((FontDescription.Resource) font.description()).id();
		FontSets.Spec spec = FontSets.spec(id);
		// A font set made at this scale before (since the last reload) is still there.
		if (spec != null && !exists.test(id)) {
			PREPARED.start(id, () -> spec.loadWithGlyphs(resources), Util.backgroundExecutor());
			// Its fallback too (null for a face without one: nothing to close).
			FALLBACKS.start(id, () -> spec.loadFallbackWithGlyphs(resources), Util.backgroundExecutor());
		}
	}

	/**
	 * Prepares {@code faces} too (a screen with sizes of its own, as the Right Shift window's), on workers like the menu
	 * roles; a face already made, already being prepared, or not one of Flint's TrueType faces is left alone. Render thread.
	 */
	public static void prepareFaces(Iterable<FontFace> faces) {
		Predicate<Identifier> exists = created;
		if (!enabled || exists == null) {
			return;
		}
		try {
			ResourceManager resources = Minecraft.getInstance().getResourceManager();
			for (FontFace face : faces) {
				if (face.forScale(1).description() instanceof FontDescription.Resource) {
					start(face.forScale(1), exists, resources);
				}
			}
		} catch (RuntimeException | LinkageError e) {
			turnOff(e);
		}
	}

	/**
	 * Prepares exactly {@code fonts} (a screen's own sizes, each at the scale it is drawn at) on workers, files, faces and glyphs
	 * with their fallbacks, unless made or being prepared already. Render thread.
	 */
	public static void prepareRefs(Iterable<com.flintclient.client.platform.FontRef> fonts) {
		Predicate<Identifier> exists = created;
		if (!enabled || exists == null) {
			return;
		}
		try {
			ResourceManager resources = Minecraft.getInstance().getResourceManager();
			for (com.flintclient.client.platform.FontRef font : fonts) {
				if (font.description() instanceof FontDescription.Resource) {
					start(font, exists, resources);
				}
			}
		} catch (RuntimeException | LinkageError e) {
			turnOff(e);
		}
	}

	/** Whether {@code font} is one of Flint's TrueType fonts whose font set isn't made yet. */
	public static boolean unmade(com.flintclient.client.platform.FontRef font) {
		Predicate<Identifier> exists = created;
		if (exists == null || !(font.description() instanceof FontDescription.Resource resource)) {
			return false;
		}
		return FontSets.spec(resource.id()) != null && !exists.test(resource.id());
	}

	/** Whether making {@code font}'s set now finds it prepared (or nothing is being prepared for it, so waiting won't help). */
	public static boolean ready(com.flintclient.client.platform.FontRef font) {
		if (!enabled || !(font.description() instanceof FontDescription.Resource resource)) {
			return true;
		}
		Identifier id = resource.id();
		return (!PREPARED.has(id) || PREPARED.done(id)) && (!FALLBACKS.has(id) || FALLBACKS.done(id));
	}

	/** Makes {@code font}'s set now, as its first drawing would (measuring one letter in it). Render thread. */
	public static void make(com.flintclient.client.platform.FontRef font) {
		com.flintclient.client.platform.TextEngine engine = com.flintclient.client.platform.Frame.measuringText();
		engine.width(engine.run("A", font));
	}

	/**
	 * The provider prepared for {@code id}, which the caller now owns (it goes to FontManager's
	 * {@code providersToClose}); null when none was prepared or preparing it failed.
	 */
	public static @Nullable GlyphProvider take(Identifier id) {
		GlyphProvider taken = enabled ? PREPARED.take(id) : null;
		if (taken == null || PREPARED.lastOutcome() != Preparations.Outcome.READY) {
			// Its file, face or glyphs read on the render thread (or waited for): the 10-20 ms kind of make.
			unprepared++;
			lastUnprepared = id.toString();
		}
		return taken;
	}

	/** Font sets made without a finished preparation so far, and the last one's name (for the menu readying's log). */
	private static int unprepared;
	private static String lastUnprepared = "";

	public static int unpreparedMakes() {
		return unprepared;
	}

	public static String lastUnprepared() {
		return lastUnprepared;
	}

	/** Whether {@code font}'s preparation was started and has finished: making its set now is cheap. */
	public static boolean prepared(com.flintclient.client.platform.FontRef font) {
		if (!enabled || !(font.description() instanceof FontDescription.Resource resource)) {
			return false;
		}
		Identifier id = resource.id();
		return PREPARED.has(id) && PREPARED.done(id) && (!FALLBACKS.has(id) || FALLBACKS.done(id));
	}

	/** Whether {@code font}'s preparation was started and a worker hasn't finished it yet. */
	public static boolean preparing(com.flintclient.client.platform.FontRef font) {
		if (!enabled || !(font.description() instanceof FontDescription.Resource resource)) {
			return false;
		}
		Identifier id = resource.id();
		return PREPARED.has(id) && !PREPARED.done(id) || FALLBACKS.has(id) && !FALLBACKS.done(id);
	}

	/**
	 * The fallback prepared for {@code id}'s face ({@link FontSets.Spec#loadFallbackWithGlyphs}), which the caller now owns;
	 * null when none was prepared (the caller loads it as before) or the face has none.
	 */
	public static @Nullable GlyphProvider takeFallback(Identifier id) {
		return enabled ? FALLBACKS.take(id) : null;
	}

	/** One developer timing line for a font set just made. */
	public static void logCreated(Identifier id, long nanos) {
		String how = switch (enabled ? PREPARED.lastOutcome() : Preparations.Outcome.NONE) {
			case NONE -> "loaded on the render thread";
			case READY -> "prepared on a worker";
			case WAITED -> "waited for a worker";
			case MADE_HERE -> "prepared on the render thread, no worker had started it";
			case FAILED -> "preparing failed, loaded on the render thread";
		};
		FlintClient.LOGGER.info("Flint font {}: {} ns on the render thread ({})", id, nanos, how);
	}

	/**
	 * From the start of FontManager.close, before Minecraft shuts FreeType down. Also after the module was
	 * turned off (stale jobs may still be running), and nothing starts afterwards.
	 */
	public static void shutdown() {
		enabled = false;
		try {
			PREPARED.shutdown();
			FALLBACKS.shutdown();
		} catch (RuntimeException | LinkageError e) {
			FlintClient.LOGGER.warn("Couldn't finish Flint's font preparations at shutdown", e);
		}
	}
}
