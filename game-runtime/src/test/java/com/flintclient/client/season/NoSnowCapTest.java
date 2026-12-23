package com.flintclient.client.season;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Flint's mark is always the real three-facet mark (owner): no season puts a snow cap on it, on any screen, and no
 * window or button gets frost (audits G10 and E-3). The season dresses the menu background only.
 */
class NoSnowCapTest {
	/**
	 * A call to a snow cap or frost helper, the old "is the mark capped" switch, the season's line over the title logo
	 * ("Winter Event", greetings, the countdown) or the glowing Christmas bulbs (code only, not comments).
	 */
	private static final Pattern DRESSING = Pattern.compile(
		"\\bsnowCap\\w*\\s*\\(|\\bSeasonScene\\s*\\.\\s*capped\\s*\\(|\\bfrostEdge\\s*\\(|\\bpaintGreeting\\s*\\(|\\bpaintLights\\s*\\(|\\bSeason\\s*\\.\\s*greeting\\s*\\(");

	@Test
	void theSeasonNeverDressesFlintsMarkOrTheUi() throws IOException {
		Path runtime = gameRuntime();
		List<String> problems = new ArrayList<>();
		for (String dir : List.of("src/client/java", "src/mc189/java", "legacy189/src", "legacy/src")) {
			Path root = runtime.resolve(dir);
			if (!Files.isDirectory(root)) {
				continue;
			}
			try (Stream<Path> walk = Files.walk(root)) {
				for (Path file : walk.filter(p -> p.toString().endsWith(".java")).toList()) {
					if (DRESSING.matcher(Files.readString(file, StandardCharsets.UTF_8)).find()) {
						problems.add(runtime.relativize(file).toString().replace('\\', '/'));
					}
				}
			}
		}
		assertEquals(List.of(), problems, "a season dresses the background, never Flint's mark or the UI");

		String canvas = Files.readString(runtime.resolve("src/client/java/com/flintclient/client/render/Canvas.java"), StandardCharsets.UTF_8);
		int at = canvas.indexOf("public void mark(");
		assertTrue(at >= 0, "Canvas.mark is where every screen draws the mark");
		String body = canvas.substring(at, canvas.indexOf("\n\t}", at));
		assertTrue(!body.contains("Season"), "Canvas.mark draws the plain mark whatever the season");
	}

	private static Path gameRuntime() {
		for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
			if (Files.isDirectory(dir.resolve("src/client/java/com/flintclient/client/season"))) {
				return dir;
			}
		}
		throw new IllegalStateException("no game-runtime folder above " + Path.of("").toAbsolutePath());
	}
}
