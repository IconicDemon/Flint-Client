package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.store.PresenceClient;
import com.flintclient.client.control.store.ProfileShareClient;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class OfflineIdentitiesTest {
	private static final UUID ACCOUNT = UUID.fromString("11111111-1111-4111-8111-111111111111");
	private static final UUID PEBBLE_ACCOUNT = UUID.fromString("22222222-2222-4222-8222-222222222222");
	private static final UUID YOU_OFFLINE = OfflineIdentities.offlineId("Me");
	private static final UUID PEBBLE_OFFLINE = OfflineIdentities.offlineId("Pebble");

	private final Map<String, UUID> mojang = new HashMap<>(Map.of("pebble", PEBBLE_ACCOUNT, "me", ACCOUNT));
	private Set<UUID> flint = Set.of(PEBBLE_ACCOUNT);
	private final List<List<String>> namesAsked = new ArrayList<>();
	private final List<List<UUID>> presenceAsked = new ArrayList<>();

	private OfflineIdentities ids() {
		return new OfflineIdentities(names -> {
			namesAsked.add(names);
			StringBuilder body = new StringBuilder("[");
			for (String n : names) {
				UUID id = mojang.get(n);
				if (id != null) {
					body.append(body.length() > 1 ? "," : "").append("{\"id\":\"").append(id.toString().replace("-", "")).append("\",\"name\":\"")
						.append(n).append("\"}");
				}
			}
			return CompletableFuture.completedFuture(new ProfileShareClient.Reply(200, body.append(']').toString()));
		}, accounts -> {
			presenceAsked.add(accounts);
			Map<UUID, String> on = new HashMap<>();
			for (UUID a : accounts) {
				if (flint.contains(a)) {
					on.put(a, "default");
				}
			}
			return CompletableFuture.completedFuture(new PresenceClient.Found(PresenceClient.Status.OK, on));
		});
	}

	/** One gathering of you and {@code others} (name to UUID in the world); answers what each is looked up as. */
	private Map<String, UUID> gather(OfflineIdentities ids, long now, UUID you, Map<String, UUID> others) {
		ids.begin(now, ACCOUNT, you, "Me");
		Map<String, UUID> as = new HashMap<>();
		UUID self = ids.account(you, "Me", now);
		if (self != null) {
			as.put("Me", self);
		}
		others.forEach((name, id) -> {
			UUID a = ids.account(id, name, now);
			if (a != null) {
				as.put(name, a);
			}
		});
		ids.tick(now);
		return as;
	}

	@Test
	void anOfflineIdIsExactlyTheNameBasedOne() {
		assertTrue(OfflineIdentities.isOfflineId(PEBBLE_OFFLINE, "Pebble"));
		assertFalse(OfflineIdentities.isOfflineId(PEBBLE_OFFLINE, "pebble"), "another name, another UUID");
		assertFalse(OfflineIdentities.isOfflineId(PEBBLE_ACCOUNT, "Pebble"));
	}

	@Test
	void onAnOfflineServerYouAreYourAccountAtOnce() {
		OfflineIdentities ids = ids();
		assertEquals(ACCOUNT, gather(ids, 0, YOU_OFFLINE, Map.of()).get("Me"));
		assertTrue(ids.offlineServer());
	}

	@Test
	void anotherPlayerIsTheirAccountOnlyOnceFlintProvesItIsPlaying() {
		OfflineIdentities ids = ids();
		Map<String, UUID> others = Map.of("Pebble", PEBBLE_OFFLINE);
		assertNull(gather(ids, 0, YOU_OFFLINE, others).get("Pebble"), "not known yet");
		long t = OfflineIdentities.MIN_INTERVAL_NANOS;
		assertNull(gather(ids, t, YOU_OFFLINE, others).get("Pebble"), "named, but not proven on Flint yet");
		assertEquals(List.of(List.of(PEBBLE_ACCOUNT)), presenceAsked);
		assertEquals(PEBBLE_ACCOUNT, gather(ids, 2 * t, YOU_OFFLINE, others).get("Pebble"));
	}

	@Test
	void aNameWhoseAccountIsntOnFlintGetsNothing() {
		flint = Set.of();
		OfflineIdentities ids = ids();
		Map<String, UUID> others = Map.of("Pebble", PEBBLE_OFFLINE);
		for (int i = 0; i < 5; i++) {
			assertNull(gather(ids, i * OfflineIdentities.PRESENCE_NANOS, YOU_OFFLINE, others).get("Pebble"));
		}
	}

	@Test
	void onAnOnlineModeServerNobodyIsMappedByName() {
		OfflineIdentities ids = ids();
		// The server gave you your account's UUID: an offline-style UUID there is an NPC or a fake, never a Flint player.
		for (int i = 0; i < 4; i++) {
			Map<String, UUID> as = gather(ids, i * OfflineIdentities.PRESENCE_NANOS, ACCOUNT, Map.of("Pebble", PEBBLE_OFFLINE));
			assertTrue(as.isEmpty());
		}
		assertTrue(namesAsked.isEmpty() && presenceAsked.isEmpty(), "nothing is asked");
	}

	@Test
	void aUuidThatIsntTheNamesOfflineOneIsNeverMapped() {
		OfflineIdentities ids = ids();
		Map<String, UUID> others = Map.of("Pebble", UUID.nameUUIDFromBytes("Pebble".getBytes()));
		for (int i = 0; i < 4; i++) {
			assertNull(gather(ids, i * OfflineIdentities.PRESENCE_NANOS, YOU_OFFLINE, others).get("Pebble"));
		}
		assertTrue(namesAsked.isEmpty());
	}

	@Test
	void someoneElseUsingYourNameNeverGetsYourAccount() {
		OfflineIdentities ids = ids();
		flint = Set.of(ACCOUNT);
		// "me" on another player (can't happen on one server, but a renamed bot could): never your account.
		Map<String, UUID> others = Map.of("ME", OfflineIdentities.offlineId("ME"));
		for (int i = 0; i < 4; i++) {
			assertNull(gather(ids, i * OfflineIdentities.PRESENCE_NANOS, YOU_OFFLINE, others).get("ME"));
		}
	}

	@Test
	void mojangsAnswerIsChecked() {
		assertNull(OfflineIdentities.readByName(new ProfileShareClient.Reply(429, "")));
		assertNull(OfflineIdentities.readByName(new ProfileShareClient.Reply(200, "{}")));
		assertEquals(Map.of(), OfflineIdentities.readByName(new ProfileShareClient.Reply(200, "[{\"id\":\"zz\",\"name\":\"Pebble\"}]")));
		assertEquals(Map.of("pebble", PEBBLE_ACCOUNT),
			OfflineIdentities.readByName(new ProfileShareClient.Reply(200, "[{\"id\":\"22222222222242228222222222222222\",\"name\":\"Pebble\"}]")));
	}
}
