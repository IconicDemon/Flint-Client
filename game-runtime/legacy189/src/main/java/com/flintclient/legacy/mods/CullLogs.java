package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.MoreMods;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.GameFolders;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;

/**
 * Cull Logs on 1.8.9, the shared module's backend, as on every line: once a session, at start-up or when it is turned on, the
 * logs folder's .log and .log.gz files older than the cull delay go, keeping at least the newest "Min logs" of them; the log in
 * use (latest.log, debug.log) never. On a worker thread; "Removed n old logs" when Show notification is on.
 */
public final class CullLogs extends Module {
	public final Setting.Int minLogs = integer(MoreMods.CullLogs.MIN_LOGS);
	public final Setting.Choice unit = option(MoreMods.CullLogs.UNIT);
	public final Setting.Int amount = integer(MoreMods.CullLogs.AMOUNT);
	public final Setting.Bool notify = bool(MoreMods.CullLogs.NOTIFY);
	private boolean culled;

	public CullLogs() {
		super(MoreMods.CullLogs.ID, "culllogs");
	}

	@Override
	protected void onEnable() {
		if (culled) {
			return;
		}
		culled = true;
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.gameDir == null) {
			return;
		}
		final Path logs = mc.gameDir.toPath().resolve("logs");
		final int keep = minLogs.value();
		final long olderThan = MoreMods.delayMillis(unit.index(), amount.value());
		final boolean say = notify.on();
		Thread worker = new Thread(() -> {
			int removed = cull(logs, p -> {
				String name = p.getFileName().toString();
				return (name.endsWith(".log.gz") || name.endsWith(".log")) && !name.equals("latest.log") && !name.equals("debug.log");
			}, keep, olderThan);
			if (removed > 0 && say) {
				mc.executeTask(() -> GameFolders.notice(mc, "Removed " + removed + (removed == 1 ? " old log" : " old logs")));
			}
		}, "Flint Cull Logs");
		worker.setDaemon(true);
		worker.start();
	}

	/**
	 * Removes the files in {@code dir} that {@code match}, older than {@code olderThanMillis}, keeping at least the {@code keep}
	 * newest of them. Returns how many it removed (the same rule as 26.x's {@code Mc263MoreMods.cull}).
	 */
	public static int cull(Path dir, Predicate<Path> match, int keep, long olderThanMillis) {
		if (!Files.isDirectory(dir)) {
			return 0;
		}
		List<Path> files = new ArrayList<>();
		try (Stream<Path> list = Files.list(dir)) {
			list.filter(Files::isRegularFile).filter(match).forEach(files::add);
		} catch (IOException e) {
			return 0;
		}
		files.sort(Comparator.comparingLong(CullLogs::modified).reversed());
		long cutoff = System.currentTimeMillis() - olderThanMillis;
		int removed = 0;
		for (int i = Math.max(0, keep); i < files.size(); i++) {
			Path file = files.get(i);
			if (modified(file) < cutoff) {
				try {
					Files.deleteIfExists(file);
					removed++;
				} catch (IOException ignored) {
					// In use or locked: left for next time.
				}
			}
		}
		if (removed > 0) {
			Flint.LOG.info("Flint: removed {} old files from {}", removed, dir.getFileName());
		}
		return removed;
	}

	static long modified(Path p) {
		try {
			return Files.getLastModifiedTime(p).toMillis();
		} catch (IOException e) {
			return 0;
		}
	}
}
