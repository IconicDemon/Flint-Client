package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.platform.Clock;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Node;

/**
 * A loading placeholder in the shape of what is coming (a card, a line of text, an avatar): a calm breath of the surface's
 * brightness, 1.2 s a cycle. The one looping motion the kit allows, and only while something really loads; still under reduced
 * motion.
 */
public class DsSkeleton extends Node {
	private float radius = -1;

	public DsSkeleton(float w, float h) {
		this.w = w;
		this.h = h;
	}

	/** The corner radius (default: the control radius; {@link Ds#PILL} for avatars and text lines). */
	public DsSkeleton radius(float units) {
		this.radius = units;
		return this;
	}

	@Override
	public float prefWidth() {
		return w;
	}

	@Override
	public float prefHeight(float width) {
		return h;
	}

	/** Paints a skeleton block anywhere (cards that draw their own loading state). */
	public static void paintBlock(Canvas c, float x, float y, float w, float h, float radius) {
		// Direction A: raised blocks breathing in opacity 0.6 <-> 1 over 1.2 s; still (0.8) under reduced motion.
		float t = DsMotion.reduced() ? 0.25F : (Clock.millis() % 1200L) / 1200.0F;
		float breath = 0.5F - 0.5F * (float) Math.cos(t * Math.PI * 2);
		int fill = DsTheme.alpha(DsTheme.SURFACE_3, 0.6F + 0.4F * breath);
		DsPaint.surface(c, x, y, w, h, radius, fill, 0);
	}

	@Override
	protected void paint(Canvas c) {
		paintBlock(c, x, y, w, h, radius < 0 ? Ds.rControl() : radius);
	}
}
