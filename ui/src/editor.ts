// The CodeMirror editor: setup, theme (from CSS variables), diagnostics and keybinding modes.

import { autocompletion, closeBrackets, closeBracketsKeymap, completionKeymap } from "@codemirror/autocomplete";
import { defaultKeymap, history, historyKeymap, indentWithTab, isolateHistory, toggleComment } from "@codemirror/commands";
import { bracketMatching, HighlightStyle, indentOnInput, syntaxHighlighting } from "@codemirror/language";
import { lintGutter, lintKeymap, setDiagnostics, type Diagnostic } from "@codemirror/lint";
import { highlightSelectionMatches, searchKeymap } from "@codemirror/search";
import { Compartment, EditorState, Prec, type Extension } from "@codemirror/state";
import {
  crosshairCursor,
  drawSelection,
  dropCursor,
  EditorView,
  highlightActiveLine,
  highlightActiveLineGutter,
  highlightSpecialChars,
  keymap,
  lineNumbers,
  rectangularSelection,
} from "@codemirror/view";
import { tags as t } from "@lezer/highlight";
import type { TextChange } from "./diagram-style";
import { plantuml } from "./plantuml-language";
import type { Keybinding } from "./settings";

const highlightStyle = HighlightStyle.define([
  { tag: [t.lineComment, t.blockComment], color: "var(--syntax-comment)", fontStyle: "italic" },
  { tag: t.processingInstruction, color: "var(--syntax-start)", fontWeight: "600" },
  { tag: t.meta, color: "var(--syntax-directive)" },
  { tag: t.keyword, color: "var(--syntax-keyword)" },
  { tag: t.string, color: "var(--syntax-string)" },
  { tag: t.operator, color: "var(--syntax-arrow)" },
  { tag: [t.atom, t.number], color: "var(--syntax-value)" },
  { tag: t.typeName, color: "var(--syntax-stereotype)" },
  { tag: [t.variableName, t.macroName], color: "var(--syntax-variable)" },
]);

const baseTheme = EditorView.theme({
  "&": {
    height: "100%",
    outline: "none",
    fontSize: "var(--editor-font-size)",
    color: "var(--text)",
    backgroundColor: "var(--surface)",
  },
  "&.cm-focused": { outline: "none" },
  // No ligatures: PlantUML arrows such as -> and --> should look as typed.
  ".cm-scroller": { fontFamily: "var(--font-mono)", lineHeight: "1.6", fontVariantLigatures: "none" },
  ".cm-content": { padding: "12px 0", caretColor: "var(--accent)" },
  ".cm-line": { padding: "0 16px 0 8px" },
  ".cm-gutters": {
    backgroundColor: "var(--surface)",
    color: "var(--text-faint)",
    border: "none",
    paddingLeft: "4px",
  },
  ".cm-activeLineGutter": { backgroundColor: "transparent", color: "var(--text-muted)" },
  ".cm-activeLine": { backgroundColor: "var(--active-line)" },
  "&.cm-focused .cm-cursor": { borderLeftColor: "var(--accent)", borderLeftWidth: "2px" },
  "&.cm-focused > .cm-scroller > .cm-selectionLayer .cm-selectionBackground, .cm-selectionBackground, ::selection":
    { backgroundColor: "var(--selection)" },
  ".cm-selectionMatch": { backgroundColor: "var(--selection-match)" },
  "&.cm-focused .cm-matchingBracket": { backgroundColor: "var(--selection-match)", outline: "none" },
  ".cm-tooltip": {
    backgroundColor: "var(--surface-raised)",
    color: "var(--text)",
    border: "1px solid var(--border)",
    borderRadius: "8px",
    boxShadow: "var(--shadow)",
    overflow: "hidden",
  },
  ".cm-tooltip-autocomplete > ul > li[aria-selected]": {
    backgroundColor: "var(--track)",
    color: "var(--text)",
  },
  ".cm-diagnostic-error": { borderLeftColor: "var(--danger)" },
  ".cm-lintRange-error": {
    backgroundImage: "none",
    textDecoration: "underline wavy var(--danger)",
    textUnderlineOffset: "3px",
  },
  ".cm-panels": { backgroundColor: "var(--surface-raised)", color: "var(--text)" },
  ".cm-panels.cm-panels-bottom": { borderTop: "1px solid var(--border)" },
  ".cm-panels.cm-panels-top": { borderBottom: "1px solid var(--border)" },
  ".cm-textfield": {
    backgroundColor: "var(--field)",
    color: "var(--text)",
    border: "1px solid var(--border-strong)",
    borderRadius: "4px",
  },
  ".cm-button": {
    backgroundImage: "none",
    backgroundColor: "var(--field)",
    color: "var(--text)",
    border: "1px solid var(--border-strong)",
    borderRadius: "4px",
  },
  ".cm-fat-cursor": { backgroundColor: "var(--accent) !important", color: "var(--surface) !important" },
  "&:not(.cm-focused) .cm-fat-cursor": { outline: "1px solid var(--accent)", backgroundColor: "transparent !important" },
});

