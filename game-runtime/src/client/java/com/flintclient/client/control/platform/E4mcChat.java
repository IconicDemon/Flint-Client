package com.flintclient.client.control.platform;

import com.flintclient.client.host.E4mc;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * e4mc's chat lines on their way into chat (every line from 1.19 on; 1.8.9 has its own hook): its address announcement
 * ({@code text.e4mc_minecraft.domainAssigned}, the address as its argument) and its error line go to {@link E4mc}, and both
 * stay out of chat while Flint's Host screen shows them. Recognised by e4mc's own translation keys, never by wording.
 */
public final class E4mcChat {
	private static final String PREFIX = "text.e4mc_minecraft.";

	private E4mcChat() {
	}

	/** Whether {@code message} is one of e4mc's lines that Flint shows itself (then it is left out of chat). */
	public static boolean seen(Component message) {
		if (!(message.getContents() instanceof TranslatableContents t) || !t.getKey().startsWith(PREFIX)) {
			return false;
		}
		String key = t.getKey().substring(PREFIX.length());
		switch (key) {
			case "domainAssigned" -> {
				Object[] args = t.getArgs();
				if (args.length > 0) {
					String text = args[0] instanceof Component c ? c.getString() : String.valueOf(args[0]);
					String plain = ChatFormatting.stripFormatting(text);
					E4mc.domainAssigned(plain == null ? "" : plain);
				}
			}
			case "error" -> E4mc.problem("e4mc couldn't reach its relay. Your network may block it (UDP port 25575).");
			case "poisonpill.badurl", "hiddenDomain", "clickToStop" -> {
			}
			default -> {
				return false;
			}
		}
		return E4mc.hideChat();
	}
}
