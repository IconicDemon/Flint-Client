package com.flintclient.client.control.store;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/**
 * The game's one Java HTTP client, shared by the Store cosmetics, profile share and presence clients (the same short
 * connect timeout, no redirects, no cookies). Making one loads java.net.http and starts its selector thread, which took
 * 0.5 to 1.6 s on a busy PC when it happened on the render thread at the title screen. It is made on a daemon worker
 * ({@link #clientAsync}, {@link StoreStart}); the transports ask for it per request and never wait for it on the caller's
 * thread, and there is only one instead of three.
 */
public final class GameHttp {
	static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

	private static volatile @Nullable HttpClient client;
	private static volatile @Nullable CompletableFuture<HttpClient> making;
	/** Guards making the client (held while it is made, on a worker). */
	private static final Object BUILD = new Object();
	/** Guards starting the worker (never held while the client is made, so asking never waits). */
	private static final Object START = new Object();

	private GameHttp() {
	}

	/**
	 * The shared client, made here when it isn't yet: workers only (a caller that comes while another worker makes it waits
	 * for that one). Code on the render thread uses {@link #clientAsync}.
	 */
	public static HttpClient client() {
		HttpClient c = client;
		if (c == null) {
			synchronized (BUILD) {
				c = client;
				if (c == null) {
					c = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build();
					client = c;
				}
			}
		}
		return c;
	}

	/** The shared client once made: at once when it is, else made on a daemon worker (started by the first ask). Never waits. */
	public static CompletableFuture<HttpClient> clientAsync() {
		HttpClient c = client;
		if (c != null) {
			return CompletableFuture.completedFuture(c);
		}
		CompletableFuture<HttpClient> f = making;
		if (f == null) {
			synchronized (START) {
				f = making;
				if (f == null) {
					f = CompletableFuture.supplyAsync(GameHttp::client, task -> {
						Thread t = new Thread(task, "Flint HTTP set-up");
						t.setDaemon(true);
						t.start();
					});
					making = f;
				}
			}
		}
		return f;
	}

	/** Whether the client is made, so {@link #client()} returns at once. */
	public static boolean ready() {
		return client != null;
	}
}
