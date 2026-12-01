package com.flintclient.legacy.ui;

import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mixin.ChatGuiAccessor;
import com.flintclient.legacy.mods.Reconnect;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ChatMessage;
import net.minecraft.client.gui.screen.game.DeathScreen;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.client.gui.screen.menu.multiplayer.DisconnectedScreen;
import net.minecraft.client.gui.screen.menu.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.text.LiteralText;

/**
 * What the dev-only QA tour (qa/legacy189, its {@code call} step) checks of the 1.8.9 behaviour mods: each check returns what it
 * saw (logged) or throws (a QA failure). Inert in play: nothing calls it but the QA mod.
 */
public final class QaBehave189 {
	private static int despawnSamples;
	private static int despawnHidden;

	private QaBehave189() {
	}

	private static Minecraft mc() {
		return Minecraft.getInstance();
	}

	/** Fails unless one of the last 20 chat lines contains {@code text} (underscores read as spaces). */
	public static String expectChat(String text) {
		String wanted = text.replace('_', ' ');
		int i = 0;
		for (ChatMessage m : ((ChatGuiAccessor) mc().gui.getChat()).flint$messages()) {
			String line = m.getText().getString();
			if (line.contains(wanted)) {
				return "chat has: " + line;
			}
			if (++i >= 20) {
				break;
			}
		}
		throw new IllegalStateException("no chat line with \"" + wanted + "\"");
	}

	/** Fails unless no chat line contains {@code text}. */
	public static String expectNoChat(String text) {
		String wanted = text.replace('_', ' ');
		for (ChatMessage m : ((ChatGuiAccessor) mc().gui.getChat()).flint$messages()) {
			if (m.getText().getString().contains(wanted)) {
				throw new IllegalStateException("chat has \"" + wanted + "\": " + m.getText().getString());
			}
		}
		return "no chat line with \"" + wanted + "\"";
	}

	/** Death Info: fails unless the death screen is open and its line is {@code expected} (or none, for "none"). */
	public static String deathScreen(String expected) {
		if (!(mc().screen instanceof DeathScreen)) {
			throw new IllegalStateException("not the death screen: " + mc().screen);
		}
		String line = Flint.modules().deathInfo.screenLine(mc().player);
		if (expected.equals("none") ? line != null : line == null) {
			throw new IllegalStateException("death screen line: " + line);
		}
		return "death screen line: " + line;
	}

	/** Respawns from the death screen (its Respawn button's action). */
	public static String respawn() {
		mc().player.respawn();
		mc().openScreen(null);
		return "respawned";
	}

	/** Auto Text: what pressing macro {@code slot}'s key sends. */
	public static String autoText(int slot) {
		return "sent: " + Flint.modules().autoText.send(mc(), slot);
	}

	/** Fails unless the world's time of day is {@code ticks} (within 40). */
	public static String expectTime(int ticks) {
		long t = mc().world.getTimeOfDay() % 24000;
		if (Math.abs(t - ticks) > 40) {
			throw new IllegalStateException("time of day " + t);
		}
		return "time of day " + t;
	}

	/** Backups: what the Save backup key does. */
	public static String backupNow() {
		if (!Flint.modules().backups.backupNow(mc())) {
			throw new IllegalStateException("no world to back up");
		}
		return "backing up";
	}

	/** Fails unless the backups folder has a zip of world {@code name}; its size. */
	public static String expectBackup(String name) throws IOException {
		Path dir = mc().gameDir.toPath().resolve("backups");
		try (Stream<Path> list = Files.exists(dir) ? Files.list(dir) : Stream.<Path>empty()) {
			Path zip = list.filter(p -> p.getFileName().toString().endsWith("_" + name + ".zip")).findFirst().orElse(null);
			if (zip == null) {
				throw new IllegalStateException("no backup of " + name + " in " + dir);
			}
			return "backup " + zip.getFileName() + " " + Files.size(zip) + " bytes";
		}
	}

	/** Cull Logs: {@code n} old .log.gz files (10 days old and more) in the logs folder. */
	public static String oldLogs(int n) throws IOException {
		Path logs = Files.createDirectories(mc().gameDir.toPath().resolve("logs"));
		long day = 24 * 3600_000L;
		for (int i = 0; i < n; i++) {
			Path p = logs.resolve("2026-01-" + (10 + i) + "-qa.log.gz");
			Files.write(p, new byte[] {31, -117});
			Files.setLastModifiedTime(p, FileTime.fromMillis(System.currentTimeMillis() - (10 + n - i) * day));
		}
		return logs("made " + n);
	}

	/** How many of the QA's old logs are left. */
	public static String logs(String what) throws IOException {
		try (Stream<Path> list = Files.list(mc().gameDir.toPath().resolve("logs"))) {
			return what + ": qa logs left " + list.filter(p -> p.getFileName().toString().endsWith("-qa.log.gz")).count();
		}
	}

	/** Fails unless exactly {@code n} of the QA's old logs are left. */
	public static String expectLogs(int n) throws IOException {
		String said = logs("check");
		if (!said.endsWith(" " + n)) {
			throw new IllegalStateException(said + " (expected " + n + ")");
		}
		return said;
	}

