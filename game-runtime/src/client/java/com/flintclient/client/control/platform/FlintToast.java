package com.flintclient.client.control.platform;

/**
 * One of Flint's own toasts (its notices, hints and Friends cards): Minecraft's toast slide sounds stay off for it, in and out
 * ({@code ToastManagerMixin}, {@code ToastInstanceMixin}). A plain notice is silent; a new Friends card plays Flint's own
 * notify sound ({@code MenuSound.NOTIFY}) instead, once.
 */
public interface FlintToast {
}
