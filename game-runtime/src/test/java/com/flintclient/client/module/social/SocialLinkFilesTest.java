package com.flintclient.client.module.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.module.social.SocialLink.Attachment;
import com.flintclient.client.module.social.SocialLink.Friends;
import com.flintclient.client.module.social.SocialLink.Message;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** Files in Friends answers (1.0.9, the app's game.rs): taken when well formed, left out otherwise; older answers still read. */
class SocialLinkFilesTest {
	static final String STEVE = "8667ba71b85a4004af54457a9734eed7";
	static final String ALEX = "ec561538f3fd461daff5086b22154bce";
	static final String FILE = "0b9e2f4c-6a0e-4c43-9a51-2f7f1d3c8e11";

	private static JsonObject json(String text) {
		return JsonParser.parseString(text).getAsJsonObject();
	}

	@Test
	void aMessagesFileIsRead() {
		Message m = SocialLink.readMessage(json("""
			{"id":5,"from":"%s","to":"%s","body":"","sensitive":false,"at":1,"read":false,
			 "attachment":{"id":"%s","name":"2026-12-20_10.00.00.png","kind":"image","type":"image/png","size":123456,"width":1920,"height":1080,"deleted":false}}
			""".formatted(ALEX, STEVE, FILE.toUpperCase())));
		assertNotNull(m);
		Attachment a = m.attachment();
		assertNotNull(a);
		assertEquals(FILE, a.id(), "lowercase");
		assertTrue(a.image());
		assertEquals(1920, a.width());
		assertEquals(123456, a.size());
		assertEquals("", m.body(), "a file may come without text");
		assertFalse(a.deleted());
	}

	@Test
	void aMalformedFileIsLeftOutNotTheMessage() {
		Message m = SocialLink.readMessage(json("""
			{"id":5,"from":"%s","to":"%s","body":"hi","attachment":{"id":"../../etc","name":"x","kind":"image"}}
			""".formatted(ALEX, STEVE)));
		assertNotNull(m);
		assertNull(m.attachment(), "a bad id never names a file");
		Message kind = SocialLink.readMessage(json("""
			{"id":5,"from":"%s","to":"%s","body":"hi","attachment":{"id":"%s","name":"x.exe","kind":"program"}}
			""".formatted(ALEX, STEVE, FILE)));
		assertNotNull(kind);
		assertNull(kind.attachment(), "an unknown kind");
		Message old = SocialLink.readMessage(json("{\"id\":5,\"from\":\"%s\",\"to\":\"%s\",\"body\":\"hi\"}".formatted(ALEX, STEVE)));
		assertNotNull(old);
		assertNull(old.attachment(), "an app before 1.0.9");
	}

	@Test
	void namesAndTypesAreCleaned() {
		Attachment a = SocialLink.readAttachment(json("""
			{"id":"%s","name":"..\\\\..\\\\evil/\\u0007name.zip  ","kind":"resource_pack","type":"TEXT/HTML<script>","size":-5,"deleted":true}
			""".formatted(FILE)));
		assertNotNull(a);
		assertFalse(a.name().contains("/") || a.name().contains("\\") || a.name().contains("\u0007"), a.name());
		assertEquals("application/octet-stream", a.type(), "a type that isn't one");
		assertEquals(0, a.size());
		assertTrue(a.deleted());
		assertTrue(a.pack());
		assertTrue(a.zip());
		assertNull(SocialLink.fileName("   "));
		assertEquals("x".repeat(100), SocialLink.fileName("x".repeat(300)), "at most 100 characters");
	}

	@Test
	void uploadsAndLastMessagesAreRead() {
		Friends f = SocialLink.readFriends(json("""
			{"phase":"ready","friends":[{"uuid":"%s","name":"Alex","status":"online","last":{"id":9,"mine":true,"body":"","sensitive":false,"attachment":"image","at":5}}],
			 "uploads":[{"clientId":"0C2B7C1E-1111-4222-8333-944455556666","to":"%s","name":"shot.png","size":1000,"sent":400,"state":"uploading","error":null,"messageId":null},
			            {"clientId":"bad id!","to":"%s","name":"x","size":1,"sent":0,"state":"uploading"},
			            {"clientId":"abc","to":"%s","name":"x","size":1,"sent":0,"state":"exploded"},
			            {"clientId":"def","to":"%s","name":"big.png","size":9,"sent":0,"state":"failed","error":"too_large","messageId":null}]}
			""".formatted(ALEX, ALEX, ALEX, ALEX, ALEX)), null);
		assertEquals(2, f.uploads().size(), "malformed ones are left out");
		assertEquals("0c2b7c1e-1111-4222-8333-944455556666", f.uploads().get(0).clientId());
		assertEquals(0.4F, f.uploads().get(0).progress(), 0.001F);
		assertTrue(f.uploads().get(0).running());
		assertEquals("too_large", f.uploads().get(1).error());
		assertEquals(-1, f.uploads().get(1).messageId());
		SocialLink.Last last = f.friends().get(0).last();
		assertNotNull(last);
		assertEquals("image", last.attachment());
		assertTrue(last.mine());
		Friends old = SocialLink.readFriends(json("{\"phase\":\"ready\",\"friends\":[{\"uuid\":\"%s\",\"name\":\"Alex\"}]}".formatted(ALEX)), null);
		assertEquals(java.util.List.of(), old.uploads(), "an app before 1.0.9");
		assertNull(old.friends().get(0).last());
	}
}
