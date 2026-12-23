package com.flintclient.client.control.feature;

/**
 * Freelook's camera, the same on every line: while on, the camera has its own yaw and pitch that the mouse turns; the player
 * keeps facing (and walking) where they did, so only the camera ever moves (fair play: no head or hit turns with it).
 *
 * <p>The mouse moves a target; the camera glides toward it as {@code camera' = (target - camera) / tau}, solved exactly over
 * each frame's real duration with the frame's mouse movement spread over that frame (as the hand moved it), so the glide is the
 * same at 30 or 240 frames a second, and a camera behind a target moving one way never passes it
 * ({@link #SMOOTHNESS_SECONDS}: Off follows the mouse exactly). The pitch slows down over its last {@link #SOFT_ZONE} degrees
 * before straight up or down instead of hitting a wall. On press the camera pulls out from just behind the head to the
 * third-person distance; on release it turns back to the player's live view over {@link #RETURN_SECONDS} with an ease-out
 * (and back into the head when the player was in first person), then the view is given back ({@link #finished()}), unless
 * the player chose Snap back. Pure Java, no allocation: the camera hooks call it every frame.
 */
public final class FreelookState {
	/** The Smoothness setting's choices (Off, Light, Smooth, Cinematic): the glide's time constant, seconds. */
	static final float[] SMOOTHNESS_SECONDS = {0F, 0.025F, 0.05F, 0.12F};
	/** The turn back to the player's view on release. */
	public static final float RETURN_SECONDS = 0.25F;
	/** The pull out to the third-person distance on press. */
	public static final float OUT_SECONDS = 0.22F;
	/** Straight up or down. */
	static final float PITCH_LIMIT = 90F;
	/** The last degrees before the pitch limit, where the mouse turns the camera less and less. */
	static final float SOFT_ZONE = 12F;
	/** Where the pull out starts and the pull back in ends: blocks behind the eyes, just clear of the head. */
	static final float NEAR = 0.5F;
	/** The longest frame the glide takes in one step: after a hitch the camera doesn't leap. */
	static final float MAX_STEP = 0.1F;
	/** Closer than this (degrees) the camera is on its target. */
	private static final float SETTLED = 1e-3F;

	private static final int OFF = 0;
	private static final int HELD = 1;
	private static final int RETURNING = 2;

	private int phase = OFF;
	/** Where the mouse has put the camera, now and at the last frame. */
	private float targetYaw;
	private float targetPitch;
	private float lastTargetYaw;
	private float lastTargetPitch;
	/** Where the camera is (gliding toward the target). */
	private float yaw;
	private float pitch;
	/** The angles last shown (during the return they follow the player's live view). */
	private float shownYaw;
	private float shownPitch;
	/** Where the return started and how far into it the camera is (seconds). */
	private float fromYaw;
	private float fromPitch;
	private float returnTime;
	/** The pull in or out: 0 is {@link #NEAR}, 1 the full third-person distance. */
	private float reachFrom = 1F;
	private float reachTo = 1F;
	private float reachTime;
	private float reachSeconds;
	private boolean reachInOut;

	/**
	 * Freelook on, from the player's angles. {@code pullOut}: the view was first person, so the camera pulls out from the head
	 * rather than appearing at the full distance. Pressed again during the return, it carries on from where the camera is.
	 */
	public void start(float playerYaw, float playerPitch, boolean pullOut) {
		if (phase == RETURNING) {
			yaw = shownYaw;
			pitch = shownPitch;
			if (reach() < 1F) {
				reachTowards(1F, OUT_SECONDS, false);
			}
		} else {
			yaw = playerYaw;
			pitch = Math.clamp(playerPitch, -PITCH_LIMIT, PITCH_LIMIT);
			if (pullOut) {
				reachFrom = 0F;
				reachTo = 0F;
				reachSeconds = 0F;
				reachTowards(1F, OUT_SECONDS, false);
			} else {
				setReach(1F);
			}
		}
		targetYaw = yaw;
		targetPitch = pitch;
		lastTargetYaw = yaw;
		lastTargetPitch = pitch;
		shownYaw = yaw;
		shownPitch = pitch;
		phase = HELD;
	}

	/**
	 * The key let go (or toggled off) with Ease back: the camera turns back to the player's view; {@code toFirstPerson}: the
	 * view to give back is first person, so the camera also moves back into the head. Call {@link #finished()} each frame.
	 */
	public void release(boolean toFirstPerson) {
		if (phase != HELD) {
			return;
		}
		fromYaw = yaw;
		fromPitch = pitch;
		returnTime = 0F;
		phase = RETURNING;
		if (toFirstPerson) {
			reachTowards(0F, RETURN_SECONDS, true);
		}
	}

	/** Freelook off now (Snap back, a world change, the module off or not allowed): the player's view at once. */
	public void stop() {
		phase = OFF;
		setReach(1F);
	}

	/** Whether the camera is freelook's: held, or on its way back. */
	public boolean active() {
		return phase != OFF;
	}

	/** Whether the mouse turns the camera (not during the return: the player has the mouse back at once). */
	public boolean held() {
		return phase == HELD;
	}

	/** Whether the return is over: give the player's view back and {@link #stop()}. */
	public boolean finished() {
		return phase == RETURNING && returnTime >= RETURN_SECONDS;
	}

	/** Mouse movement, in the same units Minecraft turns the player by (0.15° per unit): the target moves. */
	public void turn(double dx, double dy, boolean invertYaw, boolean invertPitch) {
		if (phase != HELD) {
			return;
		}
		targetYaw += (float) ((invertYaw ? -dx : dx) * 0.15);
		targetPitch = softPitch(targetPitch, (float) ((invertPitch ? -dy : dy) * 0.15));
	}

