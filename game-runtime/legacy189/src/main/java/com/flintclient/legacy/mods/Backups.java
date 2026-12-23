package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.MoreMods;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.GameFolders;
import com.flintclient.legacy.mixin.MinecraftServerSaveInvoker;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.server.integrated.IntegratedServer;

/**
 * Backups on 1.8.9, the shared module's backend, as on every line (26.x's {@code Mc263MoreMods} backups): a singleplayer world
 * as a .zip in the game's backups folder ("yyyy-MM-dd_HH-mm-ss_World.zip", the world folder at its root, no session.lock), made
 * after the world is saved: with the Save backup key, when you leave the world (Save backup on leave, once its server has stopped
 * and the folder is whole), and on a schedule while you play; then, with Auto cull, this world's backups older than the cull delay
 * go, keeping the newest few. Zipped on a worker thread; one at a time.
 */
public final class Backups extends Module {
	private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT);

	public final Setting.Key saveKey = key(MoreMods.Backups.SAVE_KEY);
	public final Setting.Bool onLeave = bool(MoreMods.Backups.ON_LEAVE);
	public final Setting.Bool scheduled = bool(MoreMods.Backups.SCHEDULED);
	public final Setting.Choice scheduleUnit = option(MoreMods.Backups.SCHEDULE_UNIT);
	public final Setting.Int scheduleAmount = integer(MoreMods.Backups.SCHEDULE_AMOUNT);
	public final Setting.Bool cull = bool(MoreMods.Backups.CULL);
	public final Setting.Int minBackups = integer(MoreMods.Backups.MIN_BACKUPS);
	public final Setting.Choice cullUnit = option(MoreMods.Backups.CULL_UNIT);
	public final Setting.Int cullAmount = integer(MoreMods.Backups.CULL_AMOUNT);

	private final AtomicBoolean busy = new AtomicBoolean();
	private boolean keyDown;
	private Path worldDir;
	private String worldName;
	private IntegratedServer worldServer;
	private boolean backupOnLeave;
	private long nextScheduleCheck;

	public Backups() {
		super(MoreMods.Backups.ID, "backups");
	}

	/** Every client tick, on or off (Flint.tick): the key, the schedule, and the backup after leaving a world. */
	public void everyTick(Minecraft mc) {
		IntegratedServer server = mc.getServer();
		boolean on = enabled();
		if (server != null && mc.world != null) {
			if (server != worldServer || worldDir == null) {
				worldServer = server;
				worldName = server.getWorldSaveName();
				worldDir = mc.gameDir.toPath().resolve("saves").resolve(worldName).toAbsolutePath().normalize();
			}
			backupOnLeave = on && onLeave.on();
			boolean down = on && mc.screen == null && AutoText.held(saveKey.code());
			if (down && !keyDown) {
				backUp(mc, server, "Backed up · ");
			}
			keyDown = down;
			long now = System.currentTimeMillis();
			if (on && scheduled.on() && now >= nextScheduleCheck) {
				nextScheduleCheck = now + 60_000;
				long every = MoreMods.delayMillis(scheduleUnit.index(), scheduleAmount.value());
				if (now - newest(mc, worldName) >= every) {
					backUp(mc, server, "Scheduled backup of ");
				}
			}
			return;
		}
		keyDown = false;
		// Left a singleplayer world: once its server has saved and stopped, its folder is whole; back it up then.
		if (worldDir != null && server == null && mc.world == null) {
			Path dir = worldDir;
			String name = worldName;
			worldDir = null;
			worldServer = null;
			if (backupOnLeave && on) {
				zipLater(mc, dir, name, "Backed up · ");
			}
		}
	}

	/** What the Save backup key does: backs up the singleplayer world you're in; false when there is none. */
	public boolean backupNow(Minecraft mc) {
		IntegratedServer server = mc.getServer();
		if (server == null || worldDir == null) {
			return false;
		}
		backUp(mc, server, "Backed up · ");
		return true;
	}

	/** Saves the world on its server's thread, then zips it on a worker. */
	private void backUp(Minecraft mc, IntegratedServer server, String said) {
		if (busy.get() || worldDir == null) {
			return;
		}
		Path dir = worldDir;
		String name = worldName;
		server.executeTask(() -> {
			if (server.getPlayerManager() != null) {
				server.getPlayerManager().saveAll();
			}
			((MinecraftServerSaveInvoker) server).flint$saveWorlds(true);
			zipLater(mc, dir, name, said);
		});
	}

	private void zipLater(Minecraft mc, Path dir, String name, String said) {
		if (!busy.compareAndSet(false, true)) {
			return;
		}
		boolean cullOld = cull.on();
		int keep = minBackups.value();
		long olderThan = MoreMods.delayMillis(cullUnit.index(), cullAmount.value());
		Path backups = mc.gameDir.toPath().resolve("backups");
		Thread worker = new Thread(() -> {
			String message;
			try {
				Files.createDirectories(backups);
				Path out = backups.resolve(NAME.format(LocalDateTime.now()) + "_" + name + ".zip");
				Path partial = backups.resolve(out.getFileName() + ".part");
				zip(dir, partial, name);
				Files.move(partial, out, StandardCopyOption.REPLACE_EXISTING);
				if (cullOld) {
					String suffix = "_" + name + ".zip";
					CullLogs.cull(backups, p -> p.getFileName().toString().endsWith(suffix), keep, olderThan);
				}
				message = said + name;
			} catch (IOException | RuntimeException e) {
				Flint.LOG.warn("Flint: couldn't back up {}", name, e);
				message = "Couldn't back up · " + name;
			} finally {
				busy.set(false);
			}
			String shown = message;
			mc.executeTask(() -> GameFolders.notice(mc, shown));
		}, "Flint Backups");
		worker.setDaemon(true);
		worker.start();
	}

	/** {@code dir} as a zip with the world folder at its root (as Minecraft's own backups), leaving out the session lock. */
	public static void zip(Path dir, Path out, String root) throws IOException {
		try (OutputStream file = Files.newOutputStream(out); ZipOutputStream zip = new ZipOutputStream(file); Stream<Path> walk = Files.walk(dir)) {
			for (Path p : (Iterable<Path>) walk::iterator) {
				if (!Files.isRegularFile(p) || p.getFileName().toString().equals("session.lock")) {
					continue;
				}
				String entry = root + "/" + dir.relativize(p).toString().replace('\\', '/');
				zip.putNextEntry(new ZipEntry(entry));
				Files.copy(p, zip);
				zip.closeEntry();
			}
		}
	}

	/** When this world's newest backup was made (0 for none). */
	private static long newest(Minecraft mc, String name) {
		Path backups = mc.gameDir.toPath().resolve("backups");
		if (name == null || !Files.isDirectory(backups)) {
			return 0;
		}
		String suffix = "_" + name + ".zip";
		try (Stream<Path> list = Files.list(backups)) {
			return list.filter(p -> p.getFileName().toString().endsWith(suffix)).mapToLong(CullLogs::modified).max().orElse(0);
		} catch (IOException e) {
			return 0;
		}
	}
}
