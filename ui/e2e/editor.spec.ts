import { expect, test, type Page } from "@playwright/test";
import { EXAMPLES } from "../src/examples";

// Every test fails if the page breaks its Content-Security-Policy or throws.
test.beforeEach(async ({ page }) => {
  await page.addInitScript(() => {
    const w = window as unknown as { __problems: string[]; __copied?: string };
    w.__problems = [];
    document.addEventListener("securitypolicyviolation", (event) =>
      w.__problems.push(`CSP ${event.violatedDirective} ${event.blockedURI} ${event.sample} ${event.sourceFile}:${event.lineNumber}:${event.columnNumber} ${(event.target as Element)?.outerHTML?.slice(0, 160)}`),
    );
    window.addEventListener("error", (event) => w.__problems.push(`error ${event.message}`));
    // Remember what the page copies; reading the clipboard back is unreliable in headless browsers.
    const write = navigator.clipboard.writeText.bind(navigator.clipboard);
    navigator.clipboard.writeText = (text: string) => {
      w.__copied = text;
      return write(text).catch(() => undefined);
    };
  });
});

test.afterEach(async ({ page }) => {
  const problems = await page.evaluate(() => (window as unknown as { __problems: string[] }).__problems);
  expect(problems).toEqual([]);
});

const status = (page: Page) => page.locator("#status-text");
const editor = (page: Page) => page.locator(".cm-content");

async function expectRendered(page: Page): Promise<void> {
  await expect(page.locator("#status-dot")).toHaveAttribute("data-kind", "ok", { timeout: 15_000 });
}

async function setSource(page: Page, source: string): Promise<void> {
  await editor(page).click();
  await page.keyboard.press("ControlOrMeta+a");
  await page.keyboard.insertText(source);
  await page.keyboard.press("Escape");
}

async function copied(page: Page, item: string): Promise<string> {
  await page.evaluate(() => delete (window as unknown as { __copied?: string }).__copied);
  await page.locator("#copy-button").click();
  await page.locator(`[data-copy="${item}"]`).click();
  await page.waitForFunction(() => (window as unknown as { __copied?: string }).__copied !== undefined);
  return page.evaluate(() => (window as unknown as { __copied: string }).__copied);
}

test("first visit renders the default example as SVG, served gzipped with a strict policy", async ({ page }) => {
  const response = await page.goto("./");
  const headers = response!.headers();
  expect(headers["content-encoding"]).toBe("gzip");
  expect(headers["content-security-policy"]).toContain("script-src 'sha256-");
  expect(headers["content-security-policy"]).toMatch(/script-src 'sha256-[^;']+'(?: 'sha256-[^;']+')*;/);

  await expectRendered(page);
  await expect(status(page)).toContainText("Rendered sequence diagram");
  await expect(page.locator("#preview-image")).toBeVisible();
  expect(await page.locator("#preview-image").evaluate((img: HTMLImageElement) => img.naturalWidth)).toBeGreaterThan(100);
  await expect(page).toHaveURL(/#[0-9A-Za-z_-]+$/);
});

test("the preview follows the editor, and the diagram survives a reload", async ({ page }) => {
  await page.goto("./");
  await expectRendered(page);
  await setSource(page, "@startuml\nclass Invoice\nclass Customer\nCustomer --> Invoice\n@enduml");
  await expect(status(page)).toContainText("class diagram");

  await page.reload();
  await expect(editor(page)).toContainText("class Invoice");
  await expectRendered(page);
});

test("a syntax error is marked on its line", async ({ page }) => {
  await page.goto("./");
  await setSource(page, "@startuml\nBob -> Alice : hi\nthis is not plantuml\n@enduml");

  await expect(status(page)).toHaveText(/^Line 3: Syntax Error/, { timeout: 15_000 });
  await expect(page.locator(".cm-lintRange-error")).toHaveText("this is not plantuml");
  await expect(page.locator(".cm-lint-marker-error")).toHaveCount(1);
  // the server's error image is still shown
  await expect(page.locator("#preview-image")).toBeVisible();
});

test("PNG and ASCII output, and download", async ({ page }) => {
  await page.goto("./");
  await expectRendered(page);

  await page.locator('label[for="format-png"]').click();
  await expectRendered(page);
  const download = page.waitForEvent("download");
  await page.locator("#download-button").click();
  expect((await download).suggestedFilename()).toBe("ordering-a-coffee.png");

  await page.locator('label[for="format-txt"]').click();
  await expect(page.locator("#preview-text")).toContainText("Choose a flat white");
  await expect(page.locator("#preview-image")).toBeHidden();
});

