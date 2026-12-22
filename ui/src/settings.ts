// Settings and the draft, kept in this browser's localStorage. Storage can be unavailable
// (private browsing, blocked cookies), so every access is allowed to fail.

import { FORMATS, type Format } from "./api";

export type ThemeSetting = "system" | "light" | "dark";
export type Keybinding = "default" | "vim" | "emacs";

// "uml" and "mode" are the keys the previous UI used, so existing drafts and keybinding choices carry over.
const KEYS = {
  draft: "uml",
  keybinding: "mode",
  format: "plantuml-serverless.format",
  theme: "plantuml-serverless.theme",
  autoRender: "plantuml-serverless.autoRender",
  split: "plantuml-serverless.split",
} as const;

function read(key: string): string | null {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}

function write(key: string, value: string): void {
  try {
    localStorage.setItem(key, value);
  } catch {
    // storage full or unavailable: the setting just isn't remembered
  }
}

export const settings = {
  draft: (): string | null => read(KEYS.draft),
  saveDraft: (source: string): void => write(KEYS.draft, source),

  format: (): Format => {
    const value = read(KEYS.format);
    return FORMATS.includes(value as Format) ? (value as Format) : "svg";
  },
  saveFormat: (format: Format): void => write(KEYS.format, format),

  theme: (): ThemeSetting => {
    const value = read(KEYS.theme);
    return value === "light" || value === "dark" ? value : "system";
  },
  saveTheme: (theme: ThemeSetting): void => write(KEYS.theme, theme),

  keybinding: (): Keybinding => {
    const value = read(KEYS.keybinding) ?? "";
    // The previous UI stored Ace keyboard handler names, such as "ace/keyboard/vim".
    if (value.endsWith("vim")) return "vim";
    if (value.endsWith("emacs")) return "emacs";
    return "default";
  },
  saveKeybinding: (keybinding: Keybinding): void => write(KEYS.keybinding, keybinding),

  autoRender: (): boolean => read(KEYS.autoRender) !== "false",
  saveAutoRender: (on: boolean): void => write(KEYS.autoRender, String(on)),

  split: (): number => {
    const value = Number(read(KEYS.split));
    return Number.isFinite(value) && value >= 0.2 && value <= 0.8 ? value : 0.45;
  },
  saveSplit: (fraction: number): void => write(KEYS.split, fraction.toFixed(3)),
};
