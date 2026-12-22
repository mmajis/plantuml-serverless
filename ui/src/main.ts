import "./styles.css";
import { ApiError, check, editorUrl, imageUrl, render, shareUrl, type Format, type Rendered } from "./api";
import { acceptsStyle, readStyle, styleChanges, withStyle, type DiagramStyle } from "./diagram-style";
import { DiagramEditor } from "./editor";
import { decodeDiagram, diagramKind, encodeDiagram, errorLine, locateApi, MAX_ENCODED_LENGTH } from "./encoding";
import { DEFAULT_EXAMPLE, EXAMPLES, type Example } from "./examples";
import { settings, type Keybinding, type ThemeSetting } from "./settings";

function element<T extends HTMLElement = HTMLElement>(id: string): T {
  const found = document.getElementById(id);
  if (!found) throw new Error(`Missing element #${id}`);
  return found as T;
}

const ui = {
  homeLink: element<HTMLAnchorElement>("home-link"),
  examplesWrap: element("examples-wrap"),
  examples: element<HTMLSelectElement>("examples"),
  styleWrap: element("diagram-style-wrap"),
  style: element<HTMLSelectElement>("diagram-style"),
  formatInputs: [...document.querySelectorAll<HTMLInputElement>('input[name="format"]')],
  themeInputs: [...document.querySelectorAll<HTMLInputElement>('input[name="theme"]')],
  keybindingInputs: [...document.querySelectorAll<HTMLInputElement>('input[name="keybinding"]')],
  copyButton: element<HTMLButtonElement>("copy-button"),
  copyMenu: element("copy-menu"),
  downloadButton: element<HTMLButtonElement>("download-button"),
  settingsButton: element<HTMLButtonElement>("settings-button"),
  settingsPanel: element("settings-panel"),
  helpButton: element<HTMLButtonElement>("help-button"),
  helpDialog: element<HTMLDialogElement>("help-dialog"),
  sharedBanner: element("shared-banner"),
  openInEditor: element<HTMLAnchorElement>("open-in-editor"),
  workspace: element("workspace"),
  editor: element("editor"),
  splitter: element("splitter"),
  progress: element("progress"),
  preview: element("preview"),
  previewEmpty: element("preview-empty"),
  previewError: element("preview-error"),
  paper: element("paper"),
  image: element<HTMLImageElement>("preview-image"),
  text: element<HTMLPreElement>("preview-text"),
  zoomIn: element<HTMLButtonElement>("zoom-in"),
  zoomOut: element<HTMLButtonElement>("zoom-out"),
  zoomLevel: element<HTMLButtonElement>("zoom-level"),
  statusDot: element("status-dot"),
  statusText: element("status-text"),
  size: element("size"),
  autoRender: element<HTMLInputElement>("auto-render"),
  renderButton: element<HTMLButtonElement>("render-button"),
  renderShortcut: element("render-shortcut"),
  toast: element("toast"),
};

const isMac = /Mac|iPhone|iPad/.test(navigator.userAgent);
const api = locateApi(location.pathname);
const shared = api.sharedEncoded !== null;
const RENDER_DELAY_MS = 500;
const ZOOM_STEPS = [0.25, 0.33, 0.5, 0.67, 0.75, 0.9, 1, 1.25, 1.5, 2, 3, 4];

let format: Format = settings.format();
let autoRender = settings.autoRender();
let encoded = "";
let renderedKey = "";
let renderedBlob: Blob | null = null;
let objectUrl: string | null = null;
let renderSequence = 0;
let inFlight: AbortController | null = null;
let renderTimer: ReturnType<typeof setTimeout> | undefined;
let progressTimer: ReturnType<typeof setTimeout> | undefined;
let toastTimer: ReturnType<typeof setTimeout> | undefined;
let zoom: "fit" | number = "fit";
let editor: DiagramEditor;

// ---------------------------------------------------------------- status and feedback

type StatusKind = "idle" | "busy" | "ok" | "error";

function setStatus(kind: StatusKind, text: string): void {
  ui.statusDot.dataset.kind = kind;
  ui.statusText.textContent = text;
}