for (const example of EXAMPLES) {
  test(`example renders: ${example.name}`, async ({ page }) => {
    await page.goto("./");
    await expectRendered(page);
    await page.locator("#examples").selectOption(example.id);
    await expect(editor(page)).toContainText(example.source.split("\n")[1]!.trim());
    await expectRendered(page);
    await expect(page.locator("#preview-image")).toBeVisible();
  });
}

test("copy menu gives working URLs", async ({ page, request }) => {
  await page.goto("./");
  await expectRendered(page);

  const imageUrl = await copied(page, "image");
  expect(imageUrl).toMatch(/^https?:\/\/[^/]+(\/plantuml)?\/svg\/[0-9A-Za-z_-]+$/);
  const image = await request.get(imageUrl);
  expect(image.status()).toBe(200);
  expect(image.headers()["content-type"]).toContain("image/svg+xml");

  expect(await copied(page, "markdown")).toBe(`![diagram](${imageUrl})`);
  expect(await copied(page, "source")).toContain("title Ordering a coffee");
});

test("a shared link opens read-only and can be taken into the editor", async ({ page }) => {
  await page.goto("./");
  await setSource(page, "@startuml\nShared -> Diagram : hello\n@enduml");
  await expectRendered(page);
  const link = await copied(page, "share");
  expect(link).toMatch(/^https?:\/\/[^/]+(\/plantuml)?\/uml\/[0-9A-Za-z_-]+$/);

  await setSource(page, "@startuml\nMy -> Draft\n@enduml");
  await page.goto(link);
  await expect(page.locator("#shared-banner")).toBeVisible();
  await expect(editor(page)).toContainText("Shared -> Diagram : hello");
  await expect(editor(page)).toHaveAttribute("contenteditable", "false");
  await expectRendered(page);

  await page.locator("#open-in-editor").click();
  await expect(page).toHaveURL(/^https?:\/\/[^/]+(\/plantuml)?\/#[0-9A-Za-z_-]+$/);
  await expect(page.locator("#shared-banner")).toBeHidden();
  await expect(editor(page)).toHaveAttribute("contenteditable", "true");
  await expect(editor(page)).toContainText("Shared -> Diagram : hello");
});

test("a broken shared link says so", async ({ page }) => {
  await page.goto("./uml/ThisIsNotAValidDiagramEncoding");
  await expect(page.locator("#preview-error")).toContainText("does not contain a diagram");
});

test("a draft from the previous UI is picked up", async ({ page }) => {
  await page.addInitScript(() => {
    if (!sessionStorage.getItem("seeded")) {
      localStorage.setItem("uml", "@startuml\nOld -> Draft : still here\n@enduml");
      sessionStorage.setItem("seeded", "1");
    }
  });
  await page.goto("./");
  await expect(editor(page)).toContainText("Old -> Draft : still here");
  await expectRendered(page);
});

test("a diagram over the size limit is not sent", async ({ page }) => {
  await page.goto("./");
  await expectRendered(page);
  let rendered = 0;
  page.on("request", (request) => {
    if (/\/(svg|check)\//.test(request.url())) rendered++;
  });
  // Pseudo-random text does not compress, so it encodes to more than 16 KiB.
  let seed = 2463534242;
  const noise = Array.from({ length: 20000 }, () => {
    seed ^= seed << 13;
    seed ^= seed >>> 17;
    seed ^= seed << 5;
    return String.fromCharCode(48 + ((seed >>> 0) % 75));
  }).join("");
  await setSource(page, `@startuml\nnote as N\n${noise}\nend note\n@enduml`);

  await expect(status(page)).toHaveText("Too long to render", { timeout: 15_000 });
  await expect(page.locator("#preview-error")).toContainText("the server accepts up to 16384");
  expect(rendered).toBe(0);
});

test("Vim keybindings can be switched on", async ({ page }) => {
  await page.goto("./");
  await expectRendered(page);
  await page.locator("#settings-button").click();
  await page.locator('label[for="keys-vim"]').click();
  await page.keyboard.press("Escape");

  await editor(page).click();
  await page.keyboard.press("Escape");
  await page.keyboard.press("g");
  await page.keyboard.press("g");
  await page.keyboard.press("d");
  await page.keyboard.press("d");
  await expect(editor(page)).not.toContainText("@startuml");
});

test("help opens with the question mark key", async ({ page }) => {
  await page.goto("./");
  await expectRendered(page);
  await page.locator("#preview").focus();
  await page.keyboard.press("?");
  await expect(page.locator("#help-dialog")).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(page.locator("#help-dialog")).toBeHidden();
});
