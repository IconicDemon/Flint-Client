package com.flintclient.client.clips.pov;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * QA: how close another player's POV camera is to what that player really saw. {@code truth} is a clip saved by that
 * player's own client (its own view, tick by tick); {@code mine} is the same moments saved by this client, where that
 * player is a remote actor. For every tick of the truth, the camera this client's POV would show at the same wall-clock
 * moment is compared: from the pose as this client smoothed it (the old camera) and from the server's targets
 * ({@link PovTimeline#camera}). Writes {@code camera-check.csv} next to {@code mine} and returns the RMS and worst errors.
 */
public final class PovCameraCheck {
	private PovCameraCheck() {
	}

	public static String compare(String mine, String truth, String key) {
		try {
			PovTimeline my = PovTimeline.read(Path.of(mine).resolve(PovViewer.TIMELINE));
			PovTimeline real = PovTimeline.read(Path.of(truth).resolve(PovViewer.TIMELINE));
			PovTimeline.Actor me = real.local();
			PovTimeline.Actor them = my.actor(key);
			if (me == null || them == null) {
				return "missing actor (truth local " + (me != null) + ", mine " + key + " " + (them != null) + ")";
			}
			StringBuilder csv = new StringBuilder("wallMs,truthYaw,oldYaw,newYaw,truthPitch,oldPitch,newPitch\n");
			PovTimeline.Pose old = new PovTimeline.Pose();
			PovTimeline.Pose cam = new PovTimeline.Pose();
			PovTimeline.Pose keys = new PovTimeline.Pose();
			double sk = 0;
			double so = 0;
			double sn = 0;
			double po = 0;
			double pn = 0;
			double mo = 0;
			double mn = 0;
			int n = 0;
			for (int t = 0; t < real.ticks(); t++) {
				if (!me.presentAt(t)) {
					continue;
				}
				long wall = real.startEpochMs + real.tickMs[t];
				double ms = my.playMsAt(wall);
				if (ms < 0 || ms > my.seconds() * 1000) {
					continue;
				}
				my.sample(them, ms, old);
				if (!old.present) {
					continue;
				}
				my.sample(them, ms, keys);
				if (!my.camera(them, ms, keys)) {
					continue;
				}
				my.sample(them, ms + (them.leadMs > 0 ? them.leadMs : PovTimeline.DEFAULT_LEAD_MS), cam);
				if (!cam.present) {
					continue;
				}
				double ek = wrap(keys.yaw - me.yaw(t));
				sk += ek * ek;
				double ty = me.yaw(t);
				double tp = me.pitch(t);
				double eo = wrap(old.yaw - ty);
				double en = wrap(cam.yaw - ty);
				so += eo * eo;
				sn += en * en;
				po += (old.pitch - tp) * (old.pitch - tp);
				pn += (cam.pitch - tp) * (cam.pitch - tp);
				mo = Math.max(mo, Math.abs(eo));
				mn = Math.max(mn, Math.abs(en));
				n++;
				csv.append(String.format(Locale.ROOT, "%d,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f%n", wall, ty, ty + eo, ty + en, tp, old.pitch, cam.pitch));
			}
			Files.writeString(Path.of(mine).resolve("camera-check.csv"), csv.toString(), StandardCharsets.UTF_8);
			if (n == 0) {
				return "no overlapping ticks";
			}
			return String.format(Locale.ROOT,
				"%d ticks, lead %d ms: yaw RMS old %.2f deg -> new %.2f deg (worst %.1f -> %.1f; server targets alone %.2f); pitch RMS old %.2f -> new %.2f", n,
				them.leadMs, Math.sqrt(so / n), Math.sqrt(sn / n), mo, mn, Math.sqrt(sk / n), Math.sqrt(po / n), Math.sqrt(pn / n));
		} catch (IOException | RuntimeException e) {
			return "failed: " + e;
		}
	}

	private static double wrap(double d) {
		d %= 360;
		if (d >= 180) {
			d -= 360;
		} else if (d < -180) {
			d += 360;
		}
		return d;
	}
}
