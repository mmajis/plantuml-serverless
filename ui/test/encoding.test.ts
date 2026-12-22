import { describe, expect, it } from "vitest";
import { decode64, decodeDiagram, diagramKind, encode64, encodeDiagram, errorLine, locateApi } from "../src/encoding";
import fixtures from "./encoding-fixtures.json";

// encoding-fixtures.json holds diagram sources with their encoding by PlantUML's Java encoder
// (javaEncoded) and by this page's encoder (browserEncoded). BrowserEncodingTest on the Java side
// checks that the server decodes browserEncoded. The Java encoder leaves out @startuml/@enduml
// and the server adds them back, so the comparisons below look at the diagram body.
function body(source: string): string {
  return source
    .replace(/\r/g, "")
    .split("\n")
    .filter((line) => !/^@(start|end)uml\b/.test(line.trim()))
    .join("\n")
    .trim();
}

describe("PlantUML text encoding", () => {
  it.each(fixtures)("decodes what the Java encoder produced: $javaEncoded", async ({ source, javaEncoded }) => {
    expect(body(await decodeDiagram(javaEncoded))).toBe(body(source));
  });

  it.each(fixtures)("round trips exactly: $browserEncoded", async ({ source, browserEncoded }) => {
    expect(await decodeDiagram(browserEncoded)).toBe(source);
    expect(await decodeDiagram(await encodeDiagram(source))).toBe(source);
  });

  it("decodes the example from the PlantUML documentation", async () => {
    expect(body(await decodeDiagram("SyfFKj2rKt3CoKnELR1Io4ZDoSa70000"))).toBe("Bob -> Alice : hello");
  });

  it("ignores a file extension and the ~1 prefix, like the server", async () => {
    const encoded = await encodeDiagram("@startuml\nA -> B\n@enduml");
    expect(await decodeDiagram(`${encoded}.png`)).toBe("@startuml\nA -> B\n@enduml");
    expect(await decodeDiagram(`~1${encoded}`)).toBe("@startuml\nA -> B\n@enduml");
  });

  it("decodes the ~h hex form", async () => {
    const hex = [...new TextEncoder().encode("A -> B : ä")].map((b) => b.toString(16).padStart(2, "0")).join("");
    expect(await decodeDiagram(`~h${hex}`)).toBe("A -> B : ä");
  });

  it("uses only URL safe characters", async () => {
    const encoded = await encodeDiagram("@startuml\n" + "Alice -> Bob : ".repeat(200) + "\n@enduml");
    expect(encoded).toMatch(/^[0-9A-Za-z_-]+$/);
  });

  it("encodes and decodes the base64 variant byte for byte", () => {
    for (let length = 0; length < 10; length++) {
      const bytes = Uint8Array.from({ length }, (_, i) => (i * 97 + 13) % 256);
      const decoded = decode64(encode64(bytes));
      expect([...decoded.subarray(0, length)]).toEqual([...bytes]);
      expect(decoded.length - length).toBeLessThan(3);
    }
  });

  it.each(["", "%zz", "abc!", "~hzz", "0000"])("rejects input that is not an encoded diagram: %j", async (input) => {
    await expect(decodeDiagram(input)).rejects.toThrow();
  });
});

describe("locateApi", () => {
  it.each([
    ["/plantuml/", "/plantuml/", null],
    ["/", "/", null],
    ["/plantuml/uml/SyfFKj2rKt3CoKnELR1Io4ZDoSa70000", "/plantuml/", "SyfFKj2rKt3CoKnELR1Io4ZDoSa70000"],
    ["/uml/abc", "/", "abc"],
    ["/docs/diagrams/", "/docs/diagrams/", null],
    ["/plantuml/index.html", "/plantuml/", null],
  ])("%s", (path, base, shared) => {
    expect(locateApi(path)).toEqual({ base, sharedEncoded: shared });
  });
});

describe("errorLine", () => {
  // The server counts errorLocation from the @startuml line (0) and wraps sources that have none.
  it("maps the location relative to @startuml", () => {
    expect(errorLine("@startuml\nBob -> Alice\nfoo bar baz\n@enduml", 2)).toBe(2);
    expect(errorLine("' comment\n\n@startuml\nBob -> Alice\nfoo bar baz\n@enduml", 2)).toBe(4);
  });

  it("maps the location of a source without @startuml", () => {
    expect(errorLine("Bob -> Alice\nfoo bar baz", 2)).toBe(1);
  });

  it("returns null when there is no location", () => {
    expect(errorLine("@startuml\n@enduml", -1)).toBeNull();
    expect(errorLine("@startuml\n@enduml", 10)).toBeNull();
  });
});

describe("diagramKind", () => {
  it.each([
    ["@startuml\nA -> B\n@enduml", "uml"],
    ["A -> B", "uml"],
    ["  @startmindmap\n* a\n@endmindmap", "mindmap"],
    ["' title\n@startJSON\n{}\n@endjson", "json"],
  ])("%j is %s", (source, kind) => {
    expect(diagramKind(source)).toBe(kind);
  });
});