	/** Item Despawn: one sample of the dropped items (how many, how many left out this frame); the samples add up. */
	public static String despawnSample() {
		int items = 0;
		for (Entity e : mc().world.entities) {
			if (e instanceof ItemEntity) {
				items++;
				despawnSamples++;
				if (Flint.modules().itemDespawn.hidden(((ItemEntity) e).getAge())) {
					despawnHidden++;
				}
			}
		}
		return "items " + items + ", samples " + despawnSamples + ", hidden " + despawnHidden;
	}

	/** Fails unless some samples were hidden and some shown ({@code expect} "flash"), or none hidden ("none"); starts over. */
	public static String expectDespawn(String expect) {
		String said = "samples " + despawnSamples + ", hidden " + despawnHidden;
		boolean flashed = despawnHidden > 0 && despawnHidden < despawnSamples;
		despawnSamples = 0;
		despawnHidden = 0;
		if (expect.equals("flash") != flashed) {
			throw new IllegalStateException(said + " (expected " + expect + ")");
		}
		return said;
	}

	/** Fails unless hotbar slot {@code slot} holds {@code id} ("empty" for nothing). */
	public static String expectSlot(int slot, String id) {
		ItemStack stack = mc().player.inventory.getItem(slot);
		String has = stack == null || stack.getItem() == null ? "empty"
			: String.valueOf(net.minecraft.item.Item.REGISTRY.getKey(stack.getItem()));
		if (!has.equals(id)) {
			throw new IllegalStateException("slot " + slot + " has " + has + " (expected " + id + ")");
		}
		return "slot " + slot + ": " + has;
	}

	/** Reconnect: a disconnection from {@code host} (port 25565), as a server kicking you shows it. */
	public static String disconnected(String host) {
		Flint.modules().reconnect.connecting(host, 25565, null);
		mc().openScreen(new DisconnectedScreen(new MultiplayerScreen(new TitleScreen()), "connect.failed", new LiteralText("QA: disconnected")));
		return "disconnected from " + host;
	}

	/** The Reconnect button's label on the shown screen ("none" without one); fails unless it starts with {@code expected}. */
	public static String reconnectButton(String expected) {
		String label = "none";
		if (mc().screen != null) {
			for (ButtonWidget b : ((com.flintclient.legacy.mixin.ScreenButtonsAccessor) mc().screen).flint$buttons()) {
				if (b.id == Reconnect.BUTTON_ID) {
					label = b.message;
				}
			}
		}
		if (!label.startsWith(expected.replace('_', ' '))) {
			throw new IllegalStateException("reconnect button: " + label + " (expected " + expected + ")");
		}
		return "reconnect button: " + label + " on " + mc().screen;
	}

	/** Clicks the Reconnect button. */
	public static String pressReconnect() {
		Flint.modules().reconnect.pressed();
		return "pressed; screen " + mc().screen;
	}

	/** Better Sounds: the factor of sound {@code id}; fails unless it is {@code expected} hundredths. */
	public static String soundFactor(String id, int expected) {
		float k = Flint.modules().betterSounds.factor(id);
		if (Math.round(k * 100) != expected) {
			throw new IllegalStateException("factor of " + id + " " + k + " (expected " + expected / 100F + ")");
		}
		return "factor of " + id + " " + k;
	}

	/** Scrollable Tooltips: a screen showing a {@code lines}-line tooltip at (40, 40), as an item with long lore shows one. */
	public static String tooltipScreen(int lines) {
		final java.util.List<String> text = new java.util.ArrayList<String>();
		text.add("§bQA tooltip, " + lines + " lines");
		for (int i = 1; i < lines; i++) {
			text.add("§7Line " + (i + 1) + " of " + lines + (i % 7 == 0 ? " §e(a much longer line so the box is wide)" : ""));
		}
		mc().openScreen(new net.minecraft.client.gui.screen.Screen() {
			@Override
			public void render(int mouseX, int mouseY, float tickDelta) {
				renderBackground();
				renderTooltip(text, 40, 40);
				super.render(mouseX, mouseY, tickDelta);
			}
		});
		return "tooltip screen, " + lines + " lines";
	}

	/** A wheel notch ({@code notches}, positive up) as the screen would get it; fails unless the tooltip took it ({@code expect}). */
	public static String tooltipWheel(int notches, boolean expect) {
		boolean took = Flint.modules().scrollableTooltips.wheel(notches);
		String said = "wheel " + notches + " -> " + took + ", offset " + Flint.modules().scrollableTooltips.scroll.offsetX() + ","
			+ Flint.modules().scrollableTooltips.scroll.offsetY() + ", scale " + Flint.modules().scrollableTooltips.scroll.scale();
		if (took != expect) {
			throw new IllegalStateException(said + " (expected " + expect + ")");
		}
		return said;
	}

	/** Menu Blur: the blur's last run (QA log). */
	public static String blur() {
		return MenuBlur189.describe();
	}
}
