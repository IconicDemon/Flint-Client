import { useEffect, useState, type CSSProperties } from "react";
import { useT, type MessageKey } from "../lib/i18n";
import { FONTS, lookAtStart, THEMES, type EffectsLevel, type FontId, type ThemeId } from "../lib/settings";
import { fontFace } from "../lib/look";
import { Icon } from "./Icon";
import { PixelText } from "./PixelText";

/*
 * Theme, font and effects text in the interface language. lib/settings.tsx keeps the English originals. The stored theme ids
 * (ember, moss, bloodstone, dusk, aurora) are older names kept so saved settings still work; what the player reads is the
 * name below: Orange, Ice Cream, Mint, Cherry, Raspberry, Passion Fruit, Blueberry (the game names them the same).
 */
export const THEME_NOTES: Record<ThemeId, MessageKey> = {
  ember: "appearance.themes.ember.note",
  icecream: "appearance.themes.icecream.note",
  moss: "appearance.themes.moss.note",
  bloodstone: "appearance.themes.bloodstone.note",
  raspberry: "appearance.themes.raspberry.note",
  dusk: "appearance.themes.dusk.note",
  aurora: "appearance.themes.aurora.note",
};

/** Each theme's name: a word, translated. */
export const THEME_NAMES: Record<ThemeId, MessageKey> = {
  ember: "appearance.themes.ember.name",
  icecream: "appearance.themes.icecream.name",
  moss: "appearance.themes.moss.name",
  bloodstone: "appearance.themes.bloodstone.name",
  raspberry: "appearance.themes.raspberry.name",
  dusk: "appearance.themes.dusk.name",
  aurora: "appearance.themes.aurora.name",
};

export const FONT_TEXT: Record<FontId, { name: MessageKey; note: MessageKey }> = {
  default: { name: "appearance.fonts.default.name", note: "appearance.fonts.default.note" },
  minecraft: { name: "appearance.fonts.minecraft.name", note: "appearance.fonts.minecraft.note" },
  grotesk: { name: "appearance.fonts.grotesk.name", note: "appearance.fonts.grotesk.note" },
};

/** The third font as the Old UI Font part shows it (Settings → Appearance → Flint look): Sora, 1.0.8's, in Space Grotesk's place. */
const SORA_TEXT: { name: MessageKey; note: MessageKey } = { name: "appearance.fonts.sora.name", note: "appearance.fonts.sora.note" };

export const EFFECT_TEXT: Record<EffectsLevel, { name: MessageKey; note: MessageKey }> = {
  full: { name: "appearance.effects.full.name", note: "appearance.effects.full.note" },
  balanced: { name: "appearance.effects.balanced.name", note: "appearance.effects.balanced.note" },
  minimal: { name: "appearance.effects.minimal.name", note: "appearance.effects.minimal.note" },
};

const Check = ({ active }: { active: boolean }) =>
  active ? (
    <span className="pick-check" aria-hidden>
      <Icon name="check" size={10} />
    </span>
  ) : null;

/** Each card is a miniature of Flint itself (rail, title, chips, Play) in that theme's own palette. */
export function ThemePicker({ value, onChange }: { value: ThemeId; onChange: (v: ThemeId) => void }) {
  const t = useT();
  return (
    <div className="pick-themes">
      <div className="pick-grid themes" role="radiogroup" aria-label={t("ui.appearance.themes")}>
        {THEMES.map((theme) => (
          <button key={theme.id} type="button" role="radio" aria-checked={value === theme.id} className={`pick-card ${value === theme.id ? "is-active" : ""}`} onClick={() => onChange(theme.id)}>
            <span className="theme-preview" data-theme={theme.id} aria-hidden>
              <span className="tp-rail">
                <i />
                <i />
                <i />
              </span>
              <span className="tp-scene">
                <span className="tp-title" />
                <span className="tp-chips">
                  <i />
                  <i />
                </span>
                <span className="tp-play" />
              </span>
            </span>
            <span className="pick-meta">
              <strong>{t(THEME_NAMES[theme.id])}</strong>
              <span className="pick-note">{t(THEME_NOTES[theme.id])}</span>
            </span>
            <Check active={value === theme.id} />
          </button>
        ))}
      </div>
    </div>
  );
}

/**
 * Each card sets one short line in that option's own font, at one size, so the faces compare letter for letter. With the Old
 * UI Font part (as Flint started), the third card is Sora, in its own letters: the face that choice gives the app and game.
 */
export function FontPicker({ value, onChange }: { value: FontId; onChange: (v: FontId) => void }) {
  const t = useT();
  const look = lookAtStart();
  const dpr = useDevicePixelRatio();
  return (
    // The device pixels per CSS pixel (display scale times the window's zoom): the pixel font's sizes are worked out from
    // it, so each of its square dots is a whole number of screen pixels.
    <div className="pick-grid fonts" role="radiogroup" aria-label={t("ui.appearance.fonts")} style={{ "--dpr": dpr } as CSSProperties}>
      {FONTS.map((f) => (
        <button key={f.id} type="button" role="radio" aria-checked={value === f.id} className={`pick-card font-card ${value === f.id ? "is-active" : ""}`} data-font-preview={fontFace(f.id, look)} onClick={() => onChange(f.id)}>
          <span className="font-specimen" aria-hidden>
            {f.id === "minecraft" ? (
              // The pixel font drawn dot for dot (3 screen pixels a dot), so it has hard edges at every zoom.
              <PixelText className="font-sample" text={t("ui.appearance.fontSpecimen")} scale={3} lineDots={10} />
            ) : (
              <span className="font-sample">{t("ui.appearance.fontSpecimen")}</span>
            )}
          </span>
          <span className="pick-meta">
            <strong>{t(fontText(f.id, look.font === "old").name)}</strong>
            <span className="pick-note">{t(fontText(f.id, look.font === "old").note)}</span>
          </span>
          <Check active={value === f.id} />
        </button>
      ))}
    </div>
  );
}

const fontText = (id: FontId, oldFont: boolean) => (id === "grotesk" && oldFont ? SORA_TEXT : FONT_TEXT[id]);

/** window.devicePixelRatio, kept current when the window's zoom or display scale changes. */
function useDevicePixelRatio(): number {
  const [dpr, setDpr] = useState(() => window.devicePixelRatio || 1);
  useEffect(() => {
    const query = matchMedia(`(resolution: ${dpr}dppx)`);
    const changed = () => setDpr(window.devicePixelRatio || 1);
    query.addEventListener("change", changed);
    return () => query.removeEventListener("change", changed);
  }, [dpr]);
  return dpr;
}

