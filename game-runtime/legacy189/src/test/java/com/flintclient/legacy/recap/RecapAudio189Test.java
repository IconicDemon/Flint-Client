package com.flintclient.legacy.recap;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.flintclient.client.control.feature.clips.AudioCapture;
import org.junit.jupiter.api.Test;

/**
 * Recap's game sound on 1.8.9's JNA (3.4, Minecraft's own): the shared WASAPI process loopback ({@code WasapiLoopback}) links and
 * activates with it. On Windows the capture of this test process opens (silent: nothing plays) and closes; elsewhere it says why.
 * What would break on 1.8.9 alone is JNA (a class or method 3.4 doesn't have), so that is what fails the build; a Windows audio
 * service that refuses (a build machine without one) is only reported.
 */
class RecapAudio189Test {
	@Test
	void runsOnMinecraftsJna() throws ClassNotFoundException {
		// The class path really is 1.8.9's JNA 3.4, where CallbackReference is package-private (public from JNA 4).
		assertFalse(java.lang.reflect.Modifier.isPublic(Class.forName("com.sun.jna.CallbackReference").getModifiers()));
	}

	@Test
	void processLoopbackOpensOnJna34() {
		assumeTrue(System.getProperty("os.name", "").startsWith("Windows"));
		AudioCapture capture = AudioCapture.forThisProcess(pcm -> {
		});
		String problem = AudioCapture.problem();
		if (capture != null) {
			capture.close();
			return;
		}
		// Windows may refuse (no audio service); JNA must not.
		assertFalse(problem.contains("NoSuchMethod") || problem.contains("NoClassDef") || problem.contains("IllegalAccess")
			|| problem.contains("UnsatisfiedLink") || problem.contains("callback"), problem);
		System.out.println("Recap audio on JNA 3.4: Windows refused: " + problem);
	}
}
