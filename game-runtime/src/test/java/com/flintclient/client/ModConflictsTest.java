package com.flintclient.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.GameOptions;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ModConflictsTest {
	@AfterEach
	void reset() {
		ModConflicts.loadedForTest(null);
	}

	@Test
	void withoutTheOtherModEveryHookIsMergedAndFlintRunsItsFeatures() {
		ModConflicts.loadedForTest(id -> false);
		assertFalse(ModConflicts.skip("com.flintclient.client.mixin.feature.FullscreenModeMixin"));
		assertFalse(ModConflicts.skip("com.flintclient.client.mixin.clips.RecapPresentMixin"));
		assertNull(ModConflicts.handledBy(ModConflicts.BORDERLESS));
		assertNull(ModConflicts.handledBy(ModConflicts.RECAP));
		assertTrue(ModConflicts.openGl());
		assertNull(GameOptions.inactiveReason(GameOptions.BORDERLESS_FULLSCREEN, b -> true));
	}

	@Test
	void vulkanModTakesTheWindowAndRecap() {
		ModConflicts.loadedForTest("vulkanmod"::equals);
		assertTrue(ModConflicts.skip("com.flintclient.client.mixin.feature.FullscreenModeMixin"));
		assertTrue(ModConflicts.skip("com.flintclient.client.mixin.feature.FullscreenWindowMixin"));
		assertTrue(ModConflicts.skip("com.flintclient.client.mixin.clips.RecapModeChangeMixin"));
		assertFalse(ModConflicts.skip("com.flintclient.client.mixin.feature.WindowGuiScaleMixin"));
		assertFalse(ModConflicts.skip("com.flintclient.client.mixin.control.MinecraftMixin"));
		assertNotNull(ModConflicts.handledBy(ModConflicts.BORDERLESS));
		assertNotNull(ModConflicts.handledBy(ModConflicts.RECAP));
		assertFalse(ModConflicts.openGl(), "no Flint GL call with VulkanMod");
		assertNotNull(ModConflicts.moduleHandledBy("motion_blur"));
		assertNull(ModConflicts.moduleHandledBy("fps"));
		assertEquals(ModConflicts.handledBy(ModConflicts.BORDERLESS), GameOptions.inactiveReason(GameOptions.BORDERLESS_FULLSCREEN, b -> true));
	}

	@Test
	void betterGuiScaleTakesTheGuiScaleModOnly() {
		ModConflicts.loadedForTest("betterguiscale"::equals);
		assertNotNull(ModConflicts.handledBy(ModConflicts.GUI_SCALE));
		assertNotNull(ModConflicts.moduleHandledBy("gui_scale"), "the GUI Scale card says why it is off");
		assertTrue(ModConflicts.moduleHandledBy("gui_scale").contains("2.5"));
		assertFalse(ModConflicts.skip("com.flintclient.client.mixin.feature.WindowGuiScaleMixin"), "no Flint hook left out");
		assertFalse(ModConflicts.skip("com.flintclient.client.mixin.feature.GuiRendererScaleMixin"));
		assertNull(ModConflicts.handledBy(ModConflicts.BORDERLESS));
		assertTrue(ModConflicts.openGl());
		assertNull(ModConflicts.moduleHandledBy("motion_blur"));
		ModConflicts.loadedForTest(id -> false);
		assertNull(ModConflicts.moduleHandledBy("gui_scale"));
	}

	@Test
	void noChatReportsTheModTakesFlintsOwnCopy() {
		assertFalse(ModConflicts.skip("com.flintclient.client.mixin.ncr.NcrChatScreenMixin"), "without the mod Flint's copy runs");
		assertNull(ModConflicts.moduleHandledBy("no_chat_reports"));
		ModConflicts.loadedForTest("nochatreports"::equals);
		assertTrue(ModConflicts.skip("com.flintclient.client.mixin.ncr.NcrChatScreenMixin"), "the hook whose method the mod overwrites");
		assertTrue(ModConflicts.skip("com.flintclient.client.mixin.ncr.NcrServerboundChatPacketMixin"));
		assertTrue(ModConflicts.skip("com.flintclient.client.mixin.ncr.NcrMinecraftMixin"));
		assertFalse(ModConflicts.skip("com.flintclient.client.mixin.control.MinecraftMixin"), "only the No Chat Reports hooks");
		assertNotNull(ModConflicts.moduleHandledBy("no_chat_reports"), "the module card says why it is off");
		assertTrue(ModConflicts.openGl());
	}

	@Test
	void everyEntryNamesAModAndAReason() {
		Set<String> ids = new HashSet<>();
		for (ModConflicts.Conflict c : ModConflicts.TABLE) {
			assertTrue(ids.add(c.modId()), "one entry per mod: " + c.modId());
			assertFalse(c.name().isBlank());
			for (String[] f : c.features()) {
				assertEquals(2, f.length);
				assertTrue(Set.of(ModConflicts.BORDERLESS, ModConflicts.RECAP, ModConflicts.OPENGL, ModConflicts.GUI_SCALE, ModConflicts.NO_CHAT_REPORTS)
					.contains(f[0]), "known feature " + f[0]);
				assertFalse(f[1].isBlank());
			}
		}
	}
}
