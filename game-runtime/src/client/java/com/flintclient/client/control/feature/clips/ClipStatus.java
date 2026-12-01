package com.flintclient.client.control.feature.clips;

/**
 * What the replay buffer is doing, for the card's status line and the HUD dot.
 *
 * @param state          the state
 * @param encoderName    the encoder in use, as players read it ("NVIDIA NVENC", "AMD AMF", "Intel Quick Sync",
 *                       "Media Foundation", "x264"), empty when none
 * @param width          capture width (0 when not running)
 * @param height         capture height
 * @param fps            video fps
 * @param bufferedMs     how much is in the buffer now (grows to the clip length)
 * @param droppedFrames  capture frames dropped since start (the game's own frames are never dropped)
 * @param message        a short sentence for the player when something needs their attention, else empty
 */
public record ClipStatus(State state, String encoderName, int width, int height, int fps, long bufferedMs, long droppedFrames, String message) {

	public static final ClipStatus OFF = new ClipStatus(State.OFF, "", 0, 0, 0, 0, 0, "");

	public enum State {
		/** Turned off in settings, or not in a world. */
		OFF,
		/** Finding the encoder / starting. */
		STARTING,
		/** Buffering: the save key works. */
		RECORDING,
		/** Saving a clip right now (still buffering). */
		SAVING,
		/** No usable encoder on this computer (or it's still being provisioned by the Flint app). */
		NO_ENCODER,
		/** This graphics backend can't be captured (e.g. not OpenGL). */
		UNSUPPORTED,
		/** The computer can't keep up even at the lowest tier; paused to protect the game's frame rate. */
		PAUSED,
		/** Stopped after an error ({@link ClipStatus#message} says what). */
		ERROR
	}
}
