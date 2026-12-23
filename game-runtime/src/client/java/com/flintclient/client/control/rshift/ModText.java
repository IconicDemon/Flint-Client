package com.flintclient.client.control.rshift;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The words the Library shows for a project, from what Modrinth or CurseForge send (their authors' own text) and from an
 * installed file's version string. Pure (no game classes), so rows, the detail sheet and tests share it.
 *
 * <ul>
 *   <li>{@link #description}: an author's summary without the sentences that point players at another client or launcher
 *       ("…, best with X Client.", "Works best with X Client.", "Made for X Launcher."). Dropped by the sentence's wording, never by a name, so Flint
 *       never names another product and no list of names needs keeping.</li>
 *   <li>{@link #version}: "Version 0.9.4" from a file's version string such as "mc26.4-0.9.4-fabric", without the game
 *       version, the loader or the build tag.</li>
 * </ul>
 */
public final class ModText {
	private ModText() {
	}

	/**
	 * A sentence that recommends another client or launcher to run the project with: the wording ("best with", "works best
	 * with", "made for", any case) then a capitalised name ending in "Client" or "Launcher" ("Acme Client", "AcmeClient"). "Made for
	 * bridging" or "Looks best with shaders" are an author's own words and stay.
	 */
	private static final Pattern PROMO = Pattern.compile(
		"(?i:\\b(?:works best with|best with|made for))\\s+(?:the\\s+)?(?:[A-Z][\\w'.+-]*\\s+){0,3}(?=[A-Z])[\\w'.+-]*(?:Client|Launcher)\\b");
	/** {@code text} cut into sentences: one ends at . ! or ? followed by a space or the end ("v1.2" stays whole). */
	static List<String> sentences(String text) {
		List<String> out = new ArrayList<>();
		int start = 0;
		int n = text.length();
		for (int i = 0; i < n; i++) {
			char ch = text.charAt(i);
			if ((ch == '.' || ch == '!' || ch == '?') && (i + 1 == n || Character.isWhitespace(text.charAt(i + 1)))) {
				String s = text.substring(start, i + 1).strip();
				if (!s.isEmpty()) {
					out.add(s);
				}
				start = i + 1;
			}
		}
		String rest = text.substring(Math.min(start, n)).strip();
		if (!rest.isEmpty()) {
			out.add(rest);
		}
		return out;
	}

	/**
	 * {@code raw} with every sentence that recommends another client or launcher dropped, spaces tidied. When every sentence
	 * is such a recommendation the result is empty (the row then shows no summary rather than an advert).
	 */
	public static String description(String raw) {
		if (raw == null || raw.isBlank()) {
			return "";
		}
		String text = raw.replace('\n', ' ').replace('\r', ' ').replaceAll("\\s+", " ").strip();
		List<String> kept = new ArrayList<>();
		for (String s : sentences(text)) {
			if (!PROMO.matcher(s).find()) {
				kept.add(s);
			}
		}
		String out = String.join(" ", kept).strip();
		// A lone trailing comma or dash left from a clause ("Fast, ") reads as cut off.
		return out.replaceAll("[,;:\\-–—]+$", "").strip();
	}

	/**
	 * Remote text made fit for the UI face: NFKC first (an author's "𝚃𝚑𝚎" mathematical letters, full-width forms and
	 * ligatures become plain "The"), then the symbols the face can't draw ({@code covers} false: emoji, pictographs) dropped,
	 * spaces tidied. A line with one such character would otherwise be drawn whole in Minecraft's pixel font. Letters are
	 * never dropped: when the face can't draw a letter (Russian, Chinese) the text would come out in fragments, so it is
	 * empty instead and the caller shows its own words (a title its slug, a summary none). Pure.
	 */
	public static String display(String raw, java.util.function.IntPredicate covers) {
		if (raw == null || raw.isEmpty()) {
			return "";
		}
		String n = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKC);
		StringBuilder out = new StringBuilder(n.length());
		for (int i = 0; i < n.length();) {
			int cp = n.codePointAt(i);
			i += Character.charCount(cp);
			if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
				out.append(' ');
			} else if (covers.test(cp)) {
				out.appendCodePoint(cp);
			} else if (Character.isLetter(cp)) {
				return "";
			}
		}
		return out.toString().replaceAll(" {2,}", " ").strip();
	}

	/** A version part that is the game's or a loader's, not the project's own. */
	private static final Pattern NOT_OWN = Pattern.compile("^(?:mc\\d.*|minecraft.*|fabric|forge|neoforge|quilt|ornithe|legacy|iris|optifine|universal|all)$",
		Pattern.CASE_INSENSITIVE);
	private static final Pattern NUMBERED = Pattern.compile("^v?(\\d+(?:\\.\\d+)+|\\d+)$", Pattern.CASE_INSENSITIVE);

	/**
	 * "Version 0.9.4" for an installed file's version string ({@code raw}, as the app reports it: "mc26.4-0.9.4-fabric",
	 * "0.6.2+1.21.1", "v2.3.1"). The game version {@code game} ("26.4", may be empty) and loader tags are left out. Empty when
	 * nothing version-like is there (then a row shows no version, never a file name or an id).
	 */
	public static String version(String raw, String game) {
		if (raw == null || raw.isBlank()) {
			return "";
		}
		String g = game == null ? "" : game.strip();
		for (String p : raw.strip().split("[\\s+_\\-]+")) {
			if (p.isEmpty() || NOT_OWN.matcher(p).matches()) {
				continue;
			}
			Matcher n = NUMBERED.matcher(p);
			// The game version comes first in some names ("1.21.1-0.6.2"): skip it and keep looking for the project's own.
			if (n.matches() && !n.group(1).equalsIgnoreCase(g)) {
				return "Version " + n.group(1);
			}
		}
		return "";
	}
}
