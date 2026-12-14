package com.flintclient.client.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.SignableCommand;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The game-side calls the 26.x overlays' GameCompat has, for 1.21.x and the lines built on it (the shared files that
 * compile there use these; the fog's lives in 1.21.x's own FogRendererMixin): biomes by noise cell, the server's command
 * tree, a widget's public visible flag, the pointer and frame time a screen draws with.
 */
public final class GameCompat {
	private GameCompat() {
	}

	/** The biome at a block of {@code chunk} ({@code y} within the chunk's height): its noise cell's. */
	public static Holder<Biome> biome(LevelChunk chunk, int x, int y, int z) {
		return chunk.getNoiseBiome(x >> 2, y >> 2, z >> 2);
	}

	/** The biome at a block, from the level ({@code y} within its height): its noise cell's. */
	public static Holder<Biome> biome(ClientLevel level, int x, int y, int z) {
		return level.getNoiseBiome(x >> 2, y >> 2, z >> 2);
	}

	/** Whether {@code widget} is shown. */
	public static boolean visible(AbstractWidget widget) {
		return widget.visible;
	}

	/** Whether the server sent the command {@code name} (it sends only those the player may use). */
	public static boolean hasCommand(ClientPacketListener connection, String name) {
		return connection.getCommands().getRoot().getChild(name) != null;
	}

	/** Whether {@code command} (no slash) has arguments a chat signature covers, as the game finds them when it sends it. */
	public static boolean signableArguments(ClientPacketListener connection, String command) {
		return !SignableCommand.of(connection.getCommands().parse(command, connection.getSuggestionsProvider())).arguments().isEmpty();
	}

	/** The pointer, in GUI units, for a screen drawn with {@code graphics}. */
	public static int mouseX(GuiGraphics graphics) {
		Minecraft mc = Minecraft.getInstance();
		return (int) (mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth());
	}

	public static int mouseY(GuiGraphics graphics) {
		Minecraft mc = Minecraft.getInstance();
		return (int) (mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight());
	}

	/** The frame's partial tick for a screen drawn with {@code graphics}. */
	public static float partialTick(GuiGraphics graphics) {
		return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
	}

	/** Draws {@code widget}. */
	public static void drawWidget(AbstractWidget widget, GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		widget.render(graphics, mouseX, mouseY, partialTick);
	}
}
