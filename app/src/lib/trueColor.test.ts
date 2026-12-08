// Run with `npm test`. The 3D preview's colour rule: every texture reaches the screen exactly as painted.
import assert from "node:assert/strict";
import { test } from "node:test";
import { LinearSRGBColorSpace, NoColorSpace, SRGBColorSpace } from "three";
import type { SkinViewer } from "skinview3d";
import { modelTexture } from "./bedrockModel.ts";
import { applyTrueColor } from "./trueColor.ts";

function fakeViewer() {
  const light = () => ({ intensity: 0, decay: 2, position: { set() {} } });
  return {
    renderer: { debug: { checkShaderErrors: true }, outputColorSpace: SRGBColorSpace },
    globalLight: light(),
    cameraLight: light(),
    fxaaPass: { enabled: true },
  };
}

test("the preview writes colours to the screen without encoding them", () => {
  (globalThis as { window?: unknown }).window ??= { devicePixelRatio: 1 };
  const viewer = fakeViewer();
  applyTrueColor(viewer as unknown as SkinViewer);
  assert.equal(viewer.renderer.outputColorSpace, LinearSRGBColorSpace);
});

test("3D model textures are not decoded as sRGB (they drew darker and more saturated: grey 128 as 55)", () => {
  // With no output encoding, a texture tagged sRGB is decoded to linear by the GPU and never encoded back. Skins and capes
  // (skinview3d, lib/capeTexture.ts) are untagged; models must match them.
  const image = { width: 16, height: 48 } as HTMLImageElement;
  for (const frames of [1, 3]) {
    const texture = modelTexture(image, frames);
    assert.notEqual(texture.colorSpace, SRGBColorSpace);
    assert.equal(texture.colorSpace, NoColorSpace);
  }
});
