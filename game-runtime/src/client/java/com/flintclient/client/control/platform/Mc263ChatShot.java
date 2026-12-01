package com.flintclient.client.control.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.control.feature.ChatShotArea;
import com.flintclient.client.control.feature.Mods;
import com.flintclient.client.control.model.mods.UtilityMods;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.jspecify.annotations.Nullable;

/**
 * Chat's message screenshot: Ctrl + left click on a message in the open chat takes a picture of just that message, as chat
 * shows it (font, colours, heads, background), for the clipboard, the screenshots folder or both. For a frame or two the
 * message's lines are drawn over a solid background (the chat's colour, at full strength) and the pointer is kept off chat
 * so no tooltip covers them; the next client tick reads that frame back, cuts the message out and hands it to a worker
 * thread, which trims it, copies or saves it and says so. A failure turns it off for the session.
 */
public final class Mc263ChatShot {
	private static final int CHAT = Mods.index(UtilityMods.Chat.ID);
	private static final HookGuard GUARD = new HookGuard("chat screenshot", (path, error) -> FlintClient.LOGGER.warn(
		"Flint: the {} hook failed; it's off for this session", path, error));
	private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss", Locale.ROOT);
	/** A request the chat never drew (closed straight away) is dropped after this long. */
	private static final long GIVE_UP_MS = 1500;
	private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "Flint chat screenshot");
		thread.setDaemon(true);
		return thread;
	});

	/** The message being photographed (null: none). */
	private static @Nullable GuiMessage target;
	private static long requestedAt;
	/** Frames drawn with the message on its solid background since the request, and its box in the last one (GUI pixels). */
	private static int frames;
	private static final float[] BOX = new float[4];
	private static boolean boxed;
	/** Waiting for Minecraft's read-back of the frame. */
	private static boolean reading;

	private Mc263ChatShot() {
	}

	private static boolean on() {
		return GUARD.on() && Mods.on(CHAT) && Mods.state(CHAT).option(UtilityMods.Chat.SHOT_CLICK) != 0;
	}

	/** A click in the open chat: Ctrl + left click on a message asks for its picture. True when it was used. */
	public static boolean click(MouseButtonEvent event) {
		if (!on() || event.button() != InputConstants.MOUSE_BUTTON_LEFT || !event.hasControlDown()) {
			return false;
		}
		try {
			GuiMessage message = Mc263Chat.messageAt(event.x(), event.y());
			if (message == null) {
				return false;
			}
			if (target == null && !reading) {
				target = message;
				requestedAt = net.minecraft.util.Util.getMillis();
				frames = 0;
				boxed = false;
			}
			return true;
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			target = null;
			return false;
		}
	}

	/** Whether a picture is being taken (the chat screen keeps the pointer off chat meanwhile). */
	public static boolean busy() {
		return target != null;
	}

	/** A chat line's background: solid for the message being photographed. */
	public static int lineBackground(int argb, GuiMessage.Line line) {
		GuiMessage shot = target;
		if (shot == null || line.parent() != shot && line != Mc263Chat.areaBelow()) {
			return argb;
		}
		return argb & 0xFFFFFF | 0xFF000000;
	}

	/** The open chat is being drawn: where the message is in this frame. */
	public static void drawn() {
		GuiMessage shot = target;
		if (shot == null || reading) {
			return;
		}
		try {
			// A new message sliding in moves the lines while they are drawn: wait until chat is still.
			if (Mc263Chat.slide() > 0) {
				return;
			}
			boxed = Mc263Chat.area(shot, BOX);
			if (boxed) {
				frames++;
			}
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			target = null;
		}
	}

	/** Each client tick (before the next frame is drawn): the last frame, with the message on its solid background, is read. */
	public static void tick() {
		GuiMessage shot = target;
		if (reading && net.minecraft.util.Util.getMillis() - requestedAt > 5 * GIVE_UP_MS) {
			// Minecraft never handed the frame back: give up, so chat's pointer isn't held off it.
			reading = false;
			target = null;
			return;
		}
		if (shot == null || reading) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (!(mc.gui.screen() instanceof net.minecraft.client.gui.screens.ChatScreen)
			|| net.minecraft.util.Util.getMillis() - requestedAt > GIVE_UP_MS) {
			target = null;
			return;
		}
		// A few frames in, the frame read back is surely one drawn with the solid background (a frame may show what was laid
		// out the frame before).
		if (frames < 3 || !boxed) {
			return;
		}
		try {
			float x0 = BOX[0];
			float y0 = BOX[1];
			float x1 = BOX[2];
			float y1 = BOX[3];
			// Frame pixels per GUI pixel: the GUI scale (Flint's half steps included), not the frame over the GUI's rounded size.
			double fractional = com.flintclient.client.platform.GuiScaleState.fractional();
			double guiScale = fractional > 0 ? fractional : mc.getWindow().getGuiScale();
			int destination = Mods.state(CHAT).option(UtilityMods.Chat.SHOT_TO);
			double chatScale = mc.options.chatScale().get();
			reading = true;
			Screenshot.takeScreenshot(com.flintclient.client.compat.McCompat.mainRenderTarget(), image -> {
				int[] pixels = null;
				int[] area = null;
				try {
					area = ChatShotArea.toFrame(x0, y0, x1, y1, guiScale, image.getWidth(), image.getHeight());
					if (area != null) {
						pixels = read(image, area);
					}
				} catch (RuntimeException | LinkageError e) {
					GUARD.fail(e);
				} finally {
					image.close();
					target = null;
					reading = false;
				}
				if (pixels != null) {
					int[] picture = pixels;
					int[] box = area;
					double ratio = guiScale;
					int blank = (int) Math.max(1, Math.floor(ratio * chatScale));
					// Chat's own 4 px left margin: a tag bar in its first half, nothing in its second.
					int margin = (int) Math.floor(3 * ratio * chatScale);
					WORKER.execute(() -> deliver(picture, box[2], box[3], (int) Math.round(4 * ratio), blank, margin, destination));
				}
			});
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			target = null;
			reading = false;
		}
	}

	/** The frame's pixels in {@code area} {x, y, w, h}, rows top first, as ARGB. */
	private static int[] read(NativeImage image, int[] area) {
		int[] out = new int[area[2] * area[3]];
		for (int y = 0; y < area[3]; y++) {
			for (int x = 0; x < area[2]; x++) {
				out[y * area[2] + x] = image.getPixel(area[0] + x, area[1] + y);
			}
		}
		return out;
	}

	/** On the worker: the picture trimmed to its text, then copied and/or saved, and a popup saying where it went. */
	private static void deliver(int[] pixels, int width, int height, int pad, int blank, int margin, int destination) {
		String said;
		try {
			int background = ChatShotArea.background(pixels, width, margin, blank);
			ChatShotArea.clearTop(pixels, width, height, blank, margin, background);
			int w = ChatShotArea.trimmedWidth(pixels, width, height, pad, background);
			BufferedImage image = new BufferedImage(w, height, BufferedImage.TYPE_INT_ARGB);
			image.setRGB(0, 0, w, height, ChatShotArea.cropColumns(pixels, width, height, w), 0, w);
			boolean toClipboard = destination != 1;
			boolean toFile = destination != 0;
			boolean copied = toClipboard && Mc263ScreenshotClipboard.copyImage(image);
			File saved = toFile || toClipboard && !copied ? save(image) : null;
			if (toClipboard && !copied) {
				said = saved != null ? "No clipboard here: saved to screenshots" : "Couldn't copy the message";
			} else if (copied && saved != null) {
				said = "Message copied and saved to screenshots";
			} else if (copied) {
				said = "Message copied as an image";
			} else {
				said = saved != null ? "Message saved to screenshots" : "Couldn't save the message";
			}
		} catch (Exception | LinkageError e) {
			FlintClient.LOGGER.warn("Flint: couldn't take the message's picture", e);
			said = "Couldn't take the message's picture";
		}
		Mc263NoticeToast.show(said);
	}

	/** The picture as a PNG in the game's screenshots folder; null when it couldn't be written. */
	private static @Nullable File save(BufferedImage image) {
		try {
			File folder = new File(Minecraft.getInstance().gameDirectory, "screenshots");
			if (!folder.isDirectory() && !folder.mkdirs()) {
				return null;
			}
			String stem = LocalDateTime.now().format(NAME) + "_chat";
			File file = new File(folder, stem + ".png");
			for (int i = 2; file.exists(); i++) {
				file = new File(folder, stem + "_" + i + ".png");
			}
			return javax.imageio.ImageIO.write(image, "png", file) ? file : null;
		} catch (Exception | LinkageError e) {
			FlintClient.LOGGER.warn("Flint: couldn't save the message's picture", e);
			return null;
		}
	}
}
