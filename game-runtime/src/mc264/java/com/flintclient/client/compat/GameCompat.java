package com.flintclient.client.compat;

import net.minecraft.client.Camera;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FogType;

/**
 * The game-side calls (world, commands, widgets, a screen's pointer) that 26.4 changed, the same signatures in every 26.x
 * overlay. 26.4: the camera keeps its fog type from the frame; biomes are stored per block (the zoom is applied when the
 * world is made, so a block's own biome is read, no noise cell); the server's commands live in a SuggestionBox; a widget's
 * visible flag is behind a getter; a screen's pointer and frame time come in its graphics.
 */
public final class GameCompat {
	private GameCompat() {
	}

	/** The fluid (or powder snow) the camera is in, as the fog sees it. */
	public static FogType fogType(Camera camera) {
		return camera.getFogType();
	}

	/** The biome at a block of {@code chunk} ({@code y} within the chunk's height). */
	public static Holder<Biome> biome(LevelChunk chunk, int x, int y, int z) {
		return chunk.getBiome(x, y, z);
	}

	/** The biome at a block, from the level ({@code y} within its height). */
	public static Holder<Biome> biome(ClientLevel level, int x, int y, int z) {
		return level.getBiome(x, y, z);
	}

	/** Whether {@code widget} is shown. */
	public static boolean visible(AbstractWidget widget) {
		return widget.isVisible();
	}

	/**
	 * Whether the server sent the command {@code name} (it sends only those the player may use): the name parses to a top
	 * command, with the suggestion context the game sends commands with (which allows restricted ones, as 26.3's tree did).
	 */
	public static boolean hasCommand(ClientPacketListener connection, String name) {
		return !connection.commandSuggestions().parse(name, connection.getSuggestionsProvider()).parseResults().getContext().getNodes()
			.isEmpty();
	}

	/** Whether {@code command} (no slash) has arguments a chat signature covers, as the game finds them when it sends it. */
	public static boolean signableArguments(ClientPacketListener connection, String command) {
		return !connection.commandSuggestions().parse(command, connection.getSuggestionsProvider()).signables().arguments().isEmpty();
	}

	/** The pointer, in GUI units, for a screen drawn with {@code graphics}. */
	public static int mouseX(GuiGraphicsExtractor graphics) {
		return graphics.mouseX();
	}

	public static int mouseY(GuiGraphicsExtractor graphics) {
		return graphics.mouseY();
	}

	/** The frame's partial tick for a screen drawn with {@code graphics}. */
	public static float partialTick(GuiGraphicsExtractor graphics) {
		return graphics.partialTicks();
	}

	/** Draws {@code widget} (26.4's widgets take the pointer and frame time from the graphics). */
	public static void drawWidget(AbstractWidget widget, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		widget.extractRenderState(graphics);
	}
}
