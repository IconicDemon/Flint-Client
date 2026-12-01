package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.r;

import com.flintclient.client.control.recap.Recaps;
import com.flintclient.client.control.recap.ExportPath;
import com.flintclient.client.control.rshift.MenuStyle.Type;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.ui.kit.TextField;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * Recap's Export folder: the folder in a field, pasted over and saved by itself as soon as it checks out ({@link ExportPath}).
 * A paste that doesn't is never saved: the folder before stays, the row says why under its name (in the warning colour), and
 * leaving the field puts the saved folder back in it. The row's reset arrow goes back to Recap's own folder.
 */
final class ExportPathField extends TextField {
	private static final long SAVED_NOTE_MILLIS = 2500;
	private static final long ERROR_AFTER_LEAVING_MILLIS = 5000;
	private static final long TYPING_PAUSE_MILLIS = 700;
	private final Supplier<String> stored;
	private final Consumer<String> store;
	private @Nullable FontFace face;
	private @Nullable String error;
	private long errorUntil = Long.MAX_VALUE;
	private long savedAt = -1;
	/** The text last put in the field from the setting (so a reset or another profile shows). */
	private String shown = "\0";
	/** Checked text waiting to be saved (typing pauses or the field is left), its time, and the text's length before the change. */
	private @Nullable String pending;
	private long editedAt;
	private int lastLength;

	ExportPathField(Supplier<String> stored, Consumer<String> store) {
		super("Recap's own folder", 400);
		this.stored = stored;
		this.store = store;
		onChange(this::typed);
	}

	/** What the setting means now, as a folder path to show. */
	private String effective() {
		return ExportPath.folder(stored.get(), Recaps.defaultExportFolder()).toString();
	}

	private void typed(String text) {
		ExportPath.Check check = ExportPath.check(text, Recaps.defaultExportFolder());
		boolean pasted = Math.abs(text.length() - lastLength) > 1;
		lastLength = text.length();
		if (!check.ok()) {
			error = check.error();
			errorUntil = Long.MAX_VALUE;
			pending = null;
			return;
		}
		error = null;
		pending = check.stored();
		editedAt = Clock.millis();
		if (pasted) {
			// A paste saves at once; typing waits until it pauses, so a folder half typed is never saved on the way.
			commit();
		}
	}

	/** Saves the checked text when it differs from what is saved. */
	private void commit() {
		String want = pending;
		pending = null;
		if (want != null && !want.equals(stored.get())) {
			store.accept(want);
			savedAt = Clock.millis();
		}
	}

	/** The line under the row's name: why a paste wasn't kept, "Saved" for a moment after one was, or null. */
	@Nullable String note() {
		long now = Clock.millis();
		if (error != null && now < errorUntil) {
			return "Not saved · " + error;
		}
		if (savedAt >= 0 && now - savedAt < SAVED_NOTE_MILLIS) {
			return "Saved";
		}
		return null;
	}

	/** Whether {@link #note} is a warning (not the "Saved" line). */
	boolean warning() {
		return error != null && Clock.millis() < errorUntil;
	}

	@Override
	public float prefWidth() {
		return r(430);
	}

	@Override
	protected void focusChanged(boolean focused) {
		super.focusChanged(focused);
		if (!focused) {
			commit();
		}
		if (!focused && error != null) {
			// The bad paste goes; the folder that is saved comes back, and the reason stays a moment longer.
			errorUntil = Clock.millis() + ERROR_AFTER_LEAVING_MILLIS;
			shown = "\0";
		}
	}

	@Override
	protected void layout() {
		FontFace now = Type.VALUE.face();
		if (now != face) {
			face = now;
			look(new TextField.Look(now, MenuStyle.FIELD, MenuStyle.FIELD_EDGE, MenuStyle.SEARCH_EDGE_HOVER, MenuStyle.SEARCH_FOCUS, r(12), r(18), 0, 0,
				MenuStyle.ROW_TEXT, MenuStyle.LABEL, MenuStyle.LABEL));
		}
		super.layout();
	}

	@Override
	protected void paint(Canvas c) {
		if (pending != null && Clock.millis() - editedAt >= TYPING_PAUSE_MILLIS) {
			commit();
		}
		if (!focused()) {
			String want = effective();
			if (!want.equals(shown) || !text().equals(want)) {
				// Follows the setting (the reset arrow, another profile) while it isn't being edited.
				shown = want;
				if (stored.get().isEmpty()) {
					error = null;
				}
				setText(want);
				lastLength = want.length();
			}
		}
		super.paint(c);
	}
}
