package com.flintclient.client.control.fx;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;

/**
 * The OpenGL names behind Minecraft 26.4's textures and samplers. 26.4 made its OpenGL backend's {@code GlTexture} and
 * {@code GlSampler} package-private (26.3 had them public), so the name is read through a method handle made once: as fast as the
 * direct call after the JIT, and 0 (not OpenGL: Vulkan, or a texture of another kind) where 26.3's {@code instanceof} failed.
 * Render thread.
 */
public final class GlHandles {
	private static final Class<?> GL_TEXTURE = find("com.mojang.renderpearl.backend.opengl.GlTexture");
	private static final Class<?> GL_SAMPLER = find("com.mojang.renderpearl.backend.opengl.GlSampler");
	private static final MethodHandle TEXTURE_ID = handle(GL_TEXTURE, "glId");
	private static final MethodHandle SAMPLER_ID = handle(GL_SAMPLER, "getId");

	private GlHandles() {
	}

	/** Whether {@code texture} is an OpenGL texture. */
	public static boolean isGlTexture(Object texture) {
		return texture != null && GL_TEXTURE != null && GL_TEXTURE.isInstance(texture);
	}

	/** {@code texture}'s OpenGL name, or 0 when it is none (another backend, or null). */
	public static int textureId(Object texture) {
		if (!isGlTexture(texture) || TEXTURE_ID == null) {
			return 0;
		}
		try {
			return (int) TEXTURE_ID.invokeExact(texture);
		} catch (Throwable e) {
			return 0;
		}
	}

	/** {@code sampler}'s OpenGL sampler object, or 0 when it is none (another backend, or null). */
	public static int samplerId(Object sampler) {
		if (sampler == null || GL_SAMPLER == null || SAMPLER_ID == null || !GL_SAMPLER.isInstance(sampler)) {
			return 0;
		}
		try {
			return (int) SAMPLER_ID.invokeExact(sampler);
		} catch (Throwable e) {
			return 0;
		}
	}

	private static Class<?> find(String name) {
		try {
			return Class.forName(name, false, GlHandles.class.getClassLoader());
		} catch (ClassNotFoundException | LinkageError e) {
			return null;
		}
	}

	private static MethodHandle handle(Class<?> owner, String name) {
		if (owner == null) {
			return null;
		}
		try {
			Method m = owner.getMethod(name);
			m.setAccessible(true);
			return MethodHandles.lookup().unreflect(m).asType(MethodType.methodType(int.class, Object.class));
		} catch (ReflectiveOperationException | RuntimeException e) {
			com.flintclient.client.FlintLog.LOGGER.warn("Flint: couldn't read OpenGL names from {}", owner.getName(), e);
			return null;
		}
	}
}
