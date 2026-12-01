package com.flintclient.legacy.pov;

import com.flintclient.client.clips.pov.PovTimeline;
import com.flintclient.client.clips.pov.PovViewer;
import com.flintclient.client.clips.pov.PovWorld;
import com.flintclient.legacy.Flint;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleConsumer;
import net.minecraft.client.Minecraft;

/**
 * 1.8.9's POV viewer ({@link PovViewer.Impl}): reads the clip's two sidecars off the render thread, refuses a clip it can't
 * re-render exactly (another game version's block ids, or a block log that didn't reach back to the clip's start: then POV stays
 * off for that clip, it never shows guessed surroundings), builds the clip's world and opens {@link PovScreen189}.
 */
public final class PovViewer189 implements PovViewer.Impl {
	private static String lastError;

	private PovViewer189() {
	}

	/** Whether a POV is open now (toasts and notices stay out of it). */
	public static boolean viewing() {
		return PovSession189.current() != null;
	}

	public static void install() {
		PovViewer.install(new PovViewer189());
	}

	@Override
	public boolean open(Path clipFolder, String whoKey, double clipSeconds, DoubleConsumer onBack) {
		Minecraft mc = Minecraft.getInstance();
		CompletableFuture.supplyAsync(() -> {
			try {
				return new Object[] {PovTimeline.read(clipFolder.resolve(PovViewer.TIMELINE)), PovWorld.read(clipFolder.resolve(PovViewer.WORLD))};
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		}).whenComplete((files, error) -> mc.executeTask(() -> {
			if (error != null) {
				refuse("This clip's POV data couldn't be read", error);
				return;
			}
			PovTimeline timeline = (PovTimeline) files[0];
			PovWorld world = (PovWorld) files[1];
			if (!PovRecorder189.GAME_VERSION.equals(world.gameVersion)) {
				refuse("This clip was recorded in Minecraft " + world.gameVersion + ": watch its POV there", null);
				return;
			}
			if (!world.exact) {
				refuse("This clip's world wasn't fully recorded, so its POV can't be shown exactly", null);
				return;
			}
			try {
				PovSession189 session = new PovSession189(timeline, world, clipFolder.getFileName().toString(), whoKey);
				PovSession189.begin(session);
				mc.openScreen(new PovScreen189(session, clipSeconds * 1000.0, onBack));
				lastError = null;
			} catch (Exception | LinkageError e) {
				refuse("This clip's POV couldn't be built", e);
			}
		}));
		return true;
	}

	private static void refuse(String why, Throwable error) {
		lastError = why;
		Flint.LOG.warn("Flint: POV: " + why, error);
		Minecraft mc = Minecraft.getInstance();
		if (mc.gui != null && mc.world != null) {
			mc.gui.getChat().addMessage(new net.minecraft.text.LiteralText("§6Flint POV: §f" + why));
		}
	}

	// ---- QA (dev tours) ----

	/** QA: opens a clip folder's POV for a person: "local", a name, or a timeline key. */
	public static String qaOpen(String folder, String who, float seconds) {
		Path dir = Path.of(folder);
		String key = who;
		try {
			PovTimeline tl = PovTimeline.read(dir.resolve(PovViewer.TIMELINE));
			for (PovTimeline.Actor a : tl.actors) {
				if (who.equals("local") ? a.local : a.name.equalsIgnoreCase(who) || a.key.equals(who) || a.type.endsWith(":" + who)) {
					key = a.key;
					break;
				}
			}
		} catch (Exception e) {
			return "no timeline: " + e;
		}
		return PovViewer.open(dir, key, seconds, s -> Flint.LOG.info("Flint: POV QA back at {} s", s)) ? "opening " + key : "not opened";
	}

	/** QA: who is in a clip folder's timeline (key, name, type, ticks present). */
	public static String qaWho(String folder) throws Exception {
		PovTimeline tl = PovTimeline.read(Path.of(folder).resolve(PovViewer.TIMELINE));
		PovWorld w = PovWorld.read(Path.of(folder).resolve(PovViewer.WORLD));
		StringBuilder out = new StringBuilder(tl.ticks() + " ticks, " + w.chunks.size() + " chunks, " + w.changes.size() + " changes, exact "
			+ w.exact + ":");
		for (PovTimeline.Actor a : tl.actors) {
			out.append(' ').append(a.key).append('=').append(a.name).append('/').append(a.type);
		}
		return out.toString();
	}

	/** QA: the open POV's state, or why the last open was refused. */
	public static String qaState() {
		PovSession189 s = PovSession189.current();
		if (s == null) {
			return "no POV open" + (lastError != null ? " (" + lastError + ")" : "");
		}
		return "viewing " + s.who().name + " at " + Math.round(s.timeMs()) + " ms of " + Math.round(s.durationMs()) + ", meshes ready "
			+ s.meshesReady();
	}

	/** QA: counts a block kind around the camera in the clip's world (rollback and replay checks). */
	public static String qaCount(String blockId) {
		PovSession189 s = PovSession189.current();
		return s == null ? "no POV open" : s.count(blockId);
	}

	/** QA: the same count in the live world around you (what the clip's end must match). */
	public static String qaLiveCount(String blockId) {
		Minecraft mc = Minecraft.getInstance();
		net.minecraft.block.Block block = net.minecraft.block.Block.REGISTRY.get(new net.minecraft.resource.Identifier(blockId));
		int n = 0;
		int cx = (int) Math.floor(mc.player.x);
		int cy = (int) Math.floor(mc.player.y);
		int cz = (int) Math.floor(mc.player.z);
		for (int x = cx - 24; x <= cx + 24; x++) {
			for (int y = Math.max(0, cy - 8); y <= cy + 8; y++) {
				for (int z = cz - 24; z <= cz + 24; z++) {
					if (mc.world.getBlockState(new net.minecraft.util.math.BlockPos(x, y, z)).getBlock() == block) {
						n++;
					}
				}
			}
		}
		return "live " + blockId + " x" + n;
	}

	/** QA: seeks the open POV (seconds) and pauses. */
	public static String qaSeek(float seconds) {
		PovSession189 s = PovSession189.current();
		if (s == null) {
			return "no POV open";
		}
		if (Minecraft.getInstance().screen instanceof PovScreen189) {
			((PovScreen189) Minecraft.getInstance().screen).setPlaying(false);
		}
		s.seek(seconds * 1000.0);
		return qaState();
	}

	/** QA: watches from someone else's eyes. */
	public static String qaSwitch(String who) {
		PovSession189 s = PovSession189.current();
		if (s == null) {
			return "no POV open";
		}
		for (PovTimeline.Actor a : s.timeline.actors) {
			if (who.equals("local") ? a.local : a.name.equalsIgnoreCase(who) || a.key.equals(who) || a.type.endsWith(":" + who)) {
				s.switchTo(a.key);
				return qaState();
			}
		}
		return "nobody called " + who;
	}

	/** QA: starts the open POV's export. */
	public static String qaExport() {
		if (!(Minecraft.getInstance().screen instanceof PovScreen189)) {
			return "no POV screen";
		}
		PovScreen189 screen = (PovScreen189) Minecraft.getInstance().screen;
		screen.startExport();
		return screen.exporting() ? "exporting" : "not exporting: " + screen.lastNotice();
	}

	/** QA: the export's state. */
	public static String qaExportState() {
		if (!(Minecraft.getInstance().screen instanceof PovScreen189)) {
			return "no POV screen";
		}
		PovScreen189 screen = (PovScreen189) Minecraft.getInstance().screen;
		return screen.exporting() ? "exporting" : "done: " + screen.lastNotice();
	}
}
