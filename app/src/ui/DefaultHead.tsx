/**
 * Minecraft's default heads (the default skins' faces, 8 × 8), for an avatar with no skin to read (signed out, a
 * player whose skin didn't load): never a "?" or a letter (review 12-20, review v4 P1-5). Crisp at any size.
 */
const STEVE = ["HHHHHHHH", "HHHHHHHH", "HSSSSSSH", "SSSSSSSS", "SWESSEWS", "SSSNNSSS", "SSMSSMSS", "SSMMMMSS"];
const ALEX = ["HHHHHHHH", "HHHHHHHH", "HHHSSSSH", "HSSSSSSH", "SWESSEWS", "SSSSSSSS", "SSSMMSSS", "SSSSSSSS"];
const INK: Record<"steve" | "alex", Record<string, string>> = {
  steve: { H: "#2b1e0d", S: "#bd8e72", W: "#ffffff", E: "#4a3d8f", N: "#94603f", M: "#6b3f2e" },
  alex: { H: "#e0883a", S: "#f2c8a0", W: "#ffffff", E: "#3f7d3a", N: "#e0a98a", M: "#c97a66" },
};

/**
 * Which default skin a player without one wears, as Minecraft picked it: Alex when the UUID's Java hashCode is odd.
 * hashCode XORs the UUID's four 32-bit words, so its lowest bit is the XOR of each word's lowest bit.
 */
export function defaultHeadFor(uuid: string): "steve" | "alex" {
  const hex = uuid.replace(/-/g, "");
  if (!/^[0-9a-f]{32}$/i.test(hex)) return "steve";
  let bit = 0;
  for (let w = 0; w < 4; w++) bit ^= parseInt(hex[w * 8 + 7], 16) & 1;
  return bit ? "alex" : "steve";
}

export function DefaultHead({ size, variant = "steve" }: { size: number; variant?: "steve" | "alex" }) {
  const rows = variant === "alex" ? ALEX : STEVE;
  const ink = INK[variant];
  return (
    <svg width={size} height={size} viewBox="0 0 8 8" shapeRendering="crispEdges" aria-hidden="true" focusable="false">
      {rows.flatMap((row, y) => [...row].map((c, x) => <rect key={`${x}-${y}`} x={x} y={y} width={1} height={1} fill={ink[c]} />))}
    </svg>
  );
}
