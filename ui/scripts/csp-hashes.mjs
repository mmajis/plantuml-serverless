// After `vite build`: record the SHA-256 hashes of the inline <script> and <style> elements of
// dist/index.html in dist/csp-hashes.json. The Lambda (UIHandler, UmlHandler) puts them in the
// Content-Security-Policy header, so the page runs without 'unsafe-inline'.
// Also fails the build on markup that such a policy would block or that loads from elsewhere.
import { createHash } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";

const html = readFileSync("dist/index.html", "utf8");
const hash = (text) => `sha256-${createHash("sha256").update(text, "utf8").digest("base64")}`;
const contents = (tag) => [...html.matchAll(new RegExp(`<${tag}\\b[^>]*>([\\s\\S]*?)</${tag}>`, "gi"))].map((m) => m[1]);

const problems = [];
if (/<script\b[^>]*\bsrc=/i.test(html)) problems.push("external <script src>");
if (/<link\b[^>]*rel=["']?stylesheet/i.test(html)) problems.push("external stylesheet");
if (/\son[a-z]+\s*=/i.test(html.replace(/<script\b[\s\S]*?<\/script>/gi, "").replace(/<style\b[\s\S]*?<\/style>/gi, "")))
  problems.push("inline event handler attribute");
if (/<[a-z][^>]*\sstyle\s*=/i.test(html.replace(/<script\b[\s\S]*?<\/script>/gi, "").replace(/<style\b[\s\S]*?<\/style>/gi, "")))
  problems.push("style attribute");
if (/\b(?:src|href)=["']?https?:/i.test(html.replace(/<a\b[^>]*>/gi, "")))
  problems.push("resource loaded from another origin");
if (problems.length > 0) {
  console.error(`dist/index.html would break the Content-Security-Policy: ${problems.join(", ")}`);
  process.exit(1);
}

const result = { script: contents("script").map(hash), style: contents("style").map(hash) };
if (result.script.length === 0) {
  console.error("dist/index.html has no inline script");
  process.exit(1);
}
writeFileSync("dist/csp-hashes.json", `${JSON.stringify(result, null, 2)}\n`);
console.log(`csp-hashes.json: ${result.script.length} script and ${result.style.length} style hashes`);
