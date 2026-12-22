import { describe, expect, it } from "vitest";
import { acceptsStyle, readStyle, withStyle, type DiagramStyle } from "../src/diagram-style";
import { EXAMPLES } from "../src/examples";

const PLAIN = "@startuml\nA -> B\n@enduml\n";

describe("diagram style", () => {
  it.each<[string, DiagramStyle | "custom"]>([
    [PLAIN, "default"],
    ["", "default"],
    ["@startuml\n!theme nitor\nA -> B\n@enduml", "nitor"],
    ["@startuml\nA -> B\n  !theme  nitor-dark  \n@enduml", "nitor-dark"],
    ["!theme nitor\nA -> B", "nitor"],
    ["@startuml\n!theme cyborg\n@enduml", "custom"],
    ["@startuml\n!theme nitor from <somewhere>\n@enduml", "custom"],
    ["@startuml\n!theme nitor\n!theme cyborg\n@enduml", "custom"],
    ["@startuml\n' !theme nitor\nA -> B : !theme nitor\n@enduml", "default"],
    ["@startuml\n/' old\n!theme nitor\n'/\nA -> B\n@enduml", "default"],
    ["@startuml\n/' one line '/\n!theme nitor\n@enduml", "nitor"],
    ["@startuml\nA -> B\n@enduml\n@startuml\n!theme nitor\n@enduml", "default"],
  ])("reads %j as %s", (source, style) => {
    expect(readStyle(source)).toBe(style);
  });

  it.each(EXAMPLES)("adds, switches and removes the style of the $name example", ({ source }) => {
    const nitor = withStyle(source, "nitor");
    expect(nitor.split("\n")[1]).toBe("!theme nitor");
    const dark = withStyle(nitor, "nitor-dark");
    expect(dark).toBe(withStyle(source, "nitor-dark"));
    expect(withStyle(dark, "nitor-dark")).toBe(dark);
    expect(withStyle(dark, "default")).toBe(source);
  });

  it("goes above C4 includes and below the variables of the theme", () => {
    const variables = '@startuml\n!$NITOR_BG = "transparent"\n!include <C4/C4_Container>\n@enduml';
    expect(withStyle(variables, "nitor")).toBe(
      '@startuml\n!$NITOR_BG = "transparent"\n!theme nitor\n!include <C4/C4_Container>\n@enduml',
    );
  });

  it("replaces a theme where it is, and leaves only one", () => {
    expect(withStyle("@startuml\n!$X = 1\n!theme cyborg\nA -> B\n!theme mars\n@enduml", "nitor")).toBe(
      "@startuml\n!$X = 1\n!theme nitor\nA -> B\n@enduml",
    );
  });

  it("handles text without @start, and lines without a line break at the end", () => {
    expect(withStyle("A -> B", "nitor")).toBe("!theme nitor\nA -> B");
    expect(withStyle("@startuml", "nitor")).toBe("@startuml\n!theme nitor");
    expect(withStyle("@startuml\n!theme nitor", "default")).toBe("@startuml");
    expect(withStyle("!theme nitor", "default")).toBe("");
    expect(withStyle("notes first\n@startuml\nA -> B\n@enduml", "nitor")).toBe(
      "notes first\n@startuml\n!theme nitor\nA -> B\n@enduml",
    );
  });

  it("is not offered where a theme does nothing or breaks the diagram", () => {
    expect(acceptsStyle(PLAIN)).toBe(true);
    expect(acceptsStyle("@startjson\n{}\n@endjson")).toBe(true);
    for (const kind of ["creole", "ditaa", "latex", "math"]) {
      expect(acceptsStyle(`@start${kind}\nx\n@end${kind}`)).toBe(false);
    }
    expect(acceptsStyle(" \n")).toBe(false);
  });
});
