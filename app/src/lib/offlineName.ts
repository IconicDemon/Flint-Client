/**
 * An offline account's name, checked as Minecraft checks one (3-16 letters, numbers or underscores) and against the
 * accounts Flint already has (one account per name, whatever its kind, as the backend checks). Length is told apart from
 * bad characters, so the message says what to change. Pure, so it is tested.
 */
export const NAME_MAX = 16;
const NAME = /^[A-Za-z0-9_]{3,16}$/;

export type NameProblem = "length" | "chars" | "taken";

export function offlineNameProblem(name: string, existing: readonly string[]): NameProblem | null {
  const trimmed = name.trim();
  if (/[^A-Za-z0-9_]/.test(trimmed)) return "chars";
  if (!NAME.test(trimmed)) return "length";
  const lower = trimmed.toLowerCase();
  return existing.some((n) => n.toLowerCase() === lower) ? "taken" : null;
}
