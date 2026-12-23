package com.flintclient.client.control.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/**
 * One of a fixed set of labelled options (a segmented control). Saved as the option's lower-case name, and
 * read back ignoring case, so {@code "PERCENT"} written by hand still works.
 */
public sealed class ChoiceSetting<E extends Enum<E> & Labelled> extends SettingDescriptor<E> permits ColorSetting {
	private final Class<E> type;
	private final List<E> options;
	/** Which options can be picked now (null: all of them, always). */
	private final @Nullable Predicate<E> offered;

	public ChoiceSetting(String id, String label, @Nullable String description, Class<E> type, E defaultValue) {
		this(id, label, description, type, defaultValue, null);
	}

	/** A choice whose options come and go ({@code offered}, asked each time; the default must always be offered). */
	public ChoiceSetting(String id, String label, @Nullable String description, Class<E> type, E defaultValue,
		@Nullable Predicate<E> offered) {
		super(id, label, description, defaultValue);
		this.type = type;
		this.options = List.of(type.getEnumConstants());
		this.offered = offered;
	}

	/** Every option that can be picked now, in declaration order. */
	public final List<E> options() {
		Predicate<E> o = offered;
		if (o == null) {
			return options;
		}
		List<E> now = new ArrayList<>(options.size());
		for (E option : options) {
			if (o.test(option)) {
				now.add(option);
			}
		}
		return now;
	}

	/** {@code value} as it stands now: an option no longer offered reads as the default. */
	public final E offeredOr(E value) {
		Predicate<E> o = offered;
		return o == null || o.test(value) ? value : defaultValue();
	}

	@Override
	public final Class<E> type() {
		return type;
	}

	@Override
	public final E parse(@Nullable JsonElement json) {
		if (json != null && json.isJsonPrimitive() && json.getAsJsonPrimitive().isString()) {
			E option = byName(json.getAsString());
			if (option != null) {
				return option;
			}
		}
		return defaultValue();
	}

	@Override
	public final JsonElement toJson(E value) {
		return new JsonPrimitive(key(value));
	}

	@Override
	public final boolean valid(@Nullable Object value) {
		return type.isInstance(value);
	}

	@Override
	public final E clamp(E value) {
		return value;
	}

	/** The option called {@code name} (any case), or null. */
	public final @Nullable E byName(String name) {
		for (E option : options) {
			if (option.name().equalsIgnoreCase(name)) {
				return option;
			}
		}
		return null;
	}

	/** How an option is written in files. */
	public static String key(Enum<?> option) {
		return option.name().toLowerCase(Locale.ROOT);
	}
}
