// The diagram style picker works on the diagram's own text: a style is a "!theme" line, so it
// travels with links and copied source, and the picker always shows what the text says.

import { diagramKind } from "./encoding";

/** The styles the picker offers, with the theme name each one puts in the diagram. */
const THEMES = { default: null, nitor: "nitor", "nitor-dark": "nitor-dark" } as const;

export type DiagramStyle = keyof typeof THEMES;

export interface TextChange {
  from: number;
  to: number;
  insert: string;
}

interface Line {
  text: string;
  from: number;
  /** End of the text, before the line break. */
  to: number;
}

// Formulas ignore themes, and PlantUML would draw the theme's own lines as text in the others.
const KINDS_WITHOUT_STYLE = new Set(["creole", "ditaa", "latex", "math"]);

const THEME_LINE = /^\s*!theme\b\s*(.*?)\s*$/;

/** The lines of the first diagram, without block comments. The first one is its @start line, if it has one. */
function diagramLines(source: string): Line[] {
  const lines: Line[] = [];
  let from = 0;
  let comment = false;
  for (const text of source.split("\n")) {
    const line = { text, from, to: from + text.length };
    from = line.to + 1;
    if (comment) {
      comment = !text.includes("'/");
    } else if (/^\s*\/'/.test(text)) {
      comment = !text.includes("'/", text.indexOf("/'") + 2);
    } else if (/^\s*@start\w/i.test(text)) {
      if (lines.some((earlier) => isStart(earlier))) break;
      lines.length = 0;
      lines.push(line);
    } else if (/^\s*@end\w/i.test(text)) {
      break;
    } else {
      lines.push(line);
    }
  }
  return lines;
}

function isStart(line: Line | undefined): boolean {
  return line !== undefined && /^\s*@start\w/i.test(line.text);
}

export function acceptsStyle(source: string): boolean {
  return source.trim() !== "" && !KINDS_WITHOUT_STYLE.has(diagramKind(source));
}

/** "custom" stands for any theme the picker doesn't offer. */
export function readStyle(source: string): DiagramStyle | "custom" {
  const themes = diagramLines(source).flatMap((line) => THEME_LINE.exec(line.text)?.[1] ?? []);
  if (themes.length === 0) return "default";
  if (themes.length > 1) return "custom";
  const known = (Object.keys(THEMES) as DiagramStyle[]).find((style) => THEMES[style] === themes[0]);
  return known ?? "custom";
}

/** The changes, in document order, that give the diagram this style. */
export function styleChanges(source: string, style: DiagramStyle): TextChange[] {
  const theme = THEMES[style];
  const lines = diagramLines(source);
  const [first, ...others] = lines.filter((line) => THEME_LINE.test(line.text));

  const remove = (line: Line): TextChange =>
    line.to < source.length
      ? { from: line.from, to: line.to + 1, insert: "" }
      : { from: Math.max(0, line.from - 1), to: line.to, insert: "" };

  if (first) {
    // Replaced where it is: variables for the theme may be set above it.
    const change = theme ? { from: first.from, to: first.to, insert: `!theme ${theme}` } : remove(first);
    return [change, ...others.map(remove)];
  }
  if (!theme) return [];
  if (!isStart(lines[0])) return [{ from: 0, to: 0, insert: `!theme ${theme}\n` }];

  // At the top, because C4 only takes the theme's colours if they are set before its !include.
  // Only the theme's own variables have to come first.
  let above = 0;
  while (/^\s*!\$NITOR_/.test(lines[above + 1]?.text ?? "")) above++;
  const at = lines[above]!.to;
  return [{ from: at, to: at, insert: `\n!theme ${theme}` }];
}

export function withStyle(source: string, style: DiagramStyle): string {
  return styleChanges(source, style).reduceRight(
    (text, change) => text.slice(0, change.from) + change.insert + text.slice(change.to),
    source,
  );
}
