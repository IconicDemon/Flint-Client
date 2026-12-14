package com.flintclient.client.compat;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.SignableCommand;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FogType;

/**
 * The game-side calls (world, commands, widgets, a screen's pointer) that 26.4 changed, the same signatures in every 26.x
 * overlay (and 1.21.x's, src/mc12111): biomes by noise cell, the server's command tree, a widget's public visible flag, and
 * the pointer and frame time handed to a screen's draw.
 */
public final class GameCompat {
	private GameCompat() {
	}

	/** The fluid (or powder snow) the camera is in, as the fog sees it. */
	public static FogType fogType(Camera camera) {
		return camera.getFluidInCamera();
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

	/** The pointer, in GUI units, for a screen drawn with {@code graphics} (26.4 keeps it in the graphics). */
	public static int mouseX(GuiGraphicsExtractor graphics) {
		Minecraft mc = Minecraft.getInstance();
		return (int) mc.mouseHandler.getScaledXPos(mc.getWindow());
	}

	public static int mouseY(GuiGraphicsExtractor graphics) {
		Minecraft mc = Minecraft.getInstance();
		return (int) mc.mouseHandler.getScaledYPos(mc.getWindow());
	}

	/** The frame's partial tick for a screen drawn with {@code graphics}. */
	public static float partialTick(GuiGraphicsExtractor graphics) {
		return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
	}

	/** Draws {@code widget} (26.4's widgets take the pointer and frame time from the graphics). */
	public static void drawWidget(AbstractWidget widget, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		widget.extractRenderState(graphics, mouseX, mouseY, partialTick);
	}
}
