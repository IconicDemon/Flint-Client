package com.flintclient.client.module.social.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.module.account.LauncherLink.LinkException;
import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.module.social.SocialLink.LocalFile;
import com.flintclient.client.module.social.SocialLink.Upload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Sending files from the game: the quick checks, the contract's words, and an app or server that can't take files. */
class ChatFilesTest {
	private static final String PLAYING = "8667ba71b85a4004af54457a9734eed7";
	private static final String FRIEND = "ec561538f3fd461daff5086b22154bce";

	/** The app's answers, as a test wants them; records what was asked. */
	static final class FakeLink implements ChatFiles.Link {
		final List<String> asked = new ArrayList<>();
		String cancelFails;
		boolean cancelUnreachable;
		String attachFails;

		@Override
		public SocialLink.Started attach(String playing, String to, String path, String body, boolean sensitive, String clientId) throws LinkException {
			asked.add("attach " + Path.of(path).getFileName());
			if (attachFails != null) {
				throw new LinkException(attachFails, false);
			}
			return new SocialLink.Started(Path.of(path).getFileName().toString(), 10, "image");
		}

		@Override
		public void cancelUpload(String playing, String clientId) throws LinkException {
			asked.add("cancelUpload");
			if (cancelUnreachable) {
				throw new LinkException("unreachable", true);
			}
			if (cancelFails != null) {
				throw new LinkException(cancelFails, false);
			}
		}

		@Override
		public LocalFile attachmentFile(String playing, String id) throws LinkException {
			asked.add("attachment " + id);
			throw new LinkException("attachment_not_found", false);
		}

		@Override
		public String saveAttachment(String playing, String id) throws LinkException {
			asked.add("saveAttachment " + id);
			return "C:/Users/me/Downloads/build.litematic";
		}
	}

	private static ChatFiles files(FakeLink link, AtomicLong clock) {
		return new ChatFiles(link, Runnable::run, Runnable::run, clock::get);
	}

	@Test
	void theQuickChecksMatchTheContract() {
		assertNull(ChatFiles.check("screenshot.png", 1_000_000));
		assertNull(ChatFiles.check("2026-12-20_10.00.00.PNG", 5_242_880), "exactly 5 MB goes; the extension in any case");
		assertEquals("too_large", ChatFiles.check("huge.png", 5_242_881), "\"Files can be up to 5 MB.\"");
		assertEquals("blocked_type", ChatFiles.check("mod.jar", 10), "every .jar");
		assertEquals("blocked_type", ChatFiles.check("setup.exe", 10));
		assertEquals("blocked_type", ChatFiles.check("run.ps1", 10));
		assertEquals("blocked_type", ChatFiles.check("notes.docx", 10), "anything not on the list");
		assertEquals("blocked_type", ChatFiles.check("no-extension", 10));
		assertNull(ChatFiles.check("pack.zip", 10), "a resource pack (the app and server look inside)");
		assertNull(ChatFiles.check("build.litematic", 10));
		assertEquals("empty", ChatFiles.check("empty.png", 0));
		assertEquals("Files can be up to 5 MB.", ChatFiles.errorText("too_large"));
		assertEquals("This file type can't be sent.", ChatFiles.errorText("blocked_type"));
		assertEquals("Slow down, try again in a moment.", ChatFiles.errorText("rate_limited"));
		assertEquals("You can only send files to friends.", ChatFiles.errorText("not_friends"));
		assertEquals("Couldn't upload. Try again.", ChatFiles.errorText("storage_error"));
		assertEquals("File no longer available.", ChatFiles.errorText("attachment_not_found"));
	}

	@Test
	void filesOnDiskAreChecked(@TempDir Path dir) throws Exception {
		Path small = dir.resolve("shot.png");
		Files.write(small, new byte[] {(byte) 0x89, 'P', 'N', 'G'});
		assertNull(ChatFiles.check(small));
		Path big = dir.resolve("big.png");
		Files.write(big, new byte[(int) ChatFiles.MAX_FILE + 1]);
		assertEquals("too_large", ChatFiles.check(big));
		assertEquals("unreadable", ChatFiles.check(dir.resolve("gone.png")));
		Path jar = dir.resolve("mod.jar");
		Files.write(jar, new byte[] {1});
		assertEquals("blocked_type", ChatFiles.check(jar), "refused unread");
	}

	@Test
	void anAppThatTakesFilesShowsThePaperclip(@TempDir Path dir) throws Exception {
		FakeLink link = new FakeLink();
		AtomicLong clock = new AtomicLong(1000);
		ChatFiles files = files(link, clock);
		assertEquals(ChatFiles.Ability.UNKNOWN, files.ability());
		assertTrue(files.canAttach(PLAYING), "a Cancel of nothing answered: a 1.0.9 app");
		assertTrue(files.canAttach(PLAYING));
		assertEquals(1, link.asked.stream().filter("cancelUpload"::equals).count(), "asked once");
		Path shot = dir.resolve("shot.png");
		Files.write(shot, new byte[] {1, 2, 3});
		String id = files.send(PLAYING, FRIEND, shot, "look");
		assertNotNull(id);
		assertTrue(link.asked.contains("attach shot.png"));
		List<Upload> uploads = files.uploads(FRIEND);
		assertEquals(1, uploads.size(), "shown as uploading until the app lists it");
		assertEquals("uploading", uploads.get(0).state());
		assertEquals(List.of(), files.uploads("someone else"));
		clock.addAndGet(ChatFiles.LOCAL_SHOWN_MILLIS + 1);
		assertEquals(List.of(), files.uploads(FRIEND), "the app's own list takes over");
	}

