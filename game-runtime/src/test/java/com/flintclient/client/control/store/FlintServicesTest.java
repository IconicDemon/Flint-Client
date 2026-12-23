package com.flintclient.client.control.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/**
 * Where Flint's services are: the jar's own file, else what the Flint app passes at launch. Owner 12-21: the released 1.0.9
 * jars said {"configured":false} (built without FLINT_SUPABASE_URL), so Daily rewards said "aren't in this version" for a
 * signed-in player while the app itself reached the services.
 */
class FlintServicesTest {
	private static final String URL = "https://abcdefghijklmnopqrst.supabase.co";
	private static final String KEY = "sb_publishable_abc123";

	@Test
	void aJarBuiltWithoutServicesSaysSo() {
		assertNull(FlintServices.parse("{\"configured\":false}"));
		assertNull(FlintServices.parse("not json"));
		assertNull(FlintServices.parse(null));
	}

	@Test
	void aJarBuiltWithServicesNamesThem() {
		FlintServices s = FlintServices.parse("{\"configured\":true,\"supabaseUrl\":\"" + URL + "/\",\"supabaseAnonKey\":\" " + KEY + " \"}");
		assertNotNull(s);
		assertEquals(URL, s.baseUrl());
		assertEquals(KEY, s.anonKey());
	}

	@Test
	void theAppsServicesAtLaunchAreUsedUnderTheSameRules() {
		FlintServices s = FlintServices.launched(URL + "/", KEY);
		assertNotNull(s);
		assertEquals(URL, s.baseUrl());
		assertEquals(KEY, s.anonKey());
		assertEquals(URL + "/rest/v1/rpc/flint_rewards_status", s.rpc("flint_rewards_status").toString());
	}

	@Test
	void nothingOrSomethingUnusableAtLaunchIsNoServices() {
		assertNull(FlintServices.launched(null, KEY));
		assertNull(FlintServices.launched(URL, null));
		assertNull(FlintServices.launched("", KEY));
		assertNull(FlintServices.launched(URL, "  "));
		// Plain http only for this computer; never a secret key; nothing after the host.
		assertNull(FlintServices.launched("http://abcdefghijklmnopqrst.supabase.co", KEY));
		assertNotNull(FlintServices.launched("http://127.0.0.1:8788", KEY));
		assertNull(FlintServices.launched(URL, "sb_secret_abc"));
		assertNull(FlintServices.launched(URL + "?x=1", KEY));
		assertNull(FlintServices.launched(URL, "has space"));
	}
}
