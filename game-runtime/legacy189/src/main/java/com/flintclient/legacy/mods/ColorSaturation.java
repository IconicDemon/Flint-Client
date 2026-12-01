package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLContext;

/**
 * Color Saturation on Minecraft 1.8.9, as on the newer lines (their {@code ColorGrade}): hue, saturation, brightness, contrast
 * and greyscale over the finished world image (the world, the hand and Minecraft's own post effects), before the HUD is drawn, so
 * menus, the HUD and chat keep their true colours. The same settings, defaults and grading.
 *
 * <p><b>How:</b> at the end of the world frame ({@code mixin/ColorGrade189Mixin}: the profiler's switch to {@code "gui"}), when any
 * setting is away from 0, the frame is copied into a texture of Flint's own ({@code glCopyTexSubImage2D}) and drawn back over
 * itself with one screen-covering quad and Flint's GLSL 1.20 shader ({@code shaders/gl120/color_grade.fsh}). At the neutral
 * settings nothing runs and the texture is released. Nothing is allocated per frame; every GL state it touches is put back
 * (through GlStateManager, so its cache stays true). Needs OpenGL 2.0 shaders; without them, or on any error, the mod switches
 * itself off with one log line. Render thread only.
 */
public final class ColorSaturation extends Module {
	public final Setting.Int hue = integer(VisualMods.ColorSaturation.HUE);
	public final Setting.Int saturation = integer(VisualMods.ColorSaturation.SATURATION);
	public final Setting.Int brightness = integer(VisualMods.ColorSaturation.BRIGHTNESS);
	public final Setting.Int contrast = integer(VisualMods.ColorSaturation.CONTRAST);
	public final Setting.Bool grayscale = bool(VisualMods.ColorSaturation.GRAYSCALE);

	private boolean programTried;
	private int program;
	private int uIn, uHue, uSaturation, uBrightness, uContrast, uGrayscale;
	private int copy = -1;
	private int copyW;
	private int copyH;
	private static final IntBuffer BINDING = BufferUtils.createIntBuffer(16);
	/** Frames graded (QA). */
	public long frames;

	public ColorSaturation() {
		super(VisualMods.ColorSaturation.ID, "colorsaturation");
	}

	/** Whether the settings change anything: all at 0 and not grey is the image as it is (and costs nothing). */
	public static boolean neutral(int hue, int saturation, int brightness, int contrast, boolean grey) {
		return hue == 0 && saturation == 0 && brightness == 0 && contrast == 0 && !grey;
	}

	/** A setting of -100..100 as the shader's -1..1. */
	static float amount(int percent) {
		return Math.max(-1, Math.min(1, percent / 100F));
	}

	@Override
	protected void onDisable() {
		release();
	}

