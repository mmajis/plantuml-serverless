// PlantUML text encoding: UTF-8, raw deflate, then base64 with PlantUML's own alphabet.
// https://plantuml.com/text-encoding
// Uses the browser's CompressionStream, so no deflate code ships with the page.

const ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-_";
const DECODE_TABLE = new Map([...ALPHABET].map((char, index) => [char, index]));

/** The server rejects longer encoded diagrams with 400 (PlantUmlUtil.MAX_ENCODED_LENGTH). */
export const MAX_ENCODED_LENGTH = 16 * 1024;

async function transform(data: Uint8Array, stream: CompressionStream | DecompressionStream): Promise<Uint8Array> {
  const output = new Blob([data as Uint8Array<ArrayBuffer>]).stream().pipeThrough(stream);
  return new Uint8Array(await new Response(output).arrayBuffer());
}

/**
 * Same layout as PlantUML's own encoder: every 3 bytes become 4 characters, and the last group
 * is padded with zero bits. Every PlantUML server accepts this form.
 */
export function encode64(bytes: Uint8Array): string {
  let result = "";
  for (let i = 0; i < bytes.length; i += 3) {
    const b1 = bytes[i] ?? 0;
    const b2 = bytes[i + 1] ?? 0;
    const b3 = bytes[i + 2] ?? 0;
    result += ALPHABET[b1 >> 2];
    result += ALPHABET[((b1 & 0x3) << 4) | (b2 >> 4)];
    result += ALPHABET[((b2 & 0xf) << 2) | (b3 >> 6)];
    result += ALPHABET[b3 & 0x3f];
  }
  return result;
}

export function decode64(text: string): Uint8Array {
  const bytes: number[] = [];
  for (let i = 0; i < text.length; i += 4) {
    const c = [0, 1, 2, 3].map((offset) => {
      const char = text[i + offset];
      if (char === undefined) return undefined;
      const value = DECODE_TABLE.get(char);
      if (value === undefined) throw new SyntaxError(`Not a PlantUML encoding character: ${char}`);
      return value;
    });
    const [c1 = 0, c2 = 0, c3, c4] = c;
    bytes.push((c1 << 2) | (c2 >> 4));
    if (c3 !== undefined) bytes.push(((c2 & 0xf) << 4) | (c3 >> 2));
    if (c4 !== undefined) bytes.push(((c3! & 0x3) << 6) | c4);
  }
  return new Uint8Array(bytes);
}

export async function encodeDiagram(source: string): Promise<string> {
  const compressed = await transform(new TextEncoder().encode(source), new CompressionStream("deflate-raw"));
  return encode64(compressed);
}

/**
 * Raw inflate that tolerates zero padding after the end of the deflate stream. Encoders pad the
 * last base64 group (and some leave whole zero groups), and DecompressionStream rejects trailing
 * bytes, so retry with the trailing zero bytes removed one at a time.
 */
async function inflateRaw(bytes: Uint8Array): Promise<Uint8Array> {
  let trailingZeros = 0;
  while (trailingZeros < bytes.length && bytes[bytes.length - 1 - trailingZeros] === 0) trailingZeros++;
  let lastError: unknown;
  for (let drop = 0; drop <= Math.min(trailingZeros, 8); drop++) {
    try {
      return await transform(bytes.subarray(0, bytes.length - drop), new DecompressionStream("deflate-raw"));
    } catch (error) {
      lastError = error;
    }
  }
  throw lastError;
}

/**
 * Decodes what the server's /{format}/{encoded} routes accept: PlantUML's deflate encoding,
 * optionally with the "~1" prefix, or "~h" followed by hex encoded UTF-8. A file extension at the
 * end (".png") is ignored, as the server does.
 */
export async function decodeDiagram(encoded: string): Promise<string> {
  let text = encoded.trim();
  const period = text.indexOf(".");
  if (text.length > 10 && period > text.length - 10) text = text.substring(0, period);

  if (text.startsWith("~h")) {
    const hex = text.substring(2);
    if (!/^(?:[0-9a-fA-F]{2})*$/.test(hex)) throw new SyntaxError("Invalid hex encoding");
    const bytes = Uint8Array.from(hex.match(/../g) ?? [], (pair) => parseInt(pair, 16));
    return new TextDecoder("utf-8", { fatal: true }).decode(bytes);
  }
  if (text.startsWith("~1")) text = text.substring(2);
  const inflated = await inflateRaw(decode64(text));
  return new TextDecoder("utf-8", { fatal: true }).decode(inflated);
}

/**
 * Where the API routes are, relative to the page. The page is served at the stage root ("/plantuml/")
 * and at "/plantuml/uml/{encoded}", which shows a shared diagram. Works with or without a stage
 * prefix (custom domains).
 */
export function locateApi(pathname: string): { base: string; sharedEncoded: string | null } {
  const shared = /^(.*\/)uml\/([^/]+)$/.exec(pathname);
  if (shared) {
    return { base: shared[1]!, sharedEncoded: decodeURIComponent(shared[2]!) };
  }
  return { base: pathname.replace(/[^/]*$/, ""), sharedEncoded: null };
}

/** Line of a syntax error in the editor (0-based), from the server's errorLocation. */
export function errorLine(source: string, errorLocation: number): number | null {
  if (errorLocation < 0) return null;
  // errorLocation counts lines from the @startuml line. A source without one is wrapped in
  // @startuml/@enduml by the server, so line 1 of the wrapped text is the editor's first line.
  const lines = source.split("\n");
  const start = lines.findIndex((line) => /^\s*@start/i.test(line));
  const line = start + errorLocation;
  return line >= 0 && line < lines.length ? line : null;
}

/** The kind of diagram from its @start line ("uml", "mindmap", ...), "uml" when there is none. */
export function diagramKind(source: string): string {
  const match = /^\s*@start(\w+)/im.exec(source);
  return match ? match[1]!.toLowerCase() : "uml";
}
