package com.flintclient.client.integrity;

import com.flintclient.client.FlintLog;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Flint's launch attestation (anti-tamper). The Flint launcher signs each launch with a private key it alone holds and
 * hands the game the signature, a per-launch nonce and a set of small companion files it put on the class path. At start-up
 * Flint rebuilds the signed message from those companions (every one must be present and unchanged) and checks the signature
 * with the matching public key below. A copy of Flint's jar run from another launcher has no valid signature and no
 * companions, so the check fails and Flint's features stay off; a genuine launch from the Flint launcher always passes.
 *
 * <p>Everything here runs exactly once, at start-up, off any render or tick path, so it costs nothing while playing. The
 * check never throws into the game: any problem is caught and reported, and {@link #active()} decides whether features run.
 *
 * <p>{@link #ENFORCE} is the one switch that turns the result into action. It ships off (report-only: the real verdict is
 * logged every launch, but features stay on regardless) so the lead can confirm a genuine launch passes on all nine lines
 * before a release flips it on. With it on, a failed check disables Flint's features (a clean, logged stand-down, never a
 * crash or a loop).
 */
public final class Integrity {
	private Integrity() {
	}

	/** When on, a failed check disables Flint's features (a clean, logged stand-down via the mixin plugins — never a crash). */
	public static final boolean ENFORCE = true;

	/** How recent a launch's own timestamp (the last field of the signed binding) must be. A captured attestation replayed
	 *  later than this is rejected; the window is generous because a genuine launch reaches this check a few seconds after the
	 *  launcher signs it. {@link #MAX_FUTURE_MS} tolerates a small clock adjustment. */
	static final long MAX_AGE_MS = 10L * 60L * 1000L;
	static final long MAX_FUTURE_MS = 2L * 60L * 1000L;

	/** Test-only clock override (millis); negative means the real clock. Set by the tests, cleared in {@link #resetForTests}. */
	private static volatile long testNowMs = -1L;

	static void setNowForTests(long ms) {
		testNowMs = ms;
	}

	private static long now() {
		return testNowMs >= 0L ? testNowMs : System.currentTimeMillis();
	}

	/** Environment the Flint launcher sets for the game (see app/src-tauri/src/integrity.rs). Absent ⇒ not a Flint launch. */
	static final String ENV_TOKEN = "FLINT_ATTEST";
	static final String ENV_NONCE = "FLINT_ATTEST_NONCE";
	static final String ENV_BIND = "FLINT_ATTEST_BIND";
	static final String ENV_DIR = "FLINT_ATTEST_DIR";

	static final String MAGIC = "flint-attest-v1";
	/** The companion files the launcher drops on the class path, in the fixed order their bytes are joined for the digest. */
	static final String[] COMPANION_FILES = {"rt0.jar", "rt1.jar", "rt2.jar", "rt3.jar", "rt4.jar"};
	static final String[] COMPANION_ENTRIES =
		{"META-INF/.r/0.bin", "META-INF/.r/1.bin", "META-INF/.r/2.bin", "META-INF/.r/3.bin", "META-INF/.r/4.bin"};

	/** The public half of Flint's launch key (X.509 SubjectPublicKeyInfo, Base64). The private half lives only in the launcher. */
	static final String PUBLIC_KEY_B64 =
		"MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAylBwZkc77N/3a6VHkhwk"
			+ "KOHLRoIIdI8fe86gutzQci72iDkasfIEIYZH4yHFawn6NwMJ6PAjW+sNqXtwoGZ"
			+ "4Irpn8plVplkD8Syhy6ZUklw75XJM2NCsE0G/PDOgmTmuFsCB1XYQyLzFGKkGyE"
			+ "/Xjm98ShJzrXCkBw2/2aEvFPQAlx72RNLsjNPh/C/LktAP0G/aMQilSNleP/0Y6"
			+ "q+YgPuA+KGdvn9Q0QVUBxg4+Jx/4bnfnuRdEIVoRryktYkejkSmBKArrpOgZsb8"
			+ "KcC7Xg8aHcMKiHN5HWg93QMwj2CMrTdiH50W5ZpJt9hdNYoN/RofYpnnPzvk8Oj"
			+ "1TXB/zQIDAQAB";

	/** The verdict, computed once. */
	public enum Verdict {
		/** A valid Flint-launcher signature over the present, unchanged companions. */
		GENUINE,
		/** No launcher attestation in the environment: the game was not started by the Flint launcher. */
		NO_LAUNCHER,
		/** The attestation was present but did not check out (missing/altered companion, or a bad signature). */
		TAMPERED
	}

	private static volatile Verdict verdict;

	/** Clears the cached verdict and the test clock so a test can evaluate a fresh environment. */
	static void resetForTests() {
		verdict = null;
		testNowMs = -1L;
	}

	/** Whether Flint's features may run. Report-only (the default) always allows; with {@link #ENFORCE} on, only a genuine launch does. */
	public static boolean active() {
		return !ENFORCE || verdict() == Verdict.GENUINE;
	}

	/** The real verdict, regardless of {@link #ENFORCE}. */
	public static Verdict verdict() {
		Verdict v = verdict;
		return v != null ? v : evaluate();
	}

