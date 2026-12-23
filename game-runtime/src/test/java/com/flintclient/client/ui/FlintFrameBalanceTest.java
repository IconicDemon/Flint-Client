package com.flintclient.client.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A kit screen begins its Flint frame in {@code paintBackground} and ends it at the end of its paint. A {@code paint} that leaves
 * early (its close finished, or it failed) must end that frame itself: otherwise the shape atlas keeps batching new shapes with
 * no upload, and in a world with no HUD mods nothing else ends a frame, so every Friends card after that drew with no panel,
 * edge or shadow (12-21, r9b). This checks every {@code paint} override that calls {@code finishClose()} and returns.
 */
class FlintFrameBalanceTest {
	/** A paint override, up to its first early {@code finishClose(); return;} (bodies here are short; 40 lines is plenty). */
	private static final Pattern EARLY_CLOSE = Pattern.compile(
		"void paint\\([^)]*\\)\\s*\\{((?:(?!\\n\\t}\\n).){0,2000}?)finishClose\\(\\);\\s*return;", Pattern.DOTALL);

	private static Path gameRuntime() {
		for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
			if (Files.isRegularFile(dir.resolve("src/mc189/shared-sources.rules")) && Files.isDirectory(dir.resolve("src/client/java"))) {
				return dir;
			}
		}
		throw new IllegalStateException("no game-runtime folder above " + Path.of("").toAbsolutePath());
	}

	@Test
	void aPaintThatClosesEarlyEndsItsFlintFrame() throws IOException {
		Path root = gameRuntime().resolve("src/client/java");
		List<String> missing = new ArrayList<>();
		int checked = 0;
		try (Stream<Path> files = Files.walk(root)) {
			for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
				String source = Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
				Matcher m = EARLY_CLOSE.matcher(source);
				while (m.find()) {
					checked++;
					if (!m.group(1).contains("FlintFrame.end()")) {
						int line = source.substring(0, m.end()).split("\n", -1).length;
						missing.add(root.relativize(file) + ":" + line);
					}
				}
			}
		}
		// DsScreen, FlintMenu, ModMenuScreen and WindowScreen at least: the check must see them.
		assertTrue(checked >= 4, "found only " + checked + " paint overrides that close early: the pattern no longer matches them");
		assertTrue(missing.isEmpty(), "paint closes early without FlintFrame.end(): " + missing);
	}

	@Test
	void theKitScreenEndsItsFrameEvenWhenAPaintThrows() throws IOException {
		String source = Files.readString(gameRuntime().resolve("src/client/java/com/flintclient/client/ui/kit/KitScreen.java"),
			StandardCharsets.UTF_8).replace("\r\n", "\n");
		int paint = source.indexOf("private void paintScreen(");
		assertTrue(paint >= 0, "KitScreen.paintScreen not found");
		int end = source.indexOf("\n\t}\n", paint);
		String body = source.substring(paint, end);
		int lastFinally = body.lastIndexOf("} finally {");
		assertTrue(lastFinally >= 0 && body.indexOf("FlintFrame.end()", lastFinally) > lastFinally,
			"KitScreen.paintScreen must end its Flint frame in its finally block");
	}
}