export interface EditorOptions {
  parent: HTMLElement;
  doc: string;
  readOnly: boolean;
  dark: boolean;
  onChange: (source: string) => void;
  onRenderNow: () => void;
  onSave: () => void;
}

export class DiagramEditor {
  readonly view: EditorView;
  private readonly keybindingMode = new Compartment();
  private readonly readOnlyMode = new Compartment();
  private readonly darkMode = new Compartment();
  private keybindingRequest = 0;

  constructor(options: EditorOptions) {
    const shortcuts = Prec.highest(
      keymap.of([
        { key: "Mod-Enter", run: () => (options.onRenderNow(), true) },
        { key: "Shift-Enter", run: () => (options.onRenderNow(), true) },
        { key: "Mod-s", run: () => (options.onSave(), true), preventDefault: true },
        { key: "Mod-/", run: toggleComment },
      ]),
    );

    // The editor lives in a shadow root. CodeMirror then adds its styles as constructable
    // stylesheets instead of <style> elements, which a hash-based style-src would block, so the
    // page keeps a Content-Security-Policy without 'unsafe-inline'. The theme uses CSS custom
    // properties, which inherit into the shadow root.
    const shadow = options.parent.attachShadow({ mode: "open" });
    const hostStyles = new CSSStyleSheet();
    hostStyles.replaceSync(":host { display: block; height: 100%; } .root { height: 100%; }");
    shadow.adoptedStyleSheets = [hostStyles];
    const root = document.createElement("div");
    root.className = "root";
    shadow.append(root);

    this.view = new EditorView({
      root: shadow,
      parent: root,
      state: EditorState.create({
        doc: options.doc,
        extensions: [
          this.keybindingMode.of([]),
          shortcuts,
          lineNumbers(),
          highlightActiveLineGutter(),
          highlightSpecialChars(),
          history(),
          drawSelection(),
          dropCursor(),
          EditorState.allowMultipleSelections.of(true),
          indentOnInput(),
          syntaxHighlighting(highlightStyle),
          bracketMatching(),
          closeBrackets(),
          autocompletion({ activateOnTyping: true, icons: false }),
          rectangularSelection(),
          crosshairCursor(),
          highlightActiveLine(),
          highlightSelectionMatches(),
          lintGutter(),
          keymap.of([
            ...closeBracketsKeymap,
            ...defaultKeymap,
            ...searchKeymap,
            ...historyKeymap,
            ...completionKeymap,
            ...lintKeymap,
            indentWithTab,
          ]),
          plantuml(),
          baseTheme,
          this.darkMode.of(EditorView.darkTheme.of(options.dark)),
          this.readOnlyMode.of(readOnlyExtensions(options.readOnly)),
          EditorView.contentAttributes.of({ "aria-label": "Diagram source" }),
          EditorView.updateListener.of((update) => {
            if (update.docChanged) options.onChange(update.state.doc.toString());
          }),
        ],
      }),
    });
  }

  get source(): string {
    return this.view.state.doc.toString();
  }

  /** Replaces the whole text as one undoable change. */
  replace(source: string): void {
    this.view.dispatch({
      changes: { from: 0, to: this.view.state.doc.length, insert: source },
      selection: { anchor: 0 },
      scrollIntoView: true,
    });
  }

  /** Applies small edits as one undoable change. The cursor stays where it is. */
  edit(changes: TextChange[]): void {
    if (changes.length > 0) this.view.dispatch({ changes, annotations: isolateHistory.of("full") });
  }

  setDark(dark: boolean): void {
    this.view.dispatch({ effects: this.darkMode.reconfigure(EditorView.darkTheme.of(dark)) });
  }

  setReadOnly(readOnly: boolean): void {
    this.view.dispatch({ effects: this.readOnlyMode.reconfigure(readOnlyExtensions(readOnly)) });
  }

  /** Vim and Emacs bindings load on demand. */
  async setKeybinding(keybinding: Keybinding): Promise<void> {
    const request = ++this.keybindingRequest;
    let extension: Extension = [];
    if (keybinding === "vim") extension = (await import("@replit/codemirror-vim")).vim();
    if (keybinding === "emacs") extension = (await import("@replit/codemirror-emacs")).emacs();
    if (request === this.keybindingRequest) {
      this.view.dispatch({ effects: this.keybindingMode.reconfigure(extension) });
    }
  }

  showError(line: number | null, message: string): void {
    const diagnostics: Diagnostic[] = [];
    if (line !== null && line < this.view.state.doc.lines) {
      const docLine = this.view.state.doc.line(line + 1);
      diagnostics.push({ from: docLine.from, to: docLine.to, severity: "error", message, source: "PlantUML" });
    }
    this.view.dispatch(setDiagnostics(this.view.state, diagnostics));
  }

  clearErrors(): void {
    this.view.dispatch(setDiagnostics(this.view.state, []));
  }

  focus(): void {
    this.view.focus();
  }
}

function readOnlyExtensions(readOnly: boolean): Extension {
  return [EditorState.readOnly.of(readOnly), EditorView.editable.of(!readOnly)];
}