function toast(text: string): void {
  ui.toast.textContent = text;
  ui.toast.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => (ui.toast.hidden = true), 2200);
}

function setBusy(busy: boolean): void {
  clearTimeout(progressTimer);
  ui.preview.classList.toggle("stale", busy);
  if (busy) {
    // Only show the progress bar for renders that take a noticeable time.
    progressTimer = setTimeout(() => ui.progress.classList.add("active"), 150);
  } else {
    ui.progress.classList.remove("active");
  }
}

function updateSize(length: number): void {
  if (length === 0) {
    ui.size.textContent = "";
    return;
  }
  const kib = (length / 1024).toFixed(length < 10240 ? 1 : 0);
  ui.size.textContent = `${kib} of 16 KiB`;
  ui.size.classList.toggle("warn", length > MAX_ENCODED_LENGTH * 0.75);
}

// ---------------------------------------------------------------- preview

function showOnly(part: "empty" | "error" | "paper"): void {
  ui.previewEmpty.hidden = part !== "empty";
  ui.previewError.hidden = part !== "error";
  ui.paper.hidden = part !== "paper";
}

function showPreviewError(message: string): void {
  ui.previewError.textContent = message;
  showOnly("error");
}

async function showRendered(rendered: Rendered, source: string): Promise<void> {
  renderedBlob = rendered.blob;
  if (format === "txt") {
    ui.text.textContent = await rendered.blob.text();
    ui.text.hidden = false;
    ui.image.hidden = true;
  } else {
    const previousUrl = objectUrl;
    objectUrl = URL.createObjectURL(rendered.blob);
    ui.image.src = objectUrl;
    try {
      await ui.image.decode();
    } catch {
      // shown anyway once loaded; decode() fails for some SVGs in some browsers
    }
    if (previousUrl) URL.revokeObjectURL(previousUrl);
    ui.image.hidden = false;
    ui.text.hidden = true;
  }
  ui.paper.dataset.format = format;
  ui.paper.dataset.diagramStyle = format === "txt" ? "default" : readStyle(source);
  showOnly("paper");
  applyZoom();
}

function effectiveScale(): number {
  if (zoom !== "fit") return zoom;
  if (format === "txt" || !ui.image.naturalWidth) return 1;
  const available = ui.preview.clientWidth - 64;
  return Math.min(1, available / ui.image.naturalWidth);
}

function applyZoom(): void {
  const scale = effectiveScale();
  if (format === "txt") {
    ui.text.style.fontSize = `${(13 * scale).toFixed(1)}px`;
  } else if (ui.image.naturalWidth) {
    ui.image.style.width = `${Math.max(1, Math.round(ui.image.naturalWidth * scale))}px`;
  }
  ui.zoomLevel.textContent = zoom === "fit" ? "Fit" : `${Math.round(zoom * 100)}%`;
  ui.zoomLevel.setAttribute("aria-label", zoom === "fit" ? "Zoom: fit. Show at 100%" : `Zoom: ${Math.round(zoom * 100)}%. Fit to the preview`);
}

function zoomBy(direction: 1 | -1): void {
  const current = effectiveScale();
  const next =
    direction > 0 ? ZOOM_STEPS.find((step) => step > current + 0.001) : [...ZOOM_STEPS].reverse().find((step) => step < current - 0.001);
  zoom = next ?? (direction > 0 ? ZOOM_STEPS.at(-1)! : ZOOM_STEPS[0]!);
  applyZoom();
}

function toggleFit(): void {
  zoom = zoom === "fit" ? 1 : "fit";
  applyZoom();
}

// ---------------------------------------------------------------- rendering

const TYPE_NAMES: Record<string, string> = {
  SEQUENCE: "sequence diagram",
  CLASS: "class diagram",
  ACTIVITY: "activity diagram",
  STATE: "state diagram",
  TIMING: "timing diagram",
  NWDIAG: "network diagram",
};

const KIND_NAMES: Record<string, string> = {
  mindmap: "mind map",
  wbs: "work breakdown structure",
  gantt: "Gantt chart",
  json: "JSON diagram",
  yaml: "YAML diagram",
  salt: "wireframe",
  math: "formula",
  latex: "formula",
  ebnf: "EBNF diagram",
  regex: "regex diagram",
  chen: "entity relationship diagram",
  chronology: "chronology",
  board: "board",
  files: "file tree",
  creole: "text",
  ditaa: "ditaa diagram",
};

