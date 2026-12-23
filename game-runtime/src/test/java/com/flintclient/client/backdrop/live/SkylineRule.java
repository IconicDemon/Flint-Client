package com.flintclient.client.backdrop.live;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The title camera's skyline all round (what stands against the sky as the view turns): for each tenth of a degree the
 * column whose top rises highest over the eye. A run of bare ground (no tree) of one height across several columns reads
 * as a flat crest, a wall's top; {@link #flatRuns} lists every such run of at least {@code min} columns.
 */
final class SkylineRule {
	private SkylineRule() {
	}

	static List<String> flatRuns(LiveScene s, int min) {
		LiveRenderer.Camera c = LiveShots.of(LiveShots.Spot.TITLE);
		List<String> out = new ArrayList<>();
		int runY = Integer.MIN_VALUE;
		double runFrom = 0;
		Set<Long> cols = new LinkedHashSet<>();
		int steps = 3600;
		for (int i = 0; i <= steps; i++) {
			double yaw = i * 360.0 / steps;
			double dx = Math.sin(Math.toRadians(yaw));
			double dz = -Math.cos(Math.toRadians(yaw));
			double best = -1e9;
			int bx = -1;
			int bz = -1;
			int by = -1;
			for (double t = 1; t < 320; t += 0.2) {
				int x = (int) Math.floor(c.x + dx * t);
				int z = (int) Math.floor(c.z + dz * t);
				if (x < 0 || z < 0 || x >= s.sx || z >= s.sz) {
					break;
				}
				int top = s.top(x, z);
				if (top < 0) {
					continue;
				}
				double e = (top + 1 - c.y) / t;
				if (e > best) {
					best = e;
					bx = x;
					bz = z;
					by = top;
				}
			}
			boolean ground = false;
			if (bx >= 0 && by + 1 > c.y) {
				LiveScene.Block b = s.get(bx, by, bz);
				ground = b != null && b.shape == LiveScene.CUBE && !b.name.endsWith("_log");
			}
			int y = ground ? by : Integer.MIN_VALUE;
			if (y != runY || i == steps) {
				if (runY != Integer.MIN_VALUE && cols.size() >= min) {
					out.add(String.format(java.util.Locale.ROOT, "%.1f-%.1f deg (view %.0f): y %d over %d columns %s", runFrom, yaw,
						runFrom - c.yaw, runY, cols.size(), first(cols)));
				}
				runY = y;
				runFrom = yaw;
				cols.clear();
			}
			if (ground) {
				cols.add((long) bx << 20 | bz);
			}
		}
		return out;
	}

	private static String first(Set<Long> cols) {
		long k = cols.iterator().next();
		return "from " + (k >> 20) + "," + (k & 0xFFFFF);
	}
}
