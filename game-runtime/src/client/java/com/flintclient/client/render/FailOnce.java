package com.flintclient.client.render;

/**
 * A feature's own off-for-the-session switch (no Minecraft, no GL: tested): off from the start when it must never run (another
 * mod draws instead of OpenGL), or after its first failure, which is reported once. Each GL feature keeps its own, so one
 * feature's failure never turns another off or is logged under its name.
 */
public final class FailOnce {
	private boolean failed;

	/** {@code offFromStart}: off for the session before anything runs (no GL call at all). */
	public FailOnce(boolean offFromStart) {
		failed = offFromStart;
	}

	/** Whether the feature is off for the session. */
	public boolean failed() {
		return failed;
	}

	/** Turns the feature off; true the first time only (log then), false when it was already off. */
	public boolean fail() {
		if (failed) {
			return false;
		}
		failed = true;
		return true;
	}
}