	/** Computes the verdict once and logs it. Safe to call early (pre-launch) and again at init; the result is cached. */
	public static synchronized Verdict evaluate() {
		if (verdict != null) {
			return verdict;
		}
		Verdict v;
		try {
			v = check();
		} catch (Throwable t) {
			// A fault in the check itself must never take the game down. Treat it as not-a-Flint-launch and report it.
			FlintLog.LOGGER.warn("Flint: couldn't run the launch check ({})", t.toString());
			v = Verdict.NO_LAUNCHER;
		}
		verdict = v;
		switch (v) {
			case GENUINE:
				FlintLog.LOGGER.info("Flint: launch verified.");
				break;
			case NO_LAUNCHER:
				report("this build was not started by the Flint launcher");
				break;
			default:
				report("the launch could not be verified");
				break;
		}
		return v;
	}

	private static void report(String why) {
		if (ENFORCE) {
			FlintLog.LOGGER.warn("Flint: {} — Flint's features are turned off for this launch.", why);
		} else {
			FlintLog.LOGGER.warn("Flint: {} (reporting only; features stay on).", why);
		}
	}

	private static Verdict check() throws Exception {
		String token = env(ENV_TOKEN);
		String nonce = env(ENV_NONCE);
		String bind = env(ENV_BIND);
		if (token == null || nonce == null || bind == null) {
			return Verdict.NO_LAUNCHER;
		}
		byte[] joined = companionBytes();
		if (joined == null) {
			return Verdict.TAMPERED;
		}
		String sharesHex = hex(sha256(joined));
		String message = MAGIC + "\n" + nonce + "\n" + sharesHex + "\n" + bind;
		if (verifySignature(message.getBytes(StandardCharsets.UTF_8), decode(token))) {
			// A valid signature, but only genuine if it is this launch's own — not a captured one replayed later.
			return fresh(bind) ? Verdict.GENUINE : Verdict.TAMPERED;
		}
		return Verdict.TAMPERED;
	}

	/**
	 * The launch's own timestamp (the last {@code |}-separated field of the signed binding) is within {@link #MAX_AGE_MS} of
	 * now. The signature covers the binding, so the timestamp can't be forged; a captured attestation reused later is stale
	 * and rejected.
	 */
	private static boolean fresh(String bind) {
		int bar = bind.lastIndexOf('|');
		if (bar < 0 || bar + 1 >= bind.length()) {
			return false;
		}
		long stamp;
		try {
			stamp = Long.parseLong(bind.substring(bar + 1).trim());
		} catch (NumberFormatException e) {
			return false;
		}
		long age = now() - stamp;
		return age <= MAX_AGE_MS && age >= -MAX_FUTURE_MS;
	}

	/** Every companion's bytes joined in order, or {@code null} if any is missing or unreadable. */
	private static byte[] companionBytes() {
		String dir = env(ENV_DIR);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		for (int i = 0; i < COMPANION_FILES.length; i++) {
			byte[] share = readCompanion(dir, i);
			if (share == null) {
				return null;
			}
			out.write(share, 0, share.length);
		}
		return out.toByteArray();
	}

	/** Reads companion {@code i}: from the launcher's folder first (most robust), then from the class path. */
	private static byte[] readCompanion(String dir, int i) {
		if (dir != null) {
			try {
				Path jar = Paths.get(dir, COMPANION_FILES[i]);
				if (Files.isRegularFile(jar)) {
					byte[] b = entryBytes(jar, COMPANION_ENTRIES[i]);
					if (b != null) {
						return b;
					}
				}
			} catch (Exception ignored) {
				// Fall through to the class-path read below.
			}
		}
		for (ClassLoader loader : new ClassLoader[] {Integrity.class.getClassLoader(),
			Thread.currentThread().getContextClassLoader(), ClassLoader.getSystemClassLoader()}) {
			if (loader == null) {
				continue;
			}
			try (InputStream in = loader.getResourceAsStream(COMPANION_ENTRIES[i])) {
				if (in != null) {
					return drain(in);
				}
			} catch (Exception ignored) {
				// Try the next loader.
			}
		}
		return null;
	}

	private static byte[] entryBytes(Path jar, String entryName) throws Exception {
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			ZipEntry entry = zip.getEntry(entryName);
			if (entry == null) {
				return null;
			}
			try (InputStream in = zip.getInputStream(entry)) {
				return drain(in);
			}
		}
	}

	private static byte[] drain(InputStream in) throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buf = new byte[4096];
		int n;
		while ((n = in.read(buf)) != -1) {
			out.write(buf, 0, n);
		}
		return out.toByteArray();
	}

	private static boolean verifySignature(byte[] message, byte[] signature) throws Exception {
		KeyFactory factory = KeyFactory.getInstance("RSA");
		PublicKey key = factory.generatePublic(new X509EncodedKeySpec(decode(PUBLIC_KEY_B64)));
		Signature rsa = Signature.getInstance("SHA256withRSA");
		rsa.initVerify(key);
		rsa.update(message);
		return rsa.verify(signature);
	}

	private static byte[] sha256(byte[] data) throws Exception {
		return MessageDigest.getInstance("SHA-256").digest(data);
	}

	private static String hex(byte[] bytes) {
		StringBuilder sb = new StringBuilder(bytes.length * 2);
		for (byte b : bytes) {
			sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
		}
		return sb.toString().toLowerCase(Locale.ROOT);
	}

	private static byte[] decode(String b64) {
		return Base64.getDecoder().decode(b64.trim());
	}

	private static String env(String name) {
		String v = System.getenv(name);
		if (v == null || v.isEmpty()) {
			// A system property of the same name is accepted too (used by the tests).
			v = System.getProperty(name);
		}
		return v == null || v.isEmpty() ? null : v;
	}
}