function describe(kind: string, diagramType: string | undefined): string {
  if (kind !== "uml") return KIND_NAMES[kind] ?? `${kind} diagram`;
  return (diagramType && TYPE_NAMES[diagramType]) || "diagram";
}

function updateLocation(): void {
  if (shared || !encoded) return;
  if (location.hash.substring(1) !== encoded) {
    history.replaceState(null, "", `#${encoded}`);
  }
}

function scheduleRender(): void {
  clearTimeout(renderTimer);
  renderTimer = setTimeout(() => void renderNow(), RENDER_DELAY_MS);
}

async function renderNow(force = false): Promise<void> {
  clearTimeout(renderTimer);
  const sequence = ++renderSequence;
  const source = editor.source;

  if (!source.trim()) {
    inFlight?.abort();
    encoded = "";
    renderedKey = "";
    renderedBlob = null;
    updateSize(0);
    editor.clearErrors();
    showOnly("empty");
    setBusy(false);
    setStatus("idle", "Ready");
    return;
  }

  const nextEncoded = await encodeDiagram(source);
  if (sequence !== renderSequence) return;
  encoded = nextEncoded;
  updateSize(encoded.length);
  updateLocation();

  if (encoded.length > MAX_ENCODED_LENGTH) {
    const message = `This diagram is too long to render: it encodes to ${encoded.length} characters, and the server accepts up to ${MAX_ENCODED_LENGTH}.`;
    showPreviewError(message);
    setStatus("error", "Too long to render");
    renderedKey = "";
    return;
  }

  const key = `${format}/${encoded}`;
  if (!force && key === renderedKey) {
    setStatus(ui.statusDot.dataset.kind === "busy" ? "ok" : (ui.statusDot.dataset.kind as StatusKind), ui.statusText.textContent ?? "");
    return;
  }

  inFlight?.abort();
  const controller = new AbortController();
  inFlight = controller;
  setBusy(true);
  setStatus("busy", "Rendering…");

  const kind = diagramKind(source);
  try {
    // The syntax check only understands @startuml diagrams; for other kinds it always reports an error.
    const [rendered, checked] = await Promise.all([
      render(api.base, format, encoded, controller.signal),
      kind === "uml" ? check(api.base, encoded, controller.signal).catch(() => null) : Promise.resolve(null),
    ]);
    if (sequence !== renderSequence) return;
    await showRendered(rendered, source);
    renderedKey = key;

    if (checked?.isError) {
      const line = errorLine(source, Number(checked.errorLocation));
      const message = checked.errors.join(" ").trim() || "Syntax error";
      editor.showError(line, message);
      setStatus("error", line === null ? message : `Line ${line + 1}: ${message}`);
    } else {
      editor.clearErrors();
      if (rendered.status === 422 && kind === "uml") {
        setStatus("error", "The diagram has errors. See the preview.");
      } else {
        setStatus("ok", `Rendered ${describe(kind, checked?.diagramType)} in ${rendered.millis} ms`);
      }
    }
  } catch (error) {
    if (sequence !== renderSequence || (error instanceof DOMException && error.name === "AbortError")) return;
    renderedKey = "";
    if (error instanceof ApiError) {
      showPreviewError(error.message);
      setStatus("error", error.status === 400 ? "The server could not read this diagram" : `Server error (${error.status})`);
    } else {
      setStatus("error", "Could not reach the server. Check the connection and try again.");
    }
  } finally {
    if (sequence === renderSequence) setBusy(false);
  }
}

function onSourceChange(source: string): void {
  if (!shared) settings.saveDraft(source);
  updateStylePicker(source);
  if (autoRender) {
    scheduleRender();
  } else {
    setStatus("idle", `Not rendered yet. Press ${isMac ? "⌘" : "Ctrl"}+Enter to render.`);
  }
}

// ---------------------------------------------------------------- diagram style

