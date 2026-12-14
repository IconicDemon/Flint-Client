package com.flintclient.client.ui.widget;

import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import com.flintclient.client.compat.RenderPipelines;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.resources.Identifier;

/**
 * A 20 by 20 button that is only a picture, as No Chat Reports draws its buttons: the sprite {@code base} normally and
 * {@code base_hovered} when hovered, focused or inactive (its sprite rules). The picture may change with state (the chat
 * safety status), so it is asked for each frame.
 */
public final class SpriteButton extends Button {
	private final Supplier<String> sprite;

	public SpriteButton(int x, int y, Supplier<String> sprite, Consumer<SpriteButton> onPress) {
		super(x, y, 20, 20, CommonComponents.EMPTY, button -> onPress.accept((SpriteButton) button), DEFAULT_NARRATION);
		this.sprite = sprite;
	}

	// Minecraft 26.4 draws a button with the pointer in the graphics, 26.3 and before hand it in: both hooks are here, without
	// @Override, and each line calls its own. The picture doesn't follow the pointer.
	protected void extractContents(GuiGraphicsExtractor graphics) {
		paint(graphics);
	}

	public void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		paint(graphics);
	}

	private void paint(GuiGraphicsExtractor graphics) {
		String base = sprite.get();
		String path = isActive() && !(isHovered() || isFocused()) ? base : base + "_hovered";
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, Identifier.fromNamespaceAndPath("flintclient", "no_chat_reports/" + path), getX(), getY(),
			getWidth(), getHeight());
	}
}