	@Test
	void anOldAppHidesThePaperclip(@TempDir Path dir) throws Exception {
		FakeLink link = new FakeLink();
		link.cancelFails = "bad request";
		ChatFiles files = files(link, new AtomicLong());
		assertFalse(files.canAttach(PLAYING), "an app before 1.0.9 doesn't know the action");
		assertEquals(ChatFiles.Ability.NO, files.ability());
		assertFalse(files.canAttach(PLAYING));
		assertEquals(1, link.asked.size(), "never asked again");
		Path shot = dir.resolve("shot.png");
		Files.write(shot, new byte[] {1});
		assertNull(files.send(PLAYING, FRIEND, shot, ""), "nothing is sent");
		assertEquals("unavailable", files.lastError());
		assertEquals(1, link.asked.size());
	}

	@Test
	void aServerWithoutTheRoutesHidesThePaperclip(@TempDir Path dir) throws Exception {
		FakeLink link = new FakeLink();
		link.attachFails = "unavailable";
		AtomicLong clock = new AtomicLong(1000);
		ChatFiles files = files(link, clock);
		assertTrue(files.canAttach(PLAYING));
		Path shot = dir.resolve("shot.png");
		Files.write(shot, new byte[] {1});
		assertNotNull(files.send(PLAYING, FRIEND, shot, ""));
		assertFalse(files.canAttach(PLAYING), "404 from the server: sending hides, no retry");
		List<Upload> uploads = files.uploads(FRIEND);
		assertEquals("failed", uploads.get(0).state());
		assertEquals("Sending files isn't available yet.", ChatFiles.errorText(uploads.get(0).error()));
		assertNull(files.send(PLAYING, FRIEND, shot, ""));
		assertEquals(1, link.asked.stream().filter(a -> a.startsWith("attach")).count(), "never retried on its own");
	}

	@Test
	void anUnavailableUploadInTheAppsListHidesThePaperclip() {
		FakeLink link = new FakeLink();
		ChatFiles files = files(link, new AtomicLong());
		assertTrue(files.canAttach(PLAYING));
		files.noteFriends(new SocialLink.Friends(true, "ready", false, null, List.of(), List.of(), List.of(), false, false, null, null, List.of(),
			List.of(new Upload("1234", FRIEND, "shot.png", 10, 0, "failed", "unavailable", -1))));
		assertFalse(files.canAttach(PLAYING));
	}

	@Test
	void flintClosedIsAskedAgainLaterNotInALoop() {
		FakeLink link = new FakeLink();
		link.cancelUnreachable = true;
		AtomicLong clock = new AtomicLong(1000);
		ChatFiles files = files(link, clock);
		for (int frame = 0; frame < 100; frame++) {
			assertFalse(files.canAttach(PLAYING));
		}
		assertEquals(1, link.asked.size(), "once, not every frame");
		clock.addAndGet(ChatFiles.PROBE_RETRY_MILLIS);
		link.cancelUnreachable = false;
		assertTrue(files.canAttach(PLAYING), "Flint back: asked again after a while");
	}

	@Test
	void noGameLinkMeansNoFiles(@TempDir Path dir) throws Exception {
		ChatFiles files = new ChatFiles(null, Runnable::run, Runnable::run, () -> 0);
		assertFalse(files.canAttach(PLAYING));
		Path shot = dir.resolve("shot.png");
		Files.write(shot, new byte[] {1});
		assertNull(files.send(PLAYING, FRIEND, shot, ""));
		assertEquals("unavailable", files.lastError());
	}

	@Test
	void refusalsShowTheirWordsThenGo(@TempDir Path dir) throws Exception {
		FakeLink link = new FakeLink();
		AtomicLong clock = new AtomicLong(1000);
		ChatFiles files = files(link, clock);
		Path big = dir.resolve("big.png");
		Files.write(big, new byte[(int) ChatFiles.MAX_FILE + 1]);
		assertNull(files.send(PLAYING, FRIEND, big, ""), "too big: refused here, the app never asked");
		assertEquals("too_large", files.lastError());
		assertTrue(link.asked.stream().noneMatch(a -> a.startsWith("attach")));
		link.attachFails = "blocked_type";
		Path shot = dir.resolve("shot.png");
		Files.write(shot, new byte[] {1});
		String id = files.send(PLAYING, FRIEND, shot, "");
		assertNotNull(id);
		assertEquals("blocked_type", files.uploads(FRIEND).get(0).error(), "the app's refusal shows on the upload");
		clock.addAndGet(ChatFiles.FAILED_SHOWN_MILLIS + 1);
		assertEquals(List.of(), files.uploads(FRIEND));
	}

	@Test
	void savingGoesThroughTheApp() {
		FakeLink link = new FakeLink();
		ChatFiles files = files(link, new AtomicLong());
		SocialLink.Attachment a = new SocialLink.Attachment("00000000-0000-4000-8000-000000000001", "build.litematic", "schematic",
			"application/octet-stream", 1234, 0, 0, false);
		files.save(PLAYING, a);
		assertEquals("C:/Users/me/Downloads/build.litematic", files.savedPath(a.id()));
		assertNull(files.saveState(a.id()));
		assertEquals("Schematic", ChatFiles.typeLabel(a));
		assertEquals("1 KB", ChatFiles.size(1234));
		assertEquals("4.8 MB", ChatFiles.size(5_000_000));
		assertEquals("512 B", ChatFiles.size(512));
	}
}