function updateStylePicker(source: string): void {
  const available = acceptsStyle(source);
  ui.style.disabled = !available;
  ui.style.value = available ? readStyle(source) : "default";
  ui.styleWrap.title = available || !source.trim() ? "Diagram style" : "Styles don't work with this type of diagram";
}

function setDiagramStyle(style: DiagramStyle): void {
  editor.edit(styleChanges(editor.source, style));
  void renderNow();
}

/** Examples come in the Nitor style that matches the editor's own theme. */
function exampleSource(example: Example, dark = isDark()): string {
  return withStyle(example.source, dark ? "nitor-dark" : "nitor");
}

// ---------------------------------------------------------------- copy and download

async function currentEncoded(): Promise<string> {
  const source = editor.source;
  return source.trim() ? encodeDiagram(source) : "";
}

const COPY_TEXT: Record<string, { toast: string; value: (encoded: string) => string }> = {
  share: { toast: "Link copied", value: (e) => shareUrl(api.base, e) },
  image: { toast: "Image URL copied", value: (e) => imageUrl(api.base, format, e) },
  markdown: { toast: "Markdown copied", value: (e) => `![diagram](${imageUrl(api.base, format, e)})` },
  html: { toast: "HTML copied", value: (e) => `<img src="${imageUrl(api.base, format, e)}" alt="diagram">` },
  encoded: { toast: "Encoded source copied", value: (e) => e },
  source: { toast: "Source copied", value: () => editor.source },
};

async function copy(kind: string): Promise<void> {
  const entry = COPY_TEXT[kind];
  if (!entry) return;
  const value = await currentEncoded();
  if (!value) {
    toast("Nothing to copy yet");
    return;
  }
  try {
    await navigator.clipboard.writeText(entry.value(value));
    toast(entry.toast);
  } catch {
    toast("Copying was blocked by the browser");
  }
}

function fileName(): string {
  const title = /^\s*title\s+(.+)$/im.exec(editor.source)?.[1] ?? "";
  const slug = title
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .substring(0, 60);
  return `${slug || "diagram"}.${format}`;
}

