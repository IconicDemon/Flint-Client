package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import java.util.function.BooleanSupplier;

/**
 * Reset to default: a small ghost arrow (Tabler arrow-back-up) with the tooltip "Reset to default", shown only while the value
 * differs from its default (hidden and out of the tab order otherwise).
 */
public class DsReset extends DsIconButton {
	private final BooleanSupplier isDefault;

	public DsReset(BooleanSupplier isDefault, Runnable reset) {
		super(DsIcon.ARROW_BACK_UP, "Reset to default", reset);
		this.isDefault = isDefault;
		size(DsButton.Size.SM);
	}

	/** True while the value is not its default (the button shows). */
	public boolean active() {
		return !isDefault.getAsBoolean();
	}

	@Override
	public boolean focusable() {
		return active();
	}

	@Override
	public boolean interactive() {
		return active();
	}

	@Override
	protected void paint(Canvas c) {
		if (active()) {
			super.paint(c);
		}
	}
}
