package com.flintclient.client.control.feature;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Streamer Mode's text rules, pure Java (every line): a piece of text with the server you're on (its address, any name under
 * the same domain, its IP), and optionally every IP and email address, replaced by {@link #HIDDEN}. Text with nothing to hide
 * comes back as the same string, so callers can compare by identity.
 */
public final class StreamerMask {
	/** What hidden text shows as: plain ASCII, so Minecraft's font draws it the same on every line. */
	public static final String HIDDEN = "[hidden]";

	/** A host name: labels of letters, digits and hyphens joined by dots, ending in a letter label; an optional port. */
	private static final Pattern DOMAIN = Pattern.compile(
		"(?<![A-Za-z0-9.@-])(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)+[A-Za-z][A-Za-z0-9-]{0,62}(?::\\d{1,5})?(?![A-Za-z0-9-])");
	/** An IPv4 address with an optional port (not part of a longer dotted number such as a version "1.21.11.0.1"). */
	private static final Pattern IPV4 = Pattern.compile(
		"(?<![\\d.])(?:(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(?::\\d{1,5})?(?![\\d]|\\.\\d)");
	/** An email address. */
	private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}");

	private StreamerMask() {
	}

	/**
	 * {@code text} with {@code server}'s address hidden (when given) and, with {@code anyAddress}, every IP and email address too.
	 * The same string when nothing matched.
	 */
	public static String apply(String text, @Nullable String server, boolean anyAddress) {
		if (text.isEmpty() || text.indexOf('.') < 0 && text.indexOf('@') < 0) {
			return text;
		}
		String out = text;
		if (anyAddress) {
			out = replace(EMAIL, out);
		}
		String host = host(server);
		if (host != null || anyAddress) {
			out = replace(IPV4, out, anyAddress ? null : host);
		}
		if (host != null && !isIp(host)) {
			String domain = baseDomain(host);
			Matcher m = DOMAIN.matcher(out);
			StringBuilder b = null;
			int copied = 0;
			while (m.find()) {
				String found = m.group();
				int colon = found.indexOf(':');
				String name = (colon >= 0 ? found.substring(0, colon) : found).toLowerCase(Locale.ROOT);
				if (name.equals(domain) || name.endsWith("." + domain)) {
					if (b == null) {
						b = new StringBuilder(out.length());
					}
					b.append(out, copied, m.start()).append(HIDDEN);
					copied = m.end();
				}
			}
			if (b != null) {
				out = b.append(out, copied, out.length()).toString();
			}
		}
		return out.equals(text) ? text : out;
	}

	/**
	 * Text with Minecraft's formatting codes (a section sign and one character, as 1.8.9 draws strings) through {@code mask}, run
	 * by run between codes so the colours stay. When something to hide spans codes, the codes go and the whole text is masked
	 * plain, after its first code (a hidden address never shows). The same string when nothing changed.
	 */
	public static String applyFormatted(String text, java.util.function.UnaryOperator<String> mask) {
		if (text.indexOf(SECTION) < 0) {
			return mask.apply(text);
		}
		StringBuilder plain = new StringBuilder(text.length());
		StringBuilder out = new StringBuilder(text.length() + 8);
		int run = 0;
		int i = 0;
		while (i < text.length()) {
			if (text.charAt(i) == SECTION && i + 1 < text.length()) {
				out.append(mask.apply(text.substring(run, i))).append(text, i, i + 2);
				plain.append(text, run, i);
				i += 2;
				run = i;
			} else {
				i++;
			}
		}
		out.append(mask.apply(text.substring(run)));
		plain.append(text, run, text.length());
		String whole = plain.toString();
		String wanted = mask.apply(whole);
		if (wanted.equals(whole)) {
			return text;
		}
		String result = out.toString();
		if (strip(result).equals(wanted)) {
			return result;
		}
		String lead = text.charAt(0) == SECTION && text.length() > 1 ? text.substring(0, 2) : "";
		return lead + wanted;
	}

	private static final char SECTION = '§';

	private static String strip(String text) {
		StringBuilder b = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); i++) {
			if (text.charAt(i) == SECTION && i + 1 < text.length()) {
				i++;
			} else {
				b.append(text.charAt(i));
			}
		}
		return b.toString();
	}

	private static String replace(Pattern pattern, String text) {
		return replace(pattern, text, null);
	}

	/** Every match replaced; with {@code only}, just the matches that are that address (any port). */
	private static String replace(Pattern pattern, String text, @Nullable String only) {
		Matcher m = pattern.matcher(text);
		StringBuilder b = null;
		int copied = 0;
		while (m.find()) {
			if (only != null) {
				String found = m.group();
				int colon = found.indexOf(':');
				if (!(colon >= 0 ? found.substring(0, colon) : found).equals(only)) {
					continue;
				}
			}
			if (b == null) {
				b = new StringBuilder(text.length());
			}
			b.append(text, copied, m.start()).append(HIDDEN);
			copied = m.end();
		}
		return b == null ? text : b.append(text, copied, text.length()).toString();
	}

	/**
	 * The host of a server address as typed in the server list ("Play.Example.net:25566" gives "play.example.net"), or null for
	 * none, a local world, or a name without a dot ("localhost").
	 */
	static @Nullable String host(@Nullable String address) {
		if (address == null) {
			return null;
		}
		String host = address.strip().toLowerCase(Locale.ROOT);
		if (host.startsWith("[")) {
			return null;
		}
		int colon = host.lastIndexOf(':');
		if (colon >= 0 && host.indexOf(':') == colon) {
			host = host.substring(0, colon);
		}
		while (host.endsWith(".")) {
			host = host.substring(0, host.length() - 1);
		}
		return host.indexOf('.') < 0 || host.indexOf(' ') >= 0 ? null : host;
	}

	static boolean isIp(String host) {
		return IPV4.matcher(host).matches();
	}

	/**
	 * The name a server's other host names share: the last two labels ("mc.example.net" gives "example.net"), three when the
	 * second-level label is a short registry one ("play.example.co.uk" gives "example.co.uk").
	 */
	static String baseDomain(String host) {
		String[] labels = host.split("\\.");
		int keep = 2;
		if (labels.length >= 3 && labels[labels.length - 1].length() == 2 && labels[labels.length - 2].length() <= 3) {
			keep = 3;
		}
		if (labels.length <= keep) {
			return host;
		}
		StringBuilder b = new StringBuilder();
		for (int i = labels.length - keep; i < labels.length; i++) {
			if (b.length() > 0) {
				b.append('.');
			}
			b.append(labels[i]);
		}
		return b.toString();
	}
}
