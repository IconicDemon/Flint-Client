import assert from "node:assert/strict";
import { test } from "node:test";
import { defaultSkinModel } from "./defaultSkin.ts";

/** Java's `UUID.hashCode()`, word for word, to check the shortcut against. */
function javaHash(uuid: string): number {
  const hex = uuid.replace(/-/g, "");
  const msb = BigInt.asIntN(64, BigInt(`0x${hex.slice(0, 16)}`));
  const lsb = BigInt.asIntN(64, BigInt(`0x${hex.slice(16)}`));
  const hilo = msb ^ lsb;
  return Number(BigInt.asIntN(32, hilo >> 32n) ^ BigInt.asIntN(32, hilo));
}

test("Steve or Alex is picked from the UUID as Minecraft picks it (odd Java hash: Alex)", () => {
  const uuids = [
    "069a79f444e94726a5befca90e38aaf5",
    "853c80ef-3c37-49fd-aa49-938b674adae6",
    "61699b2e-d327-4a01-9f1e-0ea8c3f06bc6",
    "ffffffffffffffffffffffffffffffff",
    "00000000000000000000000000000001",
    "00000001000000000000000000000000",
  ];
  for (let i = 0; i < 200; i++) uuids.push(Array.from({ length: 32 }, () => "0123456789abcdef"[Math.floor(Math.random() * 16)]).join(""));
  for (const uuid of uuids) assert.equal(defaultSkinModel(uuid), (javaHash(uuid) & 1) === 1 ? "slim" : "classic", uuid);
});

test("a malformed UUID gets Steve", () => {
  assert.equal(defaultSkinModel("not-a-uuid"), "classic");
  assert.equal(defaultSkinModel(""), "classic");
});
