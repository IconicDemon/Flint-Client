// The words on the title bar's jobs chip for a running job. The launcher backend names a job's stage in English
// ("Downloading", "Downloading pack files (2 of 9)", "Checking compatibility"): the chip shows its own word for the
// stages it knows, and in any other language than English the plain "Working" for the rest, so the bar never mixes
// English into another language. The jobs panel keeps the backend's detailed line.

export type StageKey = "home.chip.downloading" | "home.chip.installing" | "home.chip.checking" | "shell.jobs.cancelled" | "shell.jobs.working";

const KNOWN: [RegExp, StageKey][] = [
  [/^Downloading\b/, "home.chip.downloading"],
  [/^(Installing|Adding|Applying|Unpacking)\b/, "home.chip.installing"],
  [/^(Checking|Verifying|Reading|Looking)\b/, "home.chip.checking"],
  [/^Cancelled$/, "shell.jobs.cancelled"],
];

/** The key for a stage the chip has its own word for; null for one it shows as is (English) or as "Working". */
export function stageKey(stage: string): StageKey | null {
  for (const [match, key] of KNOWN) if (match.test(stage)) return key;
  return null;
}

/** The chip's words for a stage: its own word, the stage as the backend wrote it (English only), else "Working". */
export function stageWord(stage: string | null | undefined, locale: string, t: (key: StageKey) => string): string {
  if (!stage) return t("shell.jobs.working");
  const key = stageKey(stage);
  if (key) return t(key);
  return locale === "en" ? stage : t("shell.jobs.working");
}
