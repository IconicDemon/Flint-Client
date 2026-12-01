package com.flintclient.client.control.feature.clips;

import com.sun.jna.Callback;
import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * WASAPI process loopback (Windows 10 2004+) through JNA, written against JNA's oldest API (Function, Memory, Callback) so it
 * runs on every Minecraft line's JNA: {@code ActivateAudioInterfaceAsync("VAD\\Process_Loopback", IAudioClient, {PROCESS_LOOPBACK,
 * pid, include tree})} → IAudioClient (48 kHz stereo s16, the system converts) → IAudioCaptureClient, read on its own thread
 * when Windows signals a packet. COM calls go through the objects' vtables.
 */
public final class WasapiLoopback implements AudioCapture {
	private static final int VT_BLOB = 65;
	private static final int AUDCLNT_STREAMFLAGS_LOOPBACK = 0x00020000;
	private static final int AUDCLNT_STREAMFLAGS_EVENTCALLBACK = 0x00040000;
	private static final int AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM = 0x80000000;
	private static final int AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY = 0x08000000;
	private static final int AUDCLNT_BUFFERFLAGS_SILENT = 0x2;
	private static final int E_NOINTERFACE = 0x80004002;

	private static final Memory IID_IAUDIOCLIENT = guid("1CB9AD4C-DBFA-4C32-B178-C2F568A703B2");
	private static final Memory IID_IAUDIOCAPTURECLIENT = guid("C8ADBD64-E71E-48A0-A4DE-185C395CD317");
	private static final Memory IID_IUNKNOWN = guid("00000000-0000-0000-C000-000000000046");
	private static final Memory IID_HANDLER = guid("41D949AB-9862-444A-80F6-C261334DA5EB");
	private static final Memory IID_AGILE = guid("94EA2B94-E9CC-49E0-C0FF-EE64CA8F5B90");

	private final long pid;
	private final Consumer<short[]> sink;
	private final Thread thread;
	private final CountDownLatch started = new CountDownLatch(1);
	private volatile boolean running = true;
	private volatile String failure = "";

	private WasapiLoopback(long pid, Consumer<short[]> sink) {
		this.pid = pid;
		this.sink = sink;
		thread = new Thread(this::run, "Flint Recap audio");
		thread.setDaemon(true);
		thread.setPriority(Thread.NORM_PRIORITY + 1);
	}

	static WasapiLoopback start(long pid, Consumer<short[]> sink) throws Exception {
		WasapiLoopback w = new WasapiLoopback(pid, sink);
		w.thread.start();
		if (!w.started.await(12, TimeUnit.SECONDS)) {
			w.close();
			throw new IllegalStateException("Windows didn't open the game's audio in time");
		}
		if (!w.failure.isEmpty()) {
			throw new IllegalStateException(w.failure);
		}
		return w;
	}

