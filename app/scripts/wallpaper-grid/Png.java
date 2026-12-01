import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/** A small RGB PNG encoder that tries every row filter (fixed, and the per-row min-sum choice) and two deflate strategies, keeping the smallest file. */
final class Png {
	static byte[] encode(int[] rgb, int w, int h) throws Exception {
		byte[] best = null;
		for (int mode = 0; mode <= 5; mode++) {
			byte[] raw = filtered(rgb, w, h, mode);
			for (int strategy : new int[] { Deflater.DEFAULT_STRATEGY, Deflater.FILTERED }) {
				Deflater d = new Deflater(9);
				d.setStrategy(strategy);
				d.setInput(raw);
				d.finish();
				ByteArrayOutputStream z = new ByteArrayOutputStream();
				byte[] buf = new byte[1 << 16];
				while (!d.finished()) z.write(buf, 0, d.deflate(buf));
				d.end();
				byte[] png = wrap(z.toByteArray(), w, h);
				if (best == null || png.length < best.length) best = png;
			}
		}
		return best;
	}

	static void write(int[] rgb, int w, int h, File f) throws Exception { Files.write(f.toPath(), encode(rgb, w, h)); }

	private static byte[] filtered(int[] rgb, int w, int h, int mode) {
		int stride = w * 3;
		byte[] out = new byte[h * (stride + 1)];
		byte[] prev = new byte[stride], cur = new byte[stride], tmp = new byte[stride];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) { int c = rgb[y * w + x]; cur[3*x] = (byte) (c >> 16); cur[3*x+1] = (byte) (c >> 8); cur[3*x+2] = (byte) c; }
			int type = mode;
			if (mode == 5) {
				long bestSum = Long.MAX_VALUE;
				for (int t = 0; t <= 4; t++) { apply(t, cur, prev, tmp); long s = 0; for (byte b : tmp) s += Math.abs((int) b); if (s < bestSum) { bestSum = s; type = t; } }
			}
			apply(type, cur, prev, tmp);
			out[y * (stride + 1)] = (byte) type;
			System.arraycopy(tmp, 0, out, y * (stride + 1) + 1, stride);
			byte[] s = prev; prev = cur; cur = s;
		}
		return out;
	}

	private static void apply(int t, byte[] cur, byte[] prev, byte[] out) {
		for (int i = 0; i < cur.length; i++) {
			int x = cur[i] & 255, a = i >= 3 ? cur[i - 3] & 255 : 0, b = prev[i] & 255, c = i >= 3 ? prev[i - 3] & 255 : 0;
			int p = switch (t) { case 0 -> 0; case 1 -> a; case 2 -> b; case 3 -> (a + b) >> 1; default -> paeth(a, b, c); };
			out[i] = (byte) (x - p);
		}
	}

	private static int paeth(int a, int b, int c) { int p = a + b - c, pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c); return pa <= pb && pa <= pc ? a : pb <= pc ? b : c; }

	private static byte[] wrap(byte[] idat, int w, int h) throws Exception {
		ByteArrayOutputStream bo = new ByteArrayOutputStream();
		DataOutputStream o = new DataOutputStream(bo);
		o.write(new byte[] { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n' });
		ByteArrayOutputStream hdr = new ByteArrayOutputStream();
		DataOutputStream ho = new DataOutputStream(hdr);
		ho.writeInt(w); ho.writeInt(h); ho.write(8); ho.write(2); ho.write(0); ho.write(0); ho.write(0);
		chunk(o, "IHDR", hdr.toByteArray());
		chunk(o, "IDAT", idat);
		chunk(o, "IEND", new byte[0]);
		return bo.toByteArray();
	}

	private static void chunk(DataOutputStream o, String type, byte[] data) throws Exception {
		o.writeInt(data.length);
		byte[] t = type.getBytes("US-ASCII");
		o.write(t); o.write(data);
		CRC32 crc = new CRC32(); crc.update(t); crc.update(data);
		o.writeInt((int) crc.getValue());
	}
}
