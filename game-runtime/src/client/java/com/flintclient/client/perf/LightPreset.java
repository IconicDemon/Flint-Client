package com.flintclient.client.perf;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.model.IntSetting;
import com.flintclient.client.control.model.SettingDescriptor;
import com.flintclient.client.control.model.VideoOptions;
import com.flintclient.client.control.store.ControlSettings;
import com.flintclient.client.platform.HostScreen;
import com.flintclient.client.platform.MinecraftOptions;
import com.flintclient.client.platform.Services;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Light settings for a weak computer, on a new profile only: very weak PCs must run fast, and a profile the player already
 * has is never changed behind their back. The launcher marks each profile it creates (a {@value #MARKER} file in its folder,
 * app {@code data.rs NEW_PROFILE_MARKER}; on a computer with 4 GB or less it also gives the profile a 2 GB heap). The first
 * time a game starts there, once its first screen shows, Flint reads the computer: installed memory, processor threads and
 * the graphics card Minecraft draws with. On a weak one (6 GB or less, 4 threads or fewer, or an integrated, old or software
 * graphics card) the profile starts with:
 * <ul>
 * <li>render distance 8 and simulation distance 6 (6 and 5 on the weakest: 4 GB, 2 threads or a software renderer), never
 * raised;</li>
 * <li>Fast graphics, clouds off, particles decreased, no entity shadows, biome blend 3×3;</li>
 * <li>other players' Store cosmetics hidden, Flint's menu blur and transition blur off.</li>
 * </ul>
 * A notice says so (the Right Shift menu changes any of it back). The marker then becomes {@code flint-new-profile.done},
 * with what was decided, so this runs once. Flint never installs shaders. Per frame: one field read.
 */
public final class LightPreset {
	/** The file the launcher puts in a new profile's folder. */
	static final String MARKER = "flint-new-profile";

	/** 0: not looked for the marker yet; 1: a new profile, waiting for the first screen; 2: done for this session. */
	private static int state;
	private static @Nullable Path dir;

	private LightPreset() {
	}

	/** Every frame (render thread). */
	public static void frame() {
		if (state == 2) {
			return;
		}
		try {
			if (state == 0) {
				Path gameDir = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir();
				state = Files.exists(gameDir.resolve(MARKER)) ? 1 : 2;
				dir = gameDir;
				return;
			}
			// Once the loading is over and the title screen (or any screen) shows: Minecraft's options are loaded and settled.
			if (HostScreen.current() == null) {
				return;
			}
			state = 2;
			Path gameDir = dir;
			if (gameDir != null) {
				run(gameDir);
			}
		} catch (RuntimeException | LinkageError e) {
			state = 2;
			FlintLog.LOGGER.warn("Flint: couldn't check a new profile's settings for this computer", e);
		}
	}

	private static void run(Path gameDir) {
		long totalMb = totalMemoryMb();
		int threads = Runtime.getRuntime().availableProcessors();
		String gpu = "";
		try {
			gpu = Services.gpu();
		} catch (RuntimeException | LinkageError e) {
			// Decided from the memory and processors alone.
		}
		String why = weak(totalMb, threads, gpu);
		String decision;
		if (why == null) {
			decision = "defaults (" + totalMb + " MB, " + threads + " threads, " + gpu + ")";
		} else {
			boolean weakest = weakest(totalMb, threads, gpu);
			List<String> applied = apply(weakest);
			decision = "light settings (" + why + "): " + String.join(", ", applied);
			Services.notice("Light settings for this PC · Render distance " + (weakest ? 6 : 8)
				+ ", Fast graphics, others' cosmetics hidden. Change them in " + com.flintclient.client.platform.MenuHost.menuRef());
		}
		FlintLog.LOGGER.info("Flint: a new profile on this computer starts with {}", decision);
		try {
			Files.writeString(gameDir.resolve(MARKER + ".done"), decision + "\n", StandardCharsets.UTF_8);
			Files.deleteIfExists(gameDir.resolve(MARKER));
		} catch (java.io.IOException e) {
			FlintLog.LOGGER.warn("Flint: couldn't mark the new profile's settings as done ({})", e.toString());
		}
	}

	/** The light settings, each only where it lowers what is set now; what changed, for the log. */
	private static List<String> apply(boolean weakest) {
		List<String> applied = new ArrayList<>();
		MinecraftOptions.menuOpened();
		try {
			// The preset first: on newer versions it sets the quality options too, which the lines below then lower further.
			setIndex(VideoOptions.GRAPHICS, 0, applied);
			lower(VideoOptions.RENDER_DISTANCE, weakest ? 6 : 8, applied);
			lower(VideoOptions.SIMULATION_DISTANCE, weakest ? 5 : 6, applied);
			setIndex(VideoOptions.CLOUDS, 0, applied);
			if (MinecraftOptions.has(VideoOptions.PARTICLES) && MinecraftOptions.get(VideoOptions.PARTICLES) instanceof Integer all && all == 0) {
				setIndex(VideoOptions.PARTICLES, 1, applied);
			}
			if (MinecraftOptions.has(VideoOptions.ENTITY_SHADOWS) && MinecraftOptions.set(VideoOptions.ENTITY_SHADOWS, Boolean.FALSE)) {
				applied.add("entity shadows off");
			}
			lower(VideoOptions.BIOME_BLEND, 1, applied);
		} finally {
			// options.txt written now, as when the menu closes.
			MinecraftOptions.menuClosed();
		}
		ControlSettings settings = ControlState.settings();
		if (settings.setGame(GameOptions.OTHERS_COSMETICS, Boolean.FALSE)) {
			applied.add("others' cosmetics hidden");
		}
		if (settings.setGame(GameOptions.MENU_BLUR, 0)) {
			applied.add("menu blur off");
		}
		if (settings.transitionBlur()) {
			settings.setTransitionBlur(false);
			applied.add("transition blur off");
		}
		if (settings.gameplayBlur()) {
			settings.setGameplayBlur(false);
			applied.add("motion blur off");
		}
		ControlState.saveAll();
		return applied;
	}

	private static void lower(IntSetting option, int most, List<String> applied) {
		if (MinecraftOptions.has(option) && MinecraftOptions.get(option) instanceof Integer now && now > most && MinecraftOptions.set(option, most)) {
			applied.add(option.id() + " " + most);
		}
	}

	private static void setIndex(SettingDescriptor<?> option, int index, List<String> applied) {
		if (MinecraftOptions.has(option) && MinecraftOptions.set(option, index)) {
			applied.add(option.id() + " " + index);
		}
	}

	private static long totalMemoryMb() {
		try {
			if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
				return os.getTotalMemorySize() / (1024 * 1024);
			}
		} catch (RuntimeException | LinkageError e) {
			// Unknown: decided without it.
		}
		return 0;
	}

	/** Why this computer counts as weak (memory, threads, graphics card), or null when it doesn't. 0: not known. */
	static @Nullable String weak(long totalMb, int threads, @Nullable String gpu) {
		List<String> why = new ArrayList<>();
		if (totalMb > 0 && totalMb <= 6 * 1024 + 512) {
			why.add(totalMb + " MB of memory");
		}
		if (threads > 0 && threads <= 4) {
			why.add(threads + " processor threads");
		}
		if (gpu != null && weakGpu(gpu)) {
			why.add(gpu.strip());
		}
		return why.isEmpty() ? null : String.join(", ", why);
	}

	/** The weakest computers get shorter distances still: 4 GB or less, two threads, or no graphics card at all. */
	static boolean weakest(long totalMb, int threads, @Nullable String gpu) {
		return totalMb > 0 && totalMb <= 4 * 1024 + 512 || threads > 0 && threads <= 2 || gpu != null && software(gpu);
	}

	/**
	 * An integrated graphics chip (Intel HD, UHD and Iris; AMD's Radeon Graphics and Vega APUs; phone-class chips), an old or
	 * entry card (NVIDIA GT and MX, the 3-digit laptop GeForce 7xxM to 9xxM, GTX 400 to 600, Radeon HD and R5/R7), Ryzen APUs
	 * named "RX Vega 3" to "11", Linux's nouveau driver (it can't raise an NVIDIA card's clocks), or software rendering. Intel
	 * Arc, NVIDIA RTX and GTX 700 on, AMD RX (RX Vega 56/64 and Vega M too) and Apple's own chips aren't.
	 */
	static boolean weakGpu(String gpu) {
		String g = gpu.toLowerCase(Locale.ROOT);
		if (software(g)) {
			return true;
		}
		// Ryzen 2000/3000 APUs on older AMD drivers ("AMD Radeon(TM) RX Vega 11 Graphics"), not the RX Vega 56/64 cards.
		if (g.matches(".*\\brx vega (3|6|7|8|10|11)\\b.*")) {
			return true;
		}
		if (g.contains("intel")) {
			return !g.contains("arc");
		}
		if (g.contains("radeon") || g.contains("amd")) {
			return !g.matches(".*\\brx\\b.*|.*\\brx ?\\d.*|.*\\br9\\b.*|.*radeon pro.*|.*radeon vii.*");
		}
		if (g.matches(".*\\bgt \\d.*|.*\\bmx ?\\d{2,3}.*|.*gtx [456]\\d\\d\\b.*|.*geforce [89]\\d{3}.*|.*quadro (nvs|k\\d).*"
			+ "|.*geforce \\d{3}mx?\\b.*|.*\\b\\d{3}mx\\b.*")) {
			return true;
		}
		// Linux's nouveau driver names only the chip ("NV117", "NVE7"), or says nouveau.
		if (g.matches("nv[0-9a-f]{2,3}\\b.*") || g.contains("nouveau")) {
			return true;
		}
		return g.contains("mali") || g.contains("adreno") || g.contains("powervr") || g.contains("videocore");
	}

	private static boolean software(String gpu) {
		String g = gpu.toLowerCase(Locale.ROOT);
		return g.contains("llvmpipe") || g.contains("softpipe") || g.contains("swiftshader") || g.contains("basic render")
			|| g.contains("gdi generic");
	}
}
