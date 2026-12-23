package com.flintclient.client.control.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpClient;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** The game's one HTTP client: asked for without waiting, made once, the same for every transport. */
class GameHttpTest {
	@Test
	void askingNeverWaitsAndEveryoneGetsTheSameClient() throws Exception {
		CompletableFuture<HttpClient> asked = GameHttp.clientAsync();
		HttpClient made = asked.get(30, TimeUnit.SECONDS);
		assertNotNull(made);
		assertTrue(GameHttp.ready());
		assertSame(made, GameHttp.client());
		assertSame(made, GameHttp.clientAsync().getNow(null), "once made, an ask is answered at once");
		assertEquals(HttpClient.Redirect.NEVER, made.followRedirects());
		assertEquals(GameHttp.CONNECT_TIMEOUT, made.connectTimeout().orElseThrow());
	}

	@Test
	void theTransportsAreMadeWithoutTheClient() {
		// Made on the render thread (presence, offline identities): nothing is built until a request goes out.
		assertNotNull(StoreCosmeticsClient.http());
		assertNotNull(ProfileShareClient.http());
	}
}
