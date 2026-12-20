package com.flintclient.client;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/**
 * Other mods that replace a part of Minecraft a Flint hook also works on. With one of them loaded, Flint's hooks there are not
 * merged ({@link FlintMixinPlugin#shouldApplyMixin}: Mixin refuses to inject into a method another mod has overwritten, and
 * the game wouldn't start), and the Flint features they power say they are handled by that mod ({@link #handledBy}) instead of
 * half-working. Data only: a new conflict is one more entry.
 */
public final class ModConflicts {
	/** Flint features a conflict can take over (the UI asks {@link #handledBy} with these). */
	public static final String BORDERLESS = "borderless";
	public static final String RECAP = "recap";
	/** Flint's own OpenGL drawing (Render quality, Clarity, Motion Blur, the menu blur, the GPU timer, HD cape filtering). */
	public static final String OPENGL = "opengl";
	/** Flint's GUI Scale mod (the half steps 0.5, 1.5, 2.5, 3.5). */
	public static final String GUI_SCALE = "gui_scale";
	/** Flint's built-in No Chat Reports (Mc263ChatSafety). */
	public static final String NO_CHAT_REPORTS = "no_chat_reports";

	/**
	 * {@code modId}: the other mod's Fabric id; {@code mixins}: Flint mixin classes (simple names) not merged when it is loaded;
	 * {@code recapMixins}: also every Recap hook (FlintFeatures.recapMixin); {@code features}: the Flint features it takes over,
	 * with the reason the player reads.
	 */
	record Conflict(String modId, String name, Set<String> mixins, boolean recapMixins, List<String[]> features) {
	}

	static final List<Conflict> TABLE = List.of(
		// VulkanMod draws with Vulkan instead of OpenGL and owns the window: it overwrites Window.setMode and updateDisplay (the
		// borderless fullscreen hooks' methods), Minecraft's frame present (RenderSystem.flipFrame: Instant Swap's present hook)
		// and, on 1.19.2, RenderTarget.bindWrite (Render quality's); there is no OpenGL to read frames from (Recap). The sharp
		// half-step GUI pass is OpenGL only (off under VulkanMod anyway), and on 1.19.2 VulkanMod overwrites the GlStateManager
		// methods its hooks redirect, so none of its hooks are merged.
		new Conflict("vulkanmod", "VulkanMod",
			Set.of("FullscreenModeMixin", "FullscreenWindowMixin", "SwapPresentMixin", "SuperSampleBindMixin",
				"SharpGuiGlStateMixin", "SharpGuiRenderMixin", "SharpGuiCrosshairMixin", "SharpGuiDrawMixin", "SharpGuiMixin",
				"SharpGuiScreenMixin", "SharpGuiScissorMixin", "SharpGuiStateNoteMixin", "SharpGuiDrawNoteMixin",
				"GuiRendererSharpMixin", "ScissorStackSharpMixin", "GlEncoderSharpMixin"), true, List.of(
			new String[] {BORDERLESS, "VulkanMod runs fullscreen itself (its Windowed Fullscreen option)"},
			new String[] {RECAP, "Recap records OpenGL frames; VulkanMod draws with Vulkan"},
			new String[] {OPENGL, "Needs OpenGL; VulkanMod draws with Vulkan"})),
		// No Chat Reports, the mod: Flint's built-in No Chat Reports is the same feature on the same Minecraft code. With both,
		// Flint's chat screen hook took the method the mod overwrites (Mixin skipped the mod's: "Method overwrite conflict ...
		// Skipping method", QA 1.21.11 sweep, 8:40 AM). The player's mod runs as it does without Flint: none of Flint's own copy
		// is merged and Flint's module stays off (Mc263ChatSafety).
		new Conflict("nochatreports", "No Chat Reports",
			Set.of("NcrChatListenerMixin", "NcrChatScreenMixin", "NcrChatSessionUpdateMixin", "NcrClientCommonPacketListenerMixin",
				"NcrClientPacketListenerMixin", "NcrConnectScreenMixin", "NcrGuiMessageTagMixin", "NcrJoinMultiplayerScreenMixin",
				"NcrLenientJsonParserMixin", "NcrLoginDisconnectMixin", "NcrMinecraftMixin", "NcrOnlineServerEntryMixin",
				"NcrOptionsMixin", "NcrOptionsSubScreenMixin", "NcrPlayerEntryMixin", "NcrRealmsConnectMixin", "NcrRealmsScreenMixin",
				"NcrRowHelperMixin", "NcrServerDataMixin", "NcrServerPacketListenerMixin", "NcrServerboundChatPacketMixin",
				"NcrServerboundCommandSignedMixin", "NcrStatusListenerMixin", "NcrToastManagerMixin", "NcrUserApiServiceMixin"),
			false, List.<String[]>of(new String[] {NO_CHAT_REPORTS, "The No Chat Reports mod you added does this; Flint's own copy is off"})),
		// Better GUI Scale (1.21.11) sets the GUI scale itself, with the same hooks as Flint's GUI Scale mod (Window.setGuiScale, the
		// GUI projection): two of them would fight over the GUI size, so Flint's mod steps aside and says it has the half steps too.
		// Flint's menus follow that mod's fraction (thirdparty/mixin/BetterGuiScale*); none of Flint's hooks are left out.
		new Conflict("betterguiscale", "Better GUI Scale", Set.of(), false, List.<String[]>of(
			new String[] {GUI_SCALE, "Better GUI Scale sets your GUI scale now. Flint's GUI Scale has 1.5, 2.5 and 3.5 built in, "
				+ "crisp, without it"})));