	/**
	 * One frame, {@code seconds} after the last: the camera glides toward the target ({@code smoothness}: the setting's choice),
	 * the return and the pull move on.
	 */
	public void frame(float seconds, int smoothness) {
		if (phase == OFF) {
			return;
		}
		float dt = seconds > 0F ? Math.min(seconds, MAX_STEP) : 0F;
		reachTime += dt;
		if (phase == RETURNING) {
			returnTime += dt;
			return;
		}
		float tau = SMOOTHNESS_SECONDS[Math.clamp(smoothness, 0, SMOOTHNESS_SECONDS.length - 1)];
		yaw = glide(yaw, lastTargetYaw, targetYaw, dt, tau);
		pitch = glide(pitch, lastTargetPitch, targetPitch, dt, tau);
		lastTargetYaw = targetYaw;
		lastTargetPitch = targetPitch;
	}

	/** The camera's yaw this frame; {@code live}: the player's own view yaw this frame (interpolated), the return's goal. */
	public float yaw(float live) {
		if (phase == RETURNING) {
			shownYaw = fromYaw + wrapDegrees(live - fromYaw) * easeOut(returnTime / RETURN_SECONDS);
		} else if (phase == HELD) {
			shownYaw = yaw;
		} else {
			shownYaw = live;
		}
		return shownYaw;
	}

	public float pitch(float live) {
		if (phase == RETURNING) {
			shownPitch = fromPitch + (live - fromPitch) * easeOut(returnTime / RETURN_SECONDS);
		} else if (phase == HELD) {
			shownPitch = pitch;
		} else {
			shownPitch = live;
		}
		return shownPitch;
	}

	/** The angles last shown (for what faces the camera: nametags). */
	public float yaw() {
		return phase == HELD ? yaw : shownYaw;
	}

	public float pitch() {
		return phase == HELD ? pitch : shownPitch;
	}

	/** The third-person distance this frame, from Minecraft's ({@code full}, blocks): pulled in toward the head while it eases. */
	public float distance(float full) {
		if (phase == OFF) {
			return full;
		}
		float near = Math.min(NEAR, full);
		return near + (full - near) * reach();
	}

	/**
	 * The camera after {@code dt} seconds of {@code camera' = (target - camera) / tau}, the target moving steadily from
	 * {@code from} to {@code to} over that time: exact, so any split of the time into frames gives the same camera. With
	 * {@code a = e^(-dt/tau)} and {@code g = tau (1 - a) / dt} (the average of {@code e^(-t/tau)} over the frame, 1 for an
	 * instant frame), the camera ends at {@code to - (to - from) g + (camera - from) a}.
	 */
	static float glide(float camera, float from, float to, float dt, float tau) {
		if (tau <= 0F) {
			return to;
		}
		if (dt <= 0F) {
			return camera;
		}
		double x = dt / (double) tau;
		double oneMinusA = -Math.expm1(-x);
		double g = oneMinusA / x;
		double next = to - (to - (double) from) * g + (camera - (double) from) * (1.0 - oneMinusA);
		return Math.abs(to - next) < SETTLED ? to : (float) next;
	}

	/**
	 * The pitch after a turn of {@code delta} degrees: as it is until the last {@link #SOFT_ZONE} degrees before the limit, then
	 * slowing as it nears it (the remaining gap shrinks by e for each zone's worth of turn), never past it. Turning away is
	 * immediate.
	 */
	static float softPitch(float pitch, float delta) {
		if (delta == 0F) {
			return pitch;
		}
		float sign = delta > 0F ? 1F : -1F;
		float room = PITCH_LIMIT - sign * pitch;
		float d = Math.abs(delta);
		if (room - d >= SOFT_ZONE) {
			return pitch + delta;
		}
		float linear = Math.max(0F, room - SOFT_ZONE);
		float left = Math.min(room, SOFT_ZONE) * (float) Math.exp(-(d - linear) / SOFT_ZONE);
		return Math.clamp(sign * (PITCH_LIMIT - Math.max(0F, left)), -PITCH_LIMIT, PITCH_LIMIT);
	}

	static float easeOut(float t) {
		float u = 1F - Math.clamp(t, 0F, 1F);
		return 1F - u * u * u;
	}

	static float easeInOut(float t) {
		float c = Math.clamp(t, 0F, 1F);
		if (c < 0.5F) {
			return 4F * c * c * c;
		}
		float u = -2F * c + 2F;
		return 1F - u * u * u / 2F;
	}

	/** Degrees into [-180, 180): the short way round. */
	static float wrapDegrees(float degrees) {
		float d = degrees % 360F;
		if (d >= 180F) {
			d -= 360F;
		}
		if (d < -180F) {
			d += 360F;
		}
		return d;
	}

	private float reach() {
		if (reachSeconds <= 0F || reachTime >= reachSeconds) {
			return reachTo;
		}
		float t = reachTime / reachSeconds;
		return reachFrom + (reachTo - reachFrom) * (reachInOut ? easeInOut(t) : easeOut(t));
	}

	private void reachTowards(float to, float seconds, boolean inOut) {
		reachFrom = reach();
		reachTo = to;
		reachTime = 0F;
		reachSeconds = seconds;
		reachInOut = inOut;
	}

	private void setReach(float value) {
		reachFrom = value;
		reachTo = value;
		reachTime = 0F;
		reachSeconds = 0F;
	}
}