	@Override
	public void close() {
		running = false;
		try {
			thread.join(1000);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private void run() {
		Pointer client = null;
		Pointer capture = null;
		Pointer event = null;
		boolean comStarted = false;
		try {
			int hr = Function.getFunction("ole32", "CoInitializeEx").invokeInt(new Object[] {null, 0});
			comStarted = hr >= 0;
			Memory params = new Memory(12);
			params.setInt(0, 1); // AUDIOCLIENT_ACTIVATION_TYPE_PROCESS_LOOPBACK
			params.setInt(4, (int) pid);
			params.setInt(8, 0); // PROCESS_LOOPBACK_MODE_INCLUDE_TARGET_PROCESS_TREE
			Memory prop = new Memory(24);
			prop.clear();
			prop.setShort(0, (short) VT_BLOB);
			prop.setInt(8, 12);
			prop.setPointer(16, params);
			Handler handler = new Handler();
			Memory op = new Memory(com.sun.jna.Native.POINTER_SIZE);
			op.setPointer(0, null);
			hr = Function.getFunction("Mmdevapi", "ActivateAudioInterfaceAsync")
				.invokeInt(new Object[] {new WString("VAD\\Process_Loopback"), IID_IAUDIOCLIENT, prop, handler.self, op});
			check(hr, "ActivateAudioInterfaceAsync");
			if (!handler.done.await(10, TimeUnit.SECONDS)) {
				throw new IllegalStateException("no answer from Windows audio");
			}
			check(handler.hr, "activating process loopback");
			client = handler.result;
			release(op.getPointer(0));
			Memory format = new Memory(18);
			format.setShort(0, (short) 1); // WAVE_FORMAT_PCM
			format.setShort(2, (short) 2);
			format.setInt(4, FfLive.RATE);
			format.setInt(8, FfLive.RATE * 4);
			format.setShort(12, (short) 4);
			format.setShort(14, (short) 16);
			format.setShort(16, (short) 0);
			int flags = AUDCLNT_STREAMFLAGS_LOOPBACK | AUDCLNT_STREAMFLAGS_EVENTCALLBACK | AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM
				| AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY;
			check(call(client, 3, 0, flags, 2_000_000L, 0L, format, null), "IAudioClient.Initialize");
			event = (Pointer) Function.getFunction("kernel32", "CreateEventW").invoke(Pointer.class, new Object[] {null, 0, 0, null});
			check(call(client, 13, event), "IAudioClient.SetEventHandle");
			Memory out = new Memory(com.sun.jna.Native.POINTER_SIZE);
			check(call(client, 14, IID_IAUDIOCAPTURECLIENT, out), "IAudioClient.GetService");
			capture = out.getPointer(0);
			check(call(client, 10), "IAudioClient.Start");
			started.countDown();
			Function wait = Function.getFunction("kernel32", "WaitForSingleObject");
			Memory size = new Memory(4);
			Memory data = new Memory(com.sun.jna.Native.POINTER_SIZE);
			Memory frames = new Memory(4);
			Memory bufFlags = new Memory(4);
			while (running) {
				wait.invokeInt(new Object[] {event, 100});
				while (running) {
					check(call(capture, 5, size), "GetNextPacketSize");
					int n = size.getInt(0);
					if (n <= 0) {
						break;
					}
					check(call(capture, 3, data, frames, bufFlags, null, null), "GetBuffer");
					int count = frames.getInt(0);
					short[] pcm = new short[count * 2];
					if ((bufFlags.getInt(0) & AUDCLNT_BUFFERFLAGS_SILENT) == 0) {
						data.getPointer(0).read(0, pcm, 0, pcm.length);
					}
					call(capture, 4, count);
					if (count > 0) {
						sink.accept(pcm);
					}
				}
			}
			call(client, 11);
		} catch (Throwable e) {
			failure = e.getMessage() == null ? e.toString() : e.getMessage();
			if (started.getCount() > 0) {
				started.countDown();
			} else {
				com.flintclient.client.FlintLog.LOGGER.warn("Recap: game sound capture stopped", e);
			}
		} finally {
			release(capture);
			release(client);
			if (event != null) {
				Function.getFunction("kernel32", "CloseHandle").invokeInt(new Object[] {event});
			}
			if (comStarted) {
				Function.getFunction("ole32", "CoUninitialize").invokeVoid(new Object[0]);
			}
		}
	}

	private static void check(int hr, String what) {
		if (hr < 0) {
			throw new IllegalStateException(what + " failed (0x" + Integer.toHexString(hr) + ")");
		}
	}

	/** Calls a COM method: {@code obj->vtable[index](obj, args...)}. */
	private static int call(Pointer obj, int index, Object... args) {
		Pointer fn = obj.getPointer(0).getPointer((long) index * com.sun.jna.Native.POINTER_SIZE);
		Object[] all = new Object[args.length + 1];
		all[0] = obj;
		System.arraycopy(args, 0, all, 1, args.length);
		return Function.getFunction(fn).invokeInt(all);
	}

	/**
	 * A callback's native entry point: {@code CallbackReference.getFunctionPointer}, a public method of a class that JNA 3.4
	 * (Minecraft 1.8.9's JNA) keeps package-private, so it is reached by reflection on every line (1.8.9 doesn't compile a direct
	 * call).
	 */
	private static Pointer pointerOf(Callback cb) {
		try {
			java.lang.reflect.Method m = Class.forName("com.sun.jna.CallbackReference").getMethod("getFunctionPointer", Callback.class);
			m.setAccessible(true);
			return (Pointer) m.invoke(null, cb);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("JNA can't make a callback pointer", e);
		}
	}

	private static void release(Pointer obj) {
		if (obj != null) {
			call(obj, 2);
		}
	}

	private static Memory guid(String s) {
		String[] p = s.split("-");
		Memory m = new Memory(16);
		m.setInt(0, (int) Long.parseLong(p[0], 16));
		m.setShort(4, (short) Integer.parseInt(p[1], 16));
		m.setShort(6, (short) Integer.parseInt(p[2], 16));
		String rest = p[3] + p[4];
		for (int i = 0; i < 8; i++) {
			m.setByte(8 + i, (byte) Integer.parseInt(rest.substring(i * 2, i * 2 + 2), 16));
		}
		return m;
	}

	private static boolean same(Pointer a, Memory b) {
		if (a == null) {
			return false;
		}
		byte[] x = a.getByteArray(0, 16);
		byte[] y = b.getByteArray(0, 16);
		return java.util.Arrays.equals(x, y);
	}

	public interface QueryInterface extends Callback {
		int invoke(Pointer self, Pointer riid, Pointer out);
	}

	public interface RefCount extends Callback {
		int invoke(Pointer self);
	}

	public interface Completed extends Callback {
		int invoke(Pointer self, Pointer operation);
	}

	/** IActivateAudioInterfaceCompletionHandler (and IAgileObject): a COM object made of JNA callbacks, kept alive here. */
	private static final class Handler {
		final Memory self = new Memory(com.sun.jna.Native.POINTER_SIZE);
		final Memory vtable = new Memory(4L * com.sun.jna.Native.POINTER_SIZE);
		final CountDownLatch done = new CountDownLatch(1);
		volatile int hr = -1;
		volatile Pointer result;
		final QueryInterface qi = (me, riid, out) -> {
			if (same(riid, IID_IUNKNOWN) || same(riid, IID_HANDLER) || same(riid, IID_AGILE)) {
				out.setPointer(0, me);
				return 0;
			}
			out.setPointer(0, null);
			return E_NOINTERFACE;
		};
		final RefCount addRef = me -> 1;
		final RefCount releaseRef = me -> 1;
		final Completed completed = (me, operation) -> {
			try {
				Memory status = new Memory(4);
				Memory unknown = new Memory(com.sun.jna.Native.POINTER_SIZE);
				unknown.setPointer(0, null);
				int r = call(operation, 3, status, unknown);
				hr = r < 0 ? r : status.getInt(0);
				result = unknown.getPointer(0);
			} catch (Throwable e) {
				hr = -1;
			} finally {
				done.countDown();
			}
			return 0;
		};

		Handler() {
			vtable.setPointer(0, pointerOf(qi));
			vtable.setPointer(com.sun.jna.Native.POINTER_SIZE, pointerOf(addRef));
			vtable.setPointer(2L * com.sun.jna.Native.POINTER_SIZE, pointerOf(releaseRef));
			vtable.setPointer(3L * com.sun.jna.Native.POINTER_SIZE, pointerOf(completed));
			self.setPointer(0, vtable);
		}
	}
}
