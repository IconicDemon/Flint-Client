package com.flintclient.client.control.feature;

import com.flintclient.client.control.model.KeySetting;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.SettingDescriptor;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import org.jspecify.annotations.Nullable;

/**
 * Crosshair's share code: the whole design (style, sizes, colours, outline, dot, highlights, indicators...) as one short line to
 * paste in chat or send a friend, and back. Only what differs from the defaults goes in, by each setting's own id, packed and in
 * URL-safe Base64 behind {@link #PREFIX}; keys (yours to choose) and the drawn picture (a file of its own) stay out. Reading one
 * sets every other setting back to its default, and each value goes through its setting's own checks, so a hand-edited or
 * newer code can't put anything odd in. Pure.
 */
public final class CrosshairCode {
	public static final String PREFIX = "FLINT-XH1-";
	/** Longer than any real code (every setting changed is about 600 characters); a longer paste is not a code. */
	private static final int MAX = 4000;

	private CrosshairCode() {
	}

	private static boolean shared(SettingDescriptor<?> setting) {
		return !(setting instanceof KeySetting);
	}

	/** The share code for {@code s}'s design. */
	public static String encode(ModuleState s) {
		JsonObject json = new JsonObject();
		for (SettingDescriptor<?> setting : s.descriptor().settings()) {
			if (shared(setting) && !s.isDefault(setting)) {
				json.add(setting.id(), value(s, setting));
			}
		}
		byte[] raw = json.toString().getBytes(StandardCharsets.UTF_8);
		Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, true);
		deflater.setInput(raw);
		deflater.finish();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] chunk = new byte[256];
		while (!deflater.finished()) {
			out.write(chunk, 0, deflater.deflate(chunk));
		}
		deflater.end();
		return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
	}

	private static <T> JsonElement value(ModuleState s, SettingDescriptor<T> setting) {
		return setting.toJson(s.get(setting));
	}

	/** The settings in {@code code} (spaces around it and inside are ignored), or null when it isn't a crosshair code. */
	public static @Nullable JsonObject read(@Nullable String code) {
		if (code == null) {
			return null;
		}
		String text = code.replaceAll("\\s+", "");
		if (!text.startsWith(PREFIX) || text.length() > MAX) {
			return null;
		}
		try {
			byte[] packed = Base64.getUrlDecoder().decode(text.substring(PREFIX.length()));
			Inflater inflater = new Inflater(true);
			inflater.setInput(packed);
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] chunk = new byte[256];
			while (!inflater.finished()) {
				int n = inflater.inflate(chunk);
				if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
					break;
				}
				out.write(chunk, 0, n);
				if (out.size() > 64 * 1024) {
					inflater.end();
					return null;
				}
			}
			inflater.end();
			JsonElement json = JsonParser.parseString(new String(out.toByteArray(), StandardCharsets.UTF_8));
			return json.isJsonObject() ? json.getAsJsonObject() : null;
		} catch (IllegalArgumentException | DataFormatException | com.google.gson.JsonParseException | IllegalStateException e) {
			return null;
		}
	}

	/**
	 * Puts the design in {@code code} on {@code s} (its keys stay); false, with {@code s} untouched, when it isn't a crosshair code.
	 */
	public static boolean apply(@Nullable String code, ModuleState s) {
		JsonObject json = read(code);
		if (json == null) {
			return false;
		}
		for (SettingDescriptor<?> setting : s.descriptor().settings()) {
			if (!shared(setting)) {
				continue;
			}
			JsonElement value = json.get(setting.id());
			if (value == null) {
				s.resetSetting(setting);
			} else {
				s.setFromJson(setting, value);
			}
		}
		return true;
	}
}
