package com.flintclient.qa;

import com.mojang.blaze3d.pipeline.RenderTarget;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.GameRules;
import org.jspecify.annotations.Nullable;

/** Where Minecraft keeps the screen, the overlay and the chat (1.21.1: on Minecraft itself, and Minecraft.gui is the HUD). */
final class QaGame {
	private QaGame() {
	}

	/** Whether a widget shows (a public field here; 26.4 reads it through isVisible()). */
	static boolean visible(net.minecraft.client.gui.components.AbstractWidget w) {
		return w.visible;
	}

	static @Nullable Screen screen(Minecraft mc) {
		return mc.screen;
	}

	static void setScreen(Minecraft mc, @Nullable Screen screen) {
		mc.setScreen(screen);
	}

	static @Nullable Overlay overlay(Minecraft mc) {
		return mc.getOverlay();
	}

	static ChatComponent chat(Minecraft mc) {
		return mc.gui.getChat();
	}

	static RenderTarget mainRenderTarget(Minecraft mc) {
		return mc.getMainRenderTarget();
	}

	static Camera mainCamera(Minecraft mc) {
		return mc.gameRenderer.getMainCamera();
	}

	/** A creative world with commands, as create-world makes it (normal difficulty, not hardcore, as 26.x's default). */
	static LevelSettings creativeLevel(String name) {
		WorldDataConfiguration data = WorldDataConfiguration.DEFAULT;
		return new LevelSettings(name, GameType.CREATIVE, false, Difficulty.NORMAL, true, new GameRules(), data);
	}

	/** The GUI laid out again (a new GUI scale): 1.21.10's resizeDisplay. */
	static void resizeGui(Minecraft mc) {
		mc.resizeDisplay();
	}

	/** The chat window's lines as shown now, newest first. */
	@SuppressWarnings("unchecked")
	static List<FormattedCharSequence> chatLines(Minecraft mc) throws ReflectiveOperationException {
		List<GuiMessage.Line> lines = (List<GuiMessage.Line>) QaNames.field(ChatComponent.class, "trimmedMessages").get(chat(mc));
		return lines.stream().map(GuiMessage.Line::content).toList();
	}

	/** Leaves the world as the pause menu's Disconnect does on 1.21.1. */
	static void leaveWorld(Minecraft mc) {
		boolean local = mc.isLocalServer();
		if (mc.level != null) {
			mc.level.disconnect();
		}
		if (local) {
			mc.disconnect(new net.minecraft.client.gui.screens.GenericMessageScreen(net.minecraft.network.chat.Component.translatable("menu.savingLevel")));
		} else {
			mc.disconnect();
		}
		mc.setScreen(new net.minecraft.client.gui.screens.TitleScreen());
	}
}
