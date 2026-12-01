package com.flintclient.legacy;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.resource.language.I18n;

/**
 * Minecraft's own "Saving world" screen (dirt background, {@code menu.savingLevel}) while the last world's integrated server is
 * still ending: a singleplayer world asked for meanwhile starts once that server thread has really ended (1.8.9 doesn't wait, and
 * two integrated servers at once broke the new one, e.g. Ornithe Standard Libraries' per-world config, QA 11-20). The window keeps
 * drawing and answering the whole time; nothing is frozen. Render thread.
 */
public final class SavingWorldScreen189 extends Screen {
	private final Thread server;
	private final Runnable then;
	private boolean done;

	public SavingWorldScreen189(Thread server, Runnable then) {
		this.server = server;
		this.then = then;
	}

	/** The last world's integrated server thread, if it is still running (not the calling thread). */
	public static Thread runningServer() {
		for (Thread t : Thread.getAllStackTraces().keySet()) {
			if (t != Thread.currentThread() && t.isAlive() && "Server thread".equals(t.getName())) {
				return t;
			}
		}
		return null;
	}

	@Override
	public void tick() {
		if (!done && !server.isAlive()) {
			done = true;
			then.run();
		}
	}

	@Override
	public void render(int mouseX, int mouseY, float tickDelta) {
		renderBackground(0);
		// 1.8.9's own language files have no "Saving world" line (menu.savingLevel came later): its English text then.
		String text = I18n.translate("menu.savingLevel");
		drawCenteredString(textRenderer, "menu.savingLevel".equals(text) ? "Saving world" : text, width / 2, height / 2 - 4, 0xFFFFFF);
		super.render(mouseX, mouseY, tickDelta);
	}

	/** Opens it in place of starting a world now; {@code then} starts the world once the server is gone. */
	public static void open(Thread server, Runnable then) {
		org.apache.logging.log4j.LogManager.getLogger("Flint").info("Flint: the last world's server is still ending; the new world starts once it has");
		Minecraft.getInstance().openScreen(new SavingWorldScreen189(server, then));
	}
}
