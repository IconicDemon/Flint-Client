package com.flintclient.qa.legacy;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.packet.s2c.play.ChatMessageS2CPacket;
import net.minecraft.text.LiteralText;

/**
 * Minecraft 1.8.9: the Hypixel helpers in a singleplayer tour. {@code call com.flintclient.qa.legacy.QaHypixel.on true} counts
 * the world as Hypixel; {@code call com.flintclient.qa.legacy.QaHypixel.line Text~with~spaces} hands a server chat line ('~' for a
 * space) to the client's chat handler, as a packet from the server would. Flint's classes are reached by name (this mod builds
 * without them). Dev-only.
 */
public final class QaHypixel {
	private QaHypixel() {
	}

	public static String on(boolean on) throws ReflectiveOperationException {
		Class.forName("com.flintclient.legacy.mods.Hypixel").getField("qaOnHypixel").setBoolean(null, on);
		return "on Hypixel " + on;
	}

	public static String line(String text) throws ReflectiveOperationException {
		Minecraft mc = Minecraft.getInstance();
		String shown = text.replace('~', ' ');
		int before = lines(mc);
		mc.getNetworkHandler().handleChatMessage(new ChatMessageS2CPacket(new LiteralText(shown)));
		int after = lines(mc);
		return "'" + shown + "' " + (after > before ? "shown" : "hidden");
	}

	private static int lines(Minecraft mc) throws ReflectiveOperationException {
		Object chat = mc.gui.getChat();
		return ((List<?>) Class.forName("com.flintclient.legacy.mixin.ChatGuiAccessor").getMethod("flint$messages").invoke(chat)).size();
	}
}