async function download(): Promise<void> {
  const value = await currentEncoded();
  if (!value) {
    toast("Nothing to download yet");
    return;
  }
  if (renderedKey !== `${format}/${value}` || !renderedBlob) {
    await renderNow(true);
  }
  if (!renderedBlob || renderedKey !== `${format}/${value}`) return;
  const link = document.createElement("a");
  const url = URL.createObjectURL(renderedBlob);
  link.href = url;
  link.download = fileName();
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

// ---------------------------------------------------------------- theme and settings

const darkQuery = matchMedia("(prefers-color-scheme: dark)");

function isDark(): boolean {
  return document.documentElement.dataset.theme === "dark";
}

function applyTheme(setting: ThemeSetting): void {
  const wasDark = isDark();
  const dark = setting === "dark" || (setting === "system" && darkQuery.matches);
  document.documentElement.dataset.theme = dark ? "dark" : "light";
  if (!editor) return;
  editor.setDark(dark);
  // An example nobody has edited keeps matching the editor. The user's own diagrams are left alone.
  if (!shared && dark !== wasDark && EXAMPLES.some((example) => editor.source === exampleSource(example, wasDark))) {
    setDiagramStyle(dark ? "nitor-dark" : "nitor");
  }
}

function checkRadio(inputs: HTMLInputElement[], value: string): void {
  for (const input of inputs) input.checked = input.value === value;
}

// ---------------------------------------------------------------- popovers and splitter

function placePopover(popover: HTMLElement, anchor: HTMLElement): void {
  const rect = anchor.getBoundingClientRect();
  const width = popover.offsetWidth;
  const left = Math.min(Math.max(8, rect.right - width), window.innerWidth - width - 8);
  popover.style.top = `${Math.round(rect.bottom + 6)}px`;
  popover.style.left = `${Math.round(left)}px`;
}

function setupPopover(popover: HTMLElement, anchor: HTMLElement): void {
  popover.addEventListener("toggle", (event) => {
    const open = (event as ToggleEvent).newState === "open";
    anchor.setAttribute("aria-expanded", String(open));
    if (open) {
      placePopover(popover, anchor);
      popover.querySelector<HTMLElement>("button, input:checked")?.focus();
    }
  });
  popover.addEventListener("keydown", (event) => {
    if (event.key !== "ArrowDown" && event.key !== "ArrowUp") return;
    const items = [...popover.querySelectorAll<HTMLElement>('[role="menuitem"]')];
    if (items.length === 0) return;
    event.preventDefault();
    const index = items.indexOf(document.activeElement as HTMLElement);
    const next = event.key === "ArrowDown" ? index + 1 : index - 1;
    items[(next + items.length) % items.length]?.focus();
  });
}

function setSplit(fraction: number): void {
  const clamped = Math.min(0.8, Math.max(0.2, fraction));
  ui.workspace.style.setProperty("--split", `${(clamped * 100).toFixed(2)}%`);
  ui.splitter.setAttribute("aria-valuenow", String(Math.round(clamped * 100)));
  if (zoom === "fit") applyZoom();
  return void settings.saveSplit(clamped);
}

function setupSplitter(): void {
  setSplit(settings.split());
  ui.splitter.addEventListener("pointerdown", (event) => {
    ui.splitter.setPointerCapture(event.pointerId);
    ui.workspace.classList.add("resizing");
  });
  ui.splitter.addEventListener("pointermove", (event) => {
    if (!ui.splitter.hasPointerCapture(event.pointerId)) return;
    const rect = ui.workspace.getBoundingClientRect();
    setSplit((event.clientX - rect.left) / rect.width);
  });
  const stop = (event: PointerEvent) => {
    if (ui.splitter.hasPointerCapture(event.pointerId)) ui.splitter.releasePointerCapture(event.pointerId);
    ui.workspace.classList.remove("resizing");
  };
  ui.splitter.addEventListener("pointerup", stop);
  ui.splitter.addEventListener("pointercancel", stop);
  ui.splitter.addEventListener("keydown", (event) => {
    const current = Number(ui.splitter.getAttribute("aria-valuenow")) / 100;
    const moves: Record<string, number> = { ArrowLeft: current - 0.02, ArrowRight: current + 0.02, Home: 0.2, End: 0.8 };
    const next = moves[event.key];
    if (next === undefined) return;
    event.preventDefault();
    setSplit(next);
  });
}

// ---------------------------------------------------------------- start up

async function initialSource(): Promise<{ source: string; problem?: string }> {
  const fromLink = api.sharedEncoded ?? (location.hash.length > 1 ? location.hash.substring(1) : null);
  if (fromLink) {
    try {
      return { source: await decodeDiagram(fromLink) };
    } catch {
      const problem = "This link does not contain a diagram that can be read. It may have been cut short.";
      return shared ? { source: "", problem } : { source: settings.draft() ?? exampleSource(DEFAULT_EXAMPLE), problem };
    }
  }
  return { source: settings.draft() ?? exampleSource(DEFAULT_EXAMPLE) };
}

async function start(): Promise<void> {
  const themeSetting = settings.theme();
  applyTheme(themeSetting);
  checkRadio(ui.themeInputs, themeSetting);
  checkRadio(ui.formatInputs, format);
  const keybinding = settings.keybinding();
  checkRadio(ui.keybindingInputs, keybinding);
  ui.autoRender.checked = autoRender;
  ui.renderShortcut.textContent = isMac ? "⌘ ↵" : "Ctrl ↵";
  for (const kbd of document.querySelectorAll<HTMLElement>("kbd[data-mod]")) kbd.textContent = isMac ? "⌘" : "Ctrl";
  ui.homeLink.href = api.base;

  for (const example of EXAMPLES) ui.examples.add(new Option(example.name, example.id));

  const { source, problem } = await initialSource();

  editor = new DiagramEditor({
    parent: ui.editor,
    doc: source,
    readOnly: shared,
    dark: isDark(),
    onChange: onSourceChange,
    onRenderNow: () => void renderNow(true),
    onSave: () => {
      if (!shared) settings.saveDraft(editor.source);
      toast(shared ? "Open the diagram in the editor to save it" : "Draft saved in this browser");
      void renderNow();
    },
  });
  updateStylePicker(source);
  if (keybinding !== "default") void editor.setKeybinding(keybinding);

  if (shared) {
    document.body.classList.add("shared");
    ui.sharedBanner.hidden = false;
    ui.examplesWrap.hidden = true;
    ui.styleWrap.hidden = true;
    ui.openInEditor.href = editorUrl(api.base, api.sharedEncoded!);
    ui.openInEditor.addEventListener("click", () => settings.saveDraft(editor.source));
    document.title = "Shared diagram · PlantUML Serverless";
  }

  // toolbar
  ui.examples.addEventListener("change", () => {
    const example = EXAMPLES.find((candidate) => candidate.id === ui.examples.value);
    ui.examples.value = "";
    if (!example) return;
    editor.replace(exampleSource(example));
    editor.focus();
    toast(`Loaded example: ${example.name}. ${isMac ? "⌘" : "Ctrl"}+Z undoes it.`);
    void renderNow();
  });
  ui.style.addEventListener("change", () => setDiagramStyle(ui.style.value as DiagramStyle));
  for (const input of ui.formatInputs) {
    input.addEventListener("change", () => {
      format = input.value as Format;
      settings.saveFormat(format);
      zoom = "fit";
      void renderNow();
    });
  }
  setupPopover(ui.copyMenu, ui.copyButton);
  setupPopover(ui.settingsPanel, ui.settingsButton);
  ui.copyMenu.addEventListener("click", (event) => {
    const item = (event.target as HTMLElement).closest<HTMLElement>("[data-copy]");
    if (!item) return;
    ui.copyMenu.hidePopover();
    void copy(item.dataset.copy ?? "");
  });
  ui.downloadButton.addEventListener("click", () => void download());
  ui.helpButton.addEventListener("click", () => ui.helpDialog.showModal());
  ui.helpDialog.addEventListener("click", (event) => {
    if (event.target === ui.helpDialog) ui.helpDialog.close();
  });

  // settings
  for (const input of ui.themeInputs) {
    input.addEventListener("change", () => {
      const value = input.value as ThemeSetting;
      settings.saveTheme(value);
      applyTheme(value);
    });
  }
  darkQuery.addEventListener("change", () => applyTheme(settings.theme()));
  for (const input of ui.keybindingInputs) {
    input.addEventListener("change", () => {
      const value = input.value as Keybinding;
      settings.saveKeybinding(value);
      void editor.setKeybinding(value);
    });
  }

  // status bar
  ui.autoRender.addEventListener("change", () => {
    autoRender = ui.autoRender.checked;
    settings.saveAutoRender(autoRender);
    if (autoRender) void renderNow();
  });
  ui.renderButton.addEventListener("click", () => void renderNow(true));

  // preview
  ui.zoomIn.addEventListener("click", () => zoomBy(1));
  ui.zoomOut.addEventListener("click", () => zoomBy(-1));
  ui.zoomLevel.addEventListener("click", toggleFit);
  ui.preview.addEventListener("keydown", (event) => {
    if (event.key === "+" || event.key === "=") zoomBy(1);
    else if (event.key === "-") zoomBy(-1);
    else if (event.key === "0") toggleFit();
    else return;
    event.preventDefault();
  });
  new ResizeObserver(() => {
    if (zoom === "fit") applyZoom();
  }).observe(ui.preview);
  setupSplitter();

  // global
  document.addEventListener("keydown", (event) => {
    const target = event.target as HTMLElement;
    const typing = target.closest(".cm-editor, input, select, textarea") !== null;
    if (event.key === "?" && !typing && !ui.helpDialog.open) {
      event.preventDefault();
      ui.helpDialog.showModal();
    }
  });
  window.addEventListener("hashchange", async () => {
    if (shared) return;
    const fromHash = location.hash.substring(1);
    if (!fromHash || fromHash === encoded) return;
    try {
      editor.replace(await decodeDiagram(fromHash));
      void renderNow();
    } catch {
      toast("The link does not contain a diagram that can be read");
    }
  });

  if (problem) {
    showPreviewError(problem);
    setStatus("error", "Could not read the diagram from the link");
    if (shared) return;
  }
  await renderNow(true);
}

void start();
