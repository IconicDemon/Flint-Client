package com.flintclient.client.backdrop.live;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/**
 * Dev tool, not shipped: renders the live background outside the game with the exact code the game runs (stills, the click
 * video's frames, and timings). Usage: {@code LiveOffline <client jar> <out dir> stills|video|bench [w h]}.
 */
public final class LiveOffline {
	private LiveOffline() {
	}

	public static void main(String[] args) throws Exception {
		String jar = args[0];
		File out = new File(args[1]);
		out.mkdirs();
		String mode = args[2];
		int w = args.length > 3 ? Integer.parseInt(args[3]) : 1920;
		int h = args.length > 4 ? Integer.parseInt(args[4]) : 1080;
		int threads = Integer.getInteger("live.threads", Math.max(2, Runtime.getRuntime().availableProcessors() - 2));
		AtomicInteger n = new AtomicInteger();
		ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
			Thread t = new Thread(r, "flint-live-" + n.incrementAndGet());
			t.setDaemon(true);
			t.setPriority(Thread.MIN_PRIORITY);
			return t;
		});
		long t0 = System.nanoTime();
		ZipFile zip = new ZipFile(jar);
		LiveTextures tex = new LiveTextures(p -> {
			ZipEntry e = zip.getEntry(p);
			return e == null ? null : zip.getInputStream(e);
		});
		LiveScene scene = EmberLake.build(tex);
		long t1 = System.nanoTime();
		LiveMesh mesh = LiveMesh.of(scene, tex);
		long t2 = System.nanoTime();
		LiveSky sky = new LiveSky();
		sky.moonFrom(tex);
		sky.clouds = Boolean.getBoolean("live.clouds");
		if (System.getProperty("live.fog") != null) {
			sky.fogDensity = Float.parseFloat(System.getProperty("live.fog"));
		}
		LiveLight.bake(scene, mesh, sky, pool, threads);
		long t3 = System.nanoTime();
		System.out.printf(Locale.ROOT, "scene %.0f ms, mesh %.0f ms (%d quads, %d lights), bake %.0f ms, threads %d%n", (t1 - t0) / 1e6,
			(t2 - t1) / 1e6, mesh.count, mesh.lightCount, (t3 - t2) / 1e6, threads);
		System.out.println("missing textures " + tex.missing.size() + " " + tex.missing);
		System.out.println("stand-ins " + tex.standIns.size() + " " + tex.standIns + (tex.coversScene() ? " -> own textures cover the scene (no fetch)" : " -> fetch the full textures"));
		LiveRenderer r = new LiveRenderer(scene, mesh, tex, sky, pool, threads);
		switch (mode) {
			case "probe" -> {
				// probe W H SPOT px,py px,py ...: the first block each pixel's ray meets.
				LiveRenderer.Camera c = LiveShots.of(LiveShots.Spot.valueOf(args[5]));
				for (int a = 6; a < args.length; a++) {
					String[] p = args[a].split(",");
					System.out.println(args[a] + " -> " + probe(scene, c, w, h, Float.parseFloat(p[0]), Float.parseFloat(p[1])));
				}
				float sc = stillScale(w, h);
				int iw = Math.round(w * sc);
				int ih = Math.round(h * sc);
				LiveRenderer.debugQuad = new int[iw * ih];
				java.util.Arrays.fill(LiveRenderer.debugQuad, -1);
				int[] img = r.render(c, w, h, sc, null);
				for (int a = 6; a < args.length; a++) {
					String[] p = args[a].split(",");
					int px = (int) (Float.parseFloat(p[0]) * sc);
					int py = (int) (Float.parseFloat(p[1]) * sc);
					int q = LiveRenderer.debugQuad[py * iw + px];
					int col = img[(int) Float.parseFloat(p[1]) * w + (int) Float.parseFloat(p[0])];
					System.out.printf(Locale.ROOT, "pixel %s colour %06x quad %d tex %d flags %d e1 %.2f,%.2f,%.2f e2 %.2f,%.2f,%.2f at %.1f,%.1f,%.1f%n", args[a], col & 0xFFFFFF, q, q < 0 ? -1 : mesh.i[q * LiveMesh.I], q < 0 ? -1 : mesh.i[q * LiveMesh.I + 2], q < 0 ? 0 : mesh.f[q * LiveMesh.F + 3], q < 0 ? 0 : mesh.f[q * LiveMesh.F + 4], q < 0 ? 0 : mesh.f[q * LiveMesh.F + 5], q < 0 ? 0 : mesh.f[q * LiveMesh.F + 6], q < 0 ? 0 : mesh.f[q * LiveMesh.F + 7], q < 0 ? 0 : mesh.f[q * LiveMesh.F + 8], q < 0 ? 0 : mesh.f[q * LiveMesh.F], q < 0 ? 0 : mesh.f[q * LiveMesh.F + 1], q < 0 ? 0 : mesh.f[q * LiveMesh.F + 2]);
				}
				for (java.util.Map.Entry<String, Integer> en : tex.byKey.entrySet()) {
					if (en.getValue() < 4) {
						System.out.println("tex " + en.getValue() + " = " + en.getKey());
					}
				}
				for (int id = 0; id < 2; id++) {
					int tw0 = tex.width(id);
					int th0 = tex.height(id);
					java.awt.image.BufferedImage bi = new java.awt.image.BufferedImage(tw0, th0, java.awt.image.BufferedImage.TYPE_INT_ARGB);
					bi.setRGB(0, 0, tw0, th0, tex.levels.get(id)[0], 0, tw0);
					javax.imageio.ImageIO.write(bi, "png", new File(out, "tex-" + id + ".png"));
				}
				// The quads in cell 96,24,138: texture, flags, tint, first lightmap texel.
				for (int q = 0; q < mesh.count; q++) {
					int p = q * LiveMesh.F;
					float cx = mesh.f[p] + 0.5F * (mesh.f[p + 3] + mesh.f[p + 6]);
					float cy = mesh.f[p + 1] + 0.5F * (mesh.f[p + 4] + mesh.f[p + 7]);
					float cz = mesh.f[p + 2] + 0.5F * (mesh.f[p + 5] + mesh.f[p + 8]);
					if ((int) Math.floor(cx) == 96 && (int) Math.floor(cy) == 24 && (int) Math.floor(cz) == 138) {
						int o = mesh.i[q * LiveMesh.I + 3];
						System.out.printf(Locale.ROOT, "quad %d tex %d (%dx%d) flags %d tint %06x lm %.3f %.3f %.3f emit %.2f%n", q, mesh.i[q * LiveMesh.I], tex.width(mesh.i[q * LiveMesh.I]), tex.height(mesh.i[q * LiveMesh.I]), mesh.i[q * LiveMesh.I + 2], mesh.i[q * LiveMesh.I + 1], mesh.light[o], mesh.light[o + 1], mesh.light[o + 2], mesh.f[p + 21]);
						int ns = mesh.i[q * LiveMesh.I + 4];
						int nt = mesh.i[q * LiveMesh.I + 5];
						StringBuilder sb = new StringBuilder("  lm " + ns + "x" + nt + ":");
						for (int k = 0; k < ns * nt; k++) {
							sb.append(String.format(Locale.ROOT, " %.2f/%.2f/%.2f", mesh.light[o + k * 3], mesh.light[o + k * 3 + 1], mesh.light[o + k * 3 + 2]));
						}
						System.out.println(sb);
					}
				}
			}
			case "stills" -> {
				for (LiveShots.Spot spot : LiveShots.Spot.values()) {
					long a = System.nanoTime();
					int[] px = r.render(LiveShots.of(spot), w, h, stillScale(w, h), null);
					long b = System.nanoTime();
					write(px, w, h, new File(out, "still-" + spot.name().toLowerCase(Locale.ROOT) + ".png"));
					System.out.printf(Locale.ROOT, "%s still %dx%d: %.0f ms, %s%n", spot, w, h, (b - a) / 1e6, luma(px));
				}
			}
			case "title" -> {
				long a = System.nanoTime();
				int[] px = r.render(LiveShots.of(LiveShots.Spot.TITLE), w, h, stillScale(w, h), null);
				System.out.printf(Locale.ROOT, "title still: %.0f ms%n", (System.nanoTime() - a) / 1e6);
				write(px, w, h, new File(out, "still-title.png"));
			}
			case "drift" -> {
				// drift W H SPOT d1 d2 ...: the cloud deck's drift as the engine makes it (the still at 0, its sky cover, the
				// sky alone), against a full picture drawn at that drift; the sky pass timed.
				LiveShots.Spot spot = LiveShots.Spot.valueOf(args[5]);
				LiveRenderer.Camera cam = LiveShots.of(spot);
				sky.cloudDrift = 0;
				int[] base = r.render(cam, w, h, stillScale(w, h), null);
				byte[] cover = r.skyCover(w, h);
				int[] sky0 = new int[w * h];
				r.skyOnly(cam, w, h, cover, sky0);
				int open = 0;
				for (byte b : cover) {
					open += b != 0 ? 1 : 0;
				}
				System.out.printf(Locale.ROOT, "sky pixels %.1f%%%n", open * 100.0 / cover.length);
				for (int a = 6; a < args.length; a++) {
					float d = Float.parseFloat(args[a]);
					sky.cloudDrift = d;
					int[] px = new int[w * h];
					long s0t = System.nanoTime();
					r.skyOnly(cam, w, h, cover, px);
					long s1t = System.nanoTime();
					for (int k = 0; k < px.length; k++) {
						int c = cover[k] & 255;
						if (c == 0) {
							px[k] = base[k];
						} else if (c < 255) {
							int b = base[k];
							int s0 = sky0[k];
							int s1 = px[k];
							int rr = Math.max(0, Math.min(255, ((b >> 16) & 255) + (((s1 >> 16) & 255) - ((s0 >> 16) & 255)) * c / 255));
							int gg = Math.max(0, Math.min(255, ((b >> 8) & 255) + (((s1 >> 8) & 255) - ((s0 >> 8) & 255)) * c / 255));
							int bb = Math.max(0, Math.min(255, (b & 255) + ((s1 & 255) - (s0 & 255)) * c / 255));
							px[k] = rr << 16 | gg << 8 | bb;
						}
					}
					int[] full = r.render(cam, w, h, stillScale(w, h), null);
					long diff = 0;
					int worst = 0;
					for (int k = 0; k < px.length; k++) {
						for (int s = 0; s < 24; s += 8) {
							int e = Math.abs(((px[k] >> s) & 255) - ((full[k] >> s) & 255));
							diff += e;
							worst = Math.max(worst, e);
						}
					}
					write(px, w, h, new File(out, "drift-" + a + ".png"));
					write(full, w, h, new File(out, "full-" + a + ".png"));
					System.out.printf(Locale.ROOT, "drift %.2f: sky pass %.1f ms, mean |diff| vs full %.3f, worst %d%n", d, (s1t - s0t) / 1e6,
						diff / (px.length * 3.0), worst);
				}
			}
			case "driftcost" -> {
				// driftcost W H SPOT STEPS: the process CPU of one drift step, the full-size sky pass (every 0.4 s, before) against
				// LiveDrift's (every 3 s, now), and how far LiveDrift's picture is from the full-size one.
				LiveShots.Spot spot = LiveShots.Spot.valueOf(args[5]);
				int steps = Integer.parseInt(args[6]);
				LiveRenderer.Camera cam = LiveShots.of(spot);
				sky.cloudDrift = 0;
				int[] base = r.render(cam, w, h, stillScale(w, h), null);
				byte[] cover = r.skyCover(w, h);
				int[] sky0 = new int[w * h];
				r.skyOnly(cam, w, h, cover, sky0);
				LiveDrift drift = LiveDrift.start(r, cam, w, h, base, cover, c -> c);
				com.sun.management.OperatingSystemMXBean os =
					(com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
				int[] old = new int[w * h];
				int[] now = new int[w * h];
				// Warm both (JIT) first.
				for (int k = 0; k < 3; k++) {
					sky.cloudDrift = 0.1F * k;
					oldDrift(r, cam, w, h, base, cover, sky0, old);
					drift.frame(r, cam, c -> c, now);
				}
				long c0 = os.getProcessCpuTime();
				for (int k = 0; k < steps; k++) {
					sky.cloudDrift = 0.5F + 0.024F * k;
					oldDrift(r, cam, w, h, base, cover, sky0, old);
				}
				long c1 = os.getProcessCpuTime();
				for (int k = 0; k < steps; k++) {
					sky.cloudDrift = 0.5F + 0.024F * k;
					drift.frame(r, cam, c -> c, now);
				}
				long c2 = os.getProcessCpuTime();
				double oldMs = (c1 - c0) / 1e6 / steps;
				double newMs = (c2 - c1) / 1e6 / steps;
				System.out.printf(Locale.ROOT, "before: %.1f ms CPU a step, every 0.4 s = %.1f%% of one core%n", oldMs, oldMs / 400 * 100);
				System.out.printf(Locale.ROOT, "after:  %.1f ms CPU a step, every 3 s = %.1f%% of one core%n", newMs, newMs / 3000 * 100);
				for (float d : new float[] {0.5F, 3F, 10F}) {
					sky.cloudDrift = d;
					oldDrift(r, cam, w, h, base, cover, sky0, old);
					drift.frame(r, cam, c -> c, now);
					long diff = 0;
					int worst = 0;
					for (int k = 0; k < old.length; k++) {
						for (int s = 0; s < 24; s += 8) {
							int e = Math.abs(((old[k] >> s) & 255) - ((now[k] >> s) & 255));
							diff += e;
							worst = Math.max(worst, e);
						}
					}
					write(old, w, h, new File(out, "cost-full-" + d + ".png"));
					write(now, w, h, new File(out, "cost-half-" + d + ".png"));
					System.out.printf(Locale.ROOT, "drift %.1f: LiveDrift vs the step before it, mean |diff| %.3f, worst %d%n", d, diff / (old.length * 3.0), worst);
				}
			}
			case "spot" -> {
				LiveShots.Spot spot = LiveShots.Spot.valueOf(args[5]);
				int[] px = r.render(LiveShots.of(spot), w, h, stillScale(w, h), null);
				write(px, w, h, new File(out, "still-" + spot.name().toLowerCase(Locale.ROOT) + ".png"));
			}
			case "cams" -> {
				// cams W H name:x,y,z,yaw,pitch,fov ...: trial cameras, one still each (framing work).
				for (int a = 5; a < args.length; a++) {
					String[] nv = args[a].split(":");
					String[] p = nv[1].split(",");
					LiveRenderer.Camera c = new LiveRenderer.Camera().set(Float.parseFloat(p[0]), Float.parseFloat(p[1]), Float.parseFloat(p[2]),
						Float.parseFloat(p[3]), Float.parseFloat(p[4]), Float.parseFloat(p[5]), 0);
					int[] px = r.render(c, w, h, stillScale(w, h), null);
					write(px, w, h, new File(out, "cam-" + nv[0] + ".png"));
					System.out.printf(Locale.ROOT, "%s: %s%n", nv[0], luma(px));
				}
			}
			case "alive" -> {
				// alive W H [seconds]: each spot at rest with its touches, 30 fps frames into alive-<spot>/.
				double secs = args.length > 5 ? Double.parseDouble(args[5]) : 0.2;
				LiveAmbient ambient = new LiveAmbient();
				for (LiveShots.Spot spot : LiveShots.Spot.values()) {
					int[] still = r.render(LiveShots.of(spot), w, h, stillScale(w, h), null);
					File dir = new File(out, "alive-" + spot.name().toLowerCase(Locale.ROOT));
					dir.mkdirs();
					write(still, w, h, new File(dir, "still.png"));
					int frames = (int) Math.round(secs * 30);
					for (int f = 0; f < frames; f++) {
						write(alive(ambient, still, spot, w, h, 1.0 + f / 30.0, 1), w, h, new File(dir, String.format(Locale.ROOT, "f%03d.png", f)));
					}
				}
			}
			case "panofaces", "panoview", "panostrip", "panovideo" -> pano(r, out, mode, w, h, args);
			case "video" -> video(r, out, w, h, false);
			case "video-full" -> video(r, out, w, h, true);
			case "bench" -> bench(r, w, h);
			default -> throw new IllegalArgumentException(mode);
		}
		pool.shutdownNow();
		zip.close();
	}

	/**
	 * The title's turning view: {@code panofaces W H} the four faces at the bucket for H (kept in the out dir and read back by
	 * the other modes), {@code panoview W H theta...} the view by the CPU version of the GPU's mesh (theta 0 also against the
	 * TITLE still: mean and 99th percentile difference), {@code panostrip W H} 24 views every 15 degrees and a contact sheet,
	 * {@code panovideo W H [speedup] [seconds]} frames of the turn at 60 fps.
	 */
	private static void pano(LiveRenderer r, File out, String mode, int w, int h, String[] args) throws Exception {
		int n = Integer.getInteger("live.face", LivePano.faceFor(w, h, Integer.MAX_VALUE, Runtime.getRuntime().maxMemory()));
		int tw = LivePano.textureWidth(n);
		int th = LivePano.textureHeight(n);
		int[][] faces = new int[4][];
		long a = System.nanoTime();
		for (int k = 0; k < 4; k++) {
			File f = new File(out, "face-" + n + "-f" + k + ".png");
			if (!mode.equals("panofaces") && f.isFile()) {
				BufferedImage img = ImageIO.read(f);
				faces[k] = img.getRGB(0, 0, tw, th, null, 0, tw);
				continue;
			}
			int wh = LivePano.windowHeightOf(n);
			float still = stillScale(Math.round(wh * 16 / 9.0F), wh);
			long b = System.nanoTime();
			faces[k] = LivePano.renderFace(r, k, n, stillScale(tw, th), LivePano.reflectionHeight(n, wh, still));
			System.out.printf(Locale.ROOT, "face %d (%dx%d, n %d, scale %.2f): %.0f ms%n", k, tw, th, n, stillScale(tw, th), (System.nanoTime() - b) / 1e6);
			write(faces[k], tw, th, f);
		}
		System.out.printf(Locale.ROOT, "faces ready in %.0f ms%n", (System.nanoTime() - a) / 1e6);
		switch (mode) {
			case "panoview" -> {
				for (int i = 5; i < args.length; i++) {
					double theta = Double.parseDouble(args[i]);
					int[] view = LivePano.renderCpu(faces, n, theta, w, h, r.vignette);
					write(view, w, h, new File(out, String.format(Locale.ROOT, "view-%dx%d-%03.0f.png", w, h, theta)));
					if (theta == 0) {
						int[] still = r.render(LiveShots.of(LiveShots.Spot.TITLE), w, h, stillScale(w, h), null);
						write(still, w, h, new File(out, String.format(Locale.ROOT, "still-%dx%d-title.png", w, h)));
						int[] hist = new int[256];
						double sum = 0;
						for (int p = 0; p < w * h; p++) {
							int d = 0;
							for (int s = 0; s <= 16; s += 8) {
								d = Math.max(d, Math.abs(((view[p] >> s) & 255) - ((still[p] >> s) & 255)));
							}
							hist[d]++;
							sum += d;
						}
						System.out.printf(Locale.ROOT, "theta 0 vs TITLE still %dx%d: mean |diff| %.2f/255, p99 %d, p99.9 %d, max %d%n", w, h,
							sum / (w * h), pct(hist, w * h, 0.99), pct(hist, w * h, 0.999), pct(hist, w * h, 1.0));
					}
				}
			}
			case "panostrip" -> {
				int cw = 320;
				int ch = Math.round(cw * h / (float) w);
				int[] sheet = new int[cw * 6 * ch * 4];
				for (int i = 0; i < 24; i++) {
					double theta = i * 15;
					int[] view = LivePano.renderCpu(faces, n, theta, w, h, r.vignette);
					write(view, w, h, new File(out, String.format(Locale.ROOT, "strip-%dx%d-%03d.png", w, h, i * 15)));
					int[] small = downscale(view, w, h, cw, ch);
					int ox = (i % 6) * cw;
					int oy = (i / 6) * ch;
					for (int y = 0; y < ch; y++) {
						System.arraycopy(small, y * cw, sheet, (oy + y) * cw * 6 + ox, cw);
					}
				}
				write(sheet, cw * 6, ch * 4, new File(out, String.format(Locale.ROOT, "strip-%dx%d-sheet.png", w, h)));
			}
			case "panovideo" -> {
				double speedup = args.length > 5 ? Double.parseDouble(args[5]) : 12;
				double seconds = args.length > 6 ? Double.parseDouble(args[6]) : 15;
				int frames = (int) Math.round(seconds * 60);
				for (int i = 0; i < frames; i++) {
					double theta = i / 60.0 * 2.0 * speedup;
					write(LivePano.renderCpu(faces, n, theta % 360, w, h, r.vignette), w, h, new File(out, String.format(Locale.ROOT, "f%05d.png", i)));
				}
			}
			default -> {
			}
		}
	}

	private static int[] downscale(int[] src, int sw, int sh, int w, int h) {
		int[] out = new int[w * h];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int x0 = x * sw / w;
				int x1 = Math.max(x0 + 1, (x + 1) * sw / w);
				int y0 = y * sh / h;
				int y1 = Math.max(y0 + 1, (y + 1) * sh / h);
				long rr = 0;
				long gg = 0;
				long bb = 0;
				int c = 0;
				for (int yy = y0; yy < y1; yy++) {
					for (int xx = x0; xx < x1; xx++) {
						int p = src[yy * sw + xx];
						rr += (p >> 16) & 255;
						gg += (p >> 8) & 255;
						bb += p & 255;
						c++;
					}
				}
				out[y * w + x] = 0xFF000000 | (int) (rr / c) << 16 | (int) (gg / c) << 8 | (int) (bb / c);
			}
		}
		return out;
	}

	static float stillScale(int w, int h) {
		return (float) Math.max(1.0, Math.min(2.0, Math.sqrt(8.3e6 / ((double) w * h))));
	}

	/** The drift step as the engine made it before LiveDrift (d414f437e): the full-size sky pass and its blend. */
	private static void oldDrift(LiveRenderer r, LiveRenderer.Camera cam, int w, int h, int[] base, byte[] cover, int[] sky0, int[] out)
		throws Exception {
		r.skyOnly(cam, w, h, cover, out);
		for (int k = 0; k < out.length; k++) {
			int a = cover[k] & 255;
			int c;
			if (a == 0) {
				c = base[k] & 0xFFFFFF;
			} else if (a == 255) {
				c = out[k];
			} else {
				int now = out[k];
				int was = sky0[k];
				int b = base[k];
				int rr = Math.max(0, Math.min(255, ((b >> 16) & 255) + (((now >> 16) & 255) - ((was >> 16) & 255)) * a / 255));
				int gg = Math.max(0, Math.min(255, ((b >> 8) & 255) + (((now >> 8) & 255) - ((was >> 8) & 255)) * a / 255));
				int bb = Math.max(0, Math.min(255, (b & 255) + ((now & 255) - (was & 255)) * a / 255));
				c = rr << 16 | gg << 8 | bb;
			}
			out[k] = c | 0xFF000000;
		}
	}

	static float motionScale(int w, int h) {
		return (float) Math.max(0.4, Math.min(0.67, Math.sqrt(1.45e6 / ((double) w * h))));
	}

	/** The click video: rest, Singleplayer, back, Multiplayer, back... Join; 60 fps frames as PNGs (motion frames scaled up). */
	private static void video(LiveRenderer r, File out, int w, int h, boolean full) throws Exception {
		LiveShots.Spot[] seq = full
			? new LiveShots.Spot[] {LiveShots.Spot.TITLE, LiveShots.Spot.SINGLEPLAYER, LiveShots.Spot.TITLE, LiveShots.Spot.MULTIPLAYER,
				LiveShots.Spot.TITLE, LiveShots.Spot.SETTINGS, LiveShots.Spot.TITLE, LiveShots.Spot.STORE, LiveShots.Spot.TITLE, LiveShots.Spot.JOIN}
			: new LiveShots.Spot[] {LiveShots.Spot.TITLE, LiveShots.Spot.SINGLEPLAYER, LiveShots.Spot.TITLE, LiveShots.Spot.MULTIPLAYER,
				LiveShots.Spot.TITLE, LiveShots.Spot.JOIN};
		int frame = 0;
		int fps = 60;
		float ms = motionScale(w, h);
		int[] lastMotion = null;
		LiveRenderer.Camera cur = new LiveRenderer.Camera();
		LiveAmbient ambient = new LiveAmbient();
		for (int k = 0; k < seq.length; k++) {
			LiveRenderer.Camera at = LiveShots.of(seq[k]);
			int[] still = r.render(at, w, h, stillScale(w, h), null);
			int hold = full ? 120 : (k == 0 ? 54 : 44);
			for (int f = 0; f < hold; f++) {
				int[] px = still;
				// As in the game: the last moving frame fades into the sharp still over 150 ms.
				if (lastMotion != null && f < 9) {
					px = blend(lastMotion, still, (f + 1) / 9.0F);
				} else {
					// At rest the place lives: its touches fade in over 0.8 s once the camera has landed.
					float strength = lastMotion == null ? 1 : Math.min(1, (f - 9) / 48.0F);
					px = alive(ambient, still, seq[k], w, h, frame / (double) fps, strength);
				}
				write(px, w, h, new File(out, String.format(Locale.ROOT, "f%05d.bmp", frame++)));
			}
			if (k + 1 == seq.length) {
				break;
			}
			LiveRenderer.Camera to = LiveShots.of(seq[k + 1]);
			long dur = LiveShots.duration(at, to);
			int frames = (int) (dur * fps / 1000);
			for (int f = 1; f <= frames; f++) {
				LiveShots.between(at, to, f / (float) frames, cur);
				int[] small = r.render(cur, w, h, ms, null);
				int[] sz = LiveRenderer.size(w, h, ms);
				lastMotion = upscale(small, sz[0], sz[1], w, h);
				int[] px = lastMotion;
				// The first moving frames fade out of the sharp still (no jump in sharpness as the move begins).
				if (f <= 6) {
					px = blend(still, lastMotion, f / 6.0F);
				}
				write(px, w, h, new File(out, String.format(Locale.ROOT, "f%05d.bmp", frame++)));
			}
		}
		System.out.println("frames " + frame);
	}

	/** The still with its resting touches over it (as the menu draws them), a new array. */
	static int[] alive(LiveAmbient ambient, int[] still, LiveShots.Spot spot, int w, int h, double seconds, float strength) {
		int[] o = still.clone();
		ambient.draw(new LiveAmbient.Painter() {
			@Override
			public void fill(int x0, int y0, int x1, int y1, int argb) {
				int a = argb >>> 24;
				for (int y = Math.max(0, y0); y < Math.min(h, y1); y++) {
					for (int x = Math.max(0, x0); x < Math.min(w, x1); x++) {
						o[y * w + x] = over(o[y * w + x], argb, a);
					}
				}
			}

			@Override
			public void still(int dx, int dy, int sx, int sy, int cw, int ch, int alpha) {
				for (int y = 0; y < ch; y++) {
					int ty = dy + y;
					int fy = sy + y;
					if (ty < 0 || ty >= h || fy < 0 || fy >= h) {
						continue;
					}
					for (int x = 0; x < cw; x++) {
						int tx = dx + x;
						int fx = sx + x;
						if (tx < 0 || tx >= w || fx < 0 || fx >= w) {
							continue;
						}
						o[ty * w + tx] = over(o[ty * w + tx], still[fy * w + fx], alpha);
					}
				}
			}
		}, spot, w, h, seconds, strength);
		return o;
	}

	private static int over(int dst, int src, int a) {
		int r = ((dst >> 16) & 255) + ((((src >> 16) & 255) - ((dst >> 16) & 255)) * a) / 255;
		int g = ((dst >> 8) & 255) + ((((src >> 8) & 255) - ((dst >> 8) & 255)) * a) / 255;
		int b = (dst & 255) + (((src & 255) - (dst & 255)) * a) / 255;
		return 0xFF000000 | r << 16 | g << 8 | b;
	}

	static int[] blend(int[] a, int[] b, float t) {
		int[] o = new int[a.length];
		int k = (int) (t * 256);
		for (int i = 0; i < a.length; i++) {
			int x = a[i];
			int y = b[i];
			int r = ((x >> 16) & 255) + ((((y >> 16) & 255) - ((x >> 16) & 255)) * k >> 8);
			int g = ((x >> 8) & 255) + ((((y >> 8) & 255) - ((x >> 8) & 255)) * k >> 8);
			int bl = (x & 255) + (((y & 255) - (x & 255)) * k >> 8);
			o[i] = 0xFF000000 | r << 16 | g << 8 | bl;
		}
		return o;
	}

	private static void bench(LiveRenderer r, int w, int h) throws Exception {
		LiveRenderer.Camera a = LiveShots.of(LiveShots.Spot.TITLE);
		LiveRenderer.Camera b = LiveShots.of(LiveShots.Spot.SINGLEPLAYER);
		LiveRenderer.Camera c = new LiveRenderer.Camera();
		for (float scale : new float[] {0.5F, motionScale(w, h), 0.67F, 1.0F}) {
			// Warm up.
			for (int k = 0; k < 6; k++) {
				r.render(LiveShots.between(a, b, k / 6.0F, c), w, h, scale, null);
			}
			LiveRenderer.tSetup = LiveRenderer.tSort = LiveRenderer.tRaster = LiveRenderer.tPost = LiveRenderer.visibleCount = 0;
			long total = 0;
			long worst = 0;
			int frames = 40;
			for (int k = 0; k < frames; k++) {
				long s = System.nanoTime();
				r.render(LiveShots.between(a, b, k / (float) frames, c), w, h, scale, null);
				long d = System.nanoTime() - s;
				total += d;
				worst = Math.max(worst, d);
			}
			System.out.printf(Locale.ROOT, "%dx%d motion scale %.2f: avg %.1f ms, worst %.1f ms | setup %.1f sort %.1f raster %.1f post %.1f visible %d%n", w, h, scale, total / 1e6 / frames, worst / 1e6, LiveRenderer.tSetup / 1e6 / frames, LiveRenderer.tSort / 1e6 / frames, LiveRenderer.tRaster / 1e6 / frames, LiveRenderer.tPost / 1e6 / frames, LiveRenderer.visibleCount / frames);
		}
		long s = System.nanoTime();
		r.render(a, w, h, stillScale(w, h), null);
		System.out.printf(Locale.ROOT, "%dx%d still (x%.2f): %.0f ms%n", w, h, stillScale(w, h), (System.nanoTime() - s) / 1e6);
	}

	static int[] upscale(int[] src, int sw, int sh, int w, int h) {
		int[] out = new int[w * h];
		for (int y = 0; y < h; y++) {
			float fy = (y + 0.5F) * sh / h - 0.5F;
			int y0 = Math.max(0, Math.min(sh - 1, (int) Math.floor(fy)));
			int y1 = Math.min(sh - 1, y0 + 1);
			float ay = Math.max(0, Math.min(1, fy - y0));
			for (int x = 0; x < w; x++) {
				float fx = (x + 0.5F) * sw / w - 0.5F;
				int x0 = Math.max(0, Math.min(sw - 1, (int) Math.floor(fx)));
				int x1 = Math.min(sw - 1, x0 + 1);
				float ax = Math.max(0, Math.min(1, fx - x0));
				int c00 = src[y0 * sw + x0];
				int c10 = src[y0 * sw + x1];
				int c01 = src[y1 * sw + x0];
				int c11 = src[y1 * sw + x1];
				int o = 0xFF000000;
				for (int sh2 = 16; sh2 >= 0; sh2 -= 8) {
					float v = ((c00 >> sh2) & 255) * (1 - ax) * (1 - ay) + ((c10 >> sh2) & 255) * ax * (1 - ay) + ((c01 >> sh2) & 255) * (1 - ax) * ay
						+ ((c11 >> sh2) & 255) * ax * ay;
					o |= Math.min(255, (int) (v + 0.5F)) << sh2;
				}
				out[y * w + x] = o;
			}
		}
		return out;
	}

	static String probe(LiveScene scene, LiveRenderer.Camera c, int w, int h, float px, float py) {
		double yaw = Math.toRadians(c.yaw);
		double pitch = Math.toRadians(c.pitch);
		double fx = Math.sin(yaw) * Math.cos(pitch);
		double fy = Math.sin(pitch);
		double fz = -Math.cos(yaw) * Math.cos(pitch);
		double rx = Math.cos(yaw);
		double rz = Math.sin(yaw);
		double ux = -rz * fy;
		double uy = rz * fx - rx * fz;
		double uz = rx * fy;
		double t = Math.tan(Math.toRadians(c.fov) / 2);
		double nx = (2 * (px + 0.5) / w - 1) * t * w / h;
		double ny = (1 - 2 * (py + 0.5) / h) * t;
		double dx = fx + rx * nx + ux * ny;
		double dy = fy + uy * ny;
		double dz = fz + rz * nx + uz * ny;
		java.util.List<String> hits = new java.util.ArrayList<>();
		StringBuilder out = new StringBuilder();
		for (double d = 0.2; d < 200; d += 0.05) {
			int x = (int) Math.floor(c.x + dx * d);
			int y = (int) Math.floor(c.y + dy * d);
			int z = (int) Math.floor(c.z + dz * d);
			LiveScene.Block b = scene.get(x, y, z);
			if (b != null && !hits.contains(b.name + x + y + z)) {
				hits.add(b.name + x + y + z);
				out.append(b.name).append(" at ").append(x).append(',').append(y).append(',').append(z).append(String.format(Locale.ROOT, " (%.1f); ", d));
				if (b.shape == LiveScene.CUBE || hits.size() > 4) {
					return out.toString();
				}
			}
		}
		return out + "sky";
	}

	/** Luminance (0..255): mean, median, 5th and 99th percentile, to compare with a reference picture. */
	static String luma(int[] px) {
		int[] hist = new int[256];
		double sum = 0;
		for (int c : px) {
			int l = (int) (((c >> 16) & 255) * 0.2126 + ((c >> 8) & 255) * 0.7152 + (c & 255) * 0.0722);
			hist[l]++;
			sum += l;
		}
		int n = px.length;
		return String.format(Locale.ROOT, "luma mean %.1f median %d p5 %d p99 %d", sum / n, pct(hist, n, 0.5), pct(hist, n, 0.05), pct(hist, n, 0.99));
	}

	private static int pct(int[] hist, int n, double q) {
		long need = (long) (n * q);
		long acc = 0;
		for (int k = 0; k < 256; k++) {
			acc += hist[k];
			if (acc > need) {
				return k;
			}
		}
		return 255;
	}

	static void write(int[] px, int w, int h, File f) throws Exception {
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		img.setRGB(0, 0, w, h, px, 0, w);
		ImageIO.write(img, f.getName().endsWith(".bmp") ? "bmp" : "png", f);
	}
}