	private static volatile @Nullable Predicate<String> loaded;
	private static volatile @Nullable Boolean openGl;

	private ModConflicts() {
	}

	/** Whether {@code mixinClassName} (a Flint mixin) must not be merged: a loaded mod replaces what it hooks. */
	static boolean skip(String mixinClassName) {
		String simple = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
		for (Conflict c : TABLE) {
			if ((c.mixins().contains(simple) || c.recapMixins() && FlintFeatures.recapMixin(mixinClassName)) && loaded(c.modId())) {
				return true;
			}
		}
		return false;
	}

	/** Why Flint's {@code feature} is left to another mod (the reason to show), or null when Flint runs it. */
	public static @Nullable String handledBy(String feature) {
		for (Conflict c : TABLE) {
			for (String[] f : c.features()) {
				if (f[0].equals(feature) && loaded(c.modId())) {
					return f[1];
				}
			}
		}
		return null;
	}

	/** Flint mods (module ids) that are Flint drawing with OpenGL itself: off, with the reason, when {@link #openGl} is false. */
	static final Set<String> OPENGL_MODULES = Set.of("motion_blur", "visual_polish", "menu_blur");

	/** Why Flint's module {@code moduleId} is off because another mod took over what it needs, or null. */
	public static @Nullable String moduleHandledBy(String moduleId) {
		if (GUI_SCALE.equals(moduleId) || NO_CHAT_REPORTS.equals(moduleId)) {
			return handledBy(moduleId);
		}
		return OPENGL_MODULES.contains(moduleId) && !openGl() ? handledBy(OPENGL) : null;
	}

	/**
	 * Whether Minecraft draws with OpenGL, so Flint's own GL calls are safe: false when a loaded mod replaces OpenGL (VulkanMod,
	 * whose window has no GL context: a GL call there crashes the JVM, it doesn't throw). Asked once.
	 */
	public static boolean openGl() {
		Boolean known = openGl;
		if (known == null) {
			openGl = known = handledBy(OPENGL) == null;
		}
		return known;
	}

	/** For tests: which mod ids count as loaded (null: ask Fabric Loader). */
	static void loadedForTest(@Nullable Predicate<String> isLoaded) {
		loaded = isLoaded;
		openGl = null;
	}

	private static boolean loaded(String modId) {
		Predicate<String> test = loaded;
		if (test != null) {
			return test.test(modId);
		}
		try {
			return net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(modId);
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}
}
