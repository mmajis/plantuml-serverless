// After `vite build`: record the SHA-256 hashes of the inline <script> and <style> elements of
// dist/index.html in dist/csp-hashes.json. The Lambda (UIHandler, UmlHandler) puts them in the
// Content-Security-Policy header, so the page runs without 'unsafe-inline'.
// Also fails the build on markup that such a policy would block or that loads from elsewhere.
// The page is read with a spec-compliant HTML parser, so it sees the same elements a browser does.
import { createHash } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";
import { parse } from "parse5";

const document = parse(readFileSync("dist/index.html", "utf8"));

const elements = [];
const collect = (node) => {
  if (node.tagName) elements.push(node);
  for (const child of node.childNodes ?? []) collect(child);
  for (const child of node.content?.childNodes ?? []) collect(child); // <template>
};
collect(document);

const attribute = (element, name) => element.attrs.find((attr) => attr.name === name)?.value;
const text = (element) => element.childNodes.map((child) => child.value ?? "").join("");
const hash = (content) => `sha256-${createHash("sha256").update(content, "utf8").digest("base64")}`;

const problems = new Set();
for (const element of elements) {
  const name = element.tagName;
  if (name === "script" && attribute(element, "src") !== undefined) problems.add("external <script src>");
  if (name === "link" && /\bstylesheet\b/i.test(attribute(element, "rel") ?? "")) problems.add("external stylesheet");
  for (const attr of element.attrs) {
    if (attr.name.startsWith("on")) problems.add(`inline event handler (${attr.name} on <${name}>)`);
    if (attr.name === "style") problems.add(`style attribute (on <${name}>)`);
    // Links to other sites are fine; anything the page would load from them is not.
    if (name !== "a" && (attr.name === "src" || attr.name === "href") && /^\s*(?:https?:)?\/\//i.test(attr.value))
      problems.add(`resource from another origin (${attr.name} on <${name}>)`);
  }
}
if (problems.size > 0) {
  console.error(`dist/index.html would break the Content-Security-Policy: ${[...problems].join(", ")}`);
  process.exit(1);
}

const result = {
  script: elements.filter((element) => element.tagName === "script").map((element) => hash(text(element))),
  style: elements.filter((element) => element.tagName === "style").map((element) => hash(text(element))),
};
if (result.script.length === 0) {
  console.error("dist/index.html has no inline script");
  process.exit(1);
}
writeFileSync("dist/csp-hashes.json", `${JSON.stringify(result, null, 2)}\n`);
console.log(`csp-hashes.json: ${result.script.length} script and ${result.style.length} style hashes`);
