package com.flintclient.client.control.fx;

import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Render quality's world targets: the one drawn into now and one spare, so an Auto change of scale costs about a normal frame
 * instead of making a target (and its depth) on the frame the picture changes. The spare is either the size Auto is about to
 * change to (made ahead by {@link #prewarm}, on a calm frame seconds before the change) or the size it just left (a step back
 * is then a swap). A target neither drawn into nor asked for in a while is freed ({@link #tidy}). Platform-free (the line
 * makes and frees its own target type); render thread only.
 *
 * @param <T> the line's render target type
 */
public final class TargetPair<T> {
	private final BiFunction<Integer, Integer, T> make;
	private final Consumer<T> free;
	private T current;
	private int cw;
	private int ch;
	private long cUsed;
	private T spare;
	private int sw;
	private int sh;
	private long sUsed;
	private boolean made;
	/** When {@link #prewarm} last made a target (a target made ahead is not replaced by another for {@link #AHEAD_HOLD}). */
	private long aheadAt = Long.MIN_VALUE / 2;
	/** The least time between two targets made ahead: a plan that changes its mind never makes one a frame. */
	static final long AHEAD_HOLD = 5_000_000_000L;

	public TargetPair(BiFunction<Integer, Integer, T> make, Consumer<T> free) {
		this.make = make;
		this.free = free;
	}

	/**
	 * The target to draw into at {@code w} x {@code h}: the current one, the spare swapped in (the previous one kept as the spare),
	 * or a new one when neither is that size.
	 */
	public T use(int w, int h, long now) {
		made = false;
		if (current == null || cw != w || ch != h) {
			if (spare != null && sw == w && sh == h) {
				T t = spare;
				spare = current;
				sw = cw;
				sh = ch;
				current = t;
			} else {
				T fresh = make.apply(w, h);
				made = true;
				if (spare != null) {
					free.accept(spare);
				}
				spare = current;
				sw = cw;
				sh = ch;
				current = fresh;
			}
			cw = w;
			ch = h;
			sUsed = now;
		}
		cUsed = now;
		return current;
	}

	/**
	 * Asks for a target at {@code w} x {@code h} soon: made now as the spare unless the current or the spare already is that size
	 * (which then counts as still wanted). True when it made one.
	 */
	public boolean prewarm(int w, int h, long now) {
		if (current != null && cw == w && ch == h) {
			cUsed = now;
			return false;
		}
		if (spare != null && sw == w && sh == h) {
			sUsed = now;
			return false;
		}
		if (now - aheadAt < AHEAD_HOLD) {
			return false;
		}
		aheadAt = now;
		T fresh = make.apply(w, h);
		if (spare != null) {
			free.accept(spare);
		}
		spare = fresh;
		sw = w;
		sh = h;
		sUsed = now;
		return true;
	}

	/** Frees each target neither drawn into nor asked for in the last {@code keepNanos}. */
	public void tidy(long now, long keepNanos) {
		if (spare != null && now - sUsed > keepNanos) {
			free.accept(spare);
			spare = null;
		}
		if (current != null && now - cUsed > keepNanos) {
			free.accept(current);
			current = null;
		}
	}

	/** Frees both (Render quality off). */
	public void freeAll() {
		if (current != null) {
			free.accept(current);
			current = null;
		}
		if (spare != null) {
			free.accept(spare);
			spare = null;
		}
	}

	/** Whether the last {@link #use} had to make a new target (a change that wasn't ready ahead). */
	public boolean made() {
		return made;
	}

	/** The target drawn into, or null when it was freed. */
	public T current() {
		return current;
	}

	/** How many targets are held now (QA, tests). */
	public int held() {
		return (current != null ? 1 : 0) + (spare != null ? 1 : 0);
	}
}