	/** From the end of the world frame, before the HUD: the grading pass, or nothing. */
	public void afterWorld() {
		Minecraft mc = Minecraft.getInstance();
		if (!enabled() || mc.world == null || neutral(hue.value(), saturation.value(), brightness.value(), contrast.value(), grayscale.on())) {
			if (copy > 0) {
				release();
			}
			return;
		}
		int w = mc.width;
		int h = mc.height;
		if (w <= 0 || h <= 0 || !program()) {
			return;
		}
		boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
		boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
		boolean alpha = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
		boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
		boolean fog = GL11.glIsEnabled(GL11.GL_FOG);
		boolean lighting = GL11.glIsEnabled(GL11.GL_LIGHTING);
		// Make GlStateManager's idea of the active unit true whatever came before (the second call always reaches OpenGL).
		GlStateManager.activeTexture(GLX.GL_TEXTURE0 + 1);
		GlStateManager.activeTexture(GLX.GL_TEXTURE0);
		BINDING.clear();
		GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D, BINDING);
		int kept = BINDING.get(0);
		boolean texture2d = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
		try {
			GlStateManager.disableDepthTest();
			GlStateManager.depthMask(false);
			GlStateManager.disableBlend();
			GlStateManager.disableAlphaTest();
			GlStateManager.disableCull();
			GlStateManager.disableFog();
			GlStateManager.disableLighting();
			GlStateManager.enableTexture();
			GlStateManager.colorMask(true, true, true, true);
			GlStateManager.viewport(0, 0, w, h);
			ensureCopy(w, h);
			GlStateManager.bindTexture(copy);
			// The frame as drawn (Minecraft's framebuffer is bound for reading here), into Flint's texture.
			GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
			GLX.useProgram(program);
			GL20.glUniform1i(uIn, 0);
			GL20.glUniform1f(uHue, (float) Math.toRadians(Math.max(-180, Math.min(180, hue.value()))));
			GL20.glUniform1f(uSaturation, amount(saturation.value()));
			GL20.glUniform1f(uBrightness, amount(brightness.value()));
			GL20.glUniform1f(uContrast, amount(contrast.value()));
			GL20.glUniform1f(uGrayscale, grayscale.on() ? 1 : 0);
			GL11.glBegin(GL11.GL_QUADS);
			GL11.glVertex2f(-1, -1);
			GL11.glVertex2f(1, -1);
			GL11.glVertex2f(1, 1);
			GL11.glVertex2f(-1, 1);
			GL11.glEnd();
			frames++;
		} finally {
			GLX.useProgram(0);
			GlStateManager.bindTexture(kept);
			if (!texture2d) {
				GlStateManager.disableTexture();
			}
			GlStateManager.depthMask(true);
			if (depth) {
				GlStateManager.enableDepthTest();
			}
			if (blend) {
				GlStateManager.enableBlend();
			}
			if (alpha) {
				GlStateManager.enableAlphaTest();
			}
			if (cull) {
				GlStateManager.enableCull();
			}
			if (fog) {
				GlStateManager.enableFog();
			}
			if (lighting) {
				GlStateManager.enableLighting();
			}
		}
	}

	private void ensureCopy(int w, int h) {
		if (copy > 0 && copyW == w && copyH == h) {
			return;
		}
		if (copy <= 0) {
			copy = GlStateManager.genTextures();
		}
		GlStateManager.bindTexture(copy);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (IntBuffer) null);
		copyW = w;
		copyH = h;
	}

	/** Compiles the program once; a driver without OpenGL 2.0 shaders can't run the pass. */
	private boolean program() {
		if (programTried) {
			return program > 0;
		}
		programTried = true;
		ContextCapabilities caps = GLContext.getCapabilities();
		if (!caps.OpenGL20) {
			throw new IllegalStateException("color saturation needs OpenGL 2.0 shaders");
		}
		int vertex = shader(GL20.GL_VERTEX_SHADER, "nmb_screen.vsh");
		int fragment;
		try {
			fragment = shader(GL20.GL_FRAGMENT_SHADER, "color_grade.fsh");
		} catch (RuntimeException e) {
			GL20.glDeleteShader(vertex);
			throw e;
		}
		int p = GL20.glCreateProgram();
		GL20.glAttachShader(p, vertex);
		GL20.glAttachShader(p, fragment);
		GL20.glLinkProgram(p);
		GL20.glDeleteShader(vertex);
		GL20.glDeleteShader(fragment);
		if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
			String log = GL20.glGetProgramInfoLog(p, 4096);
			GL20.glDeleteProgram(p);
			throw new IllegalStateException("couldn't link color_grade.fsh: " + log);
		}
		uIn = GL20.glGetUniformLocation(p, "InSampler");
		uHue = GL20.glGetUniformLocation(p, "Hue");
		uSaturation = GL20.glGetUniformLocation(p, "Saturation");
		uBrightness = GL20.glGetUniformLocation(p, "Brightness");
		uContrast = GL20.glGetUniformLocation(p, "Contrast");
		uGrayscale = GL20.glGetUniformLocation(p, "Grayscale");
		program = p;
		return true;
	}

	private static int shader(int type, String file) {
		int shader = GL20.glCreateShader(type);
		GL20.glShaderSource(shader, source(file));
		GL20.glCompileShader(shader);
		if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
			String log = GL20.glGetShaderInfoLog(shader, 4096);
			GL20.glDeleteShader(shader);
			throw new IllegalStateException("couldn't compile " + file + ": " + log);
		}
		return shader;
	}

	private static String source(String file) {
		String path = "assets/flintclient/shaders/gl120/" + file;
		try (InputStream in = ColorSaturation.class.getClassLoader().getResourceAsStream(path)) {
			if (in == null) {
				throw new IllegalStateException("missing " + path);
			}
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buffer = new byte[4096];
			for (int n; (n = in.read(buffer)) > 0;) {
				out.write(buffer, 0, n);
			}
			return new String(out.toByteArray(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new IllegalStateException("couldn't read " + path, e);
		}
	}

	/** Frees the copy texture (the grading turned neutral or off). The program is kept for the next time. */
	private void release() {
		if (copy > 0) {
			GlStateManager.deleteTextures(copy);
		}
		copy = -1;
		copyW = 0;
		copyH = 0;
	}
}
