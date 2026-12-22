// A small PlantUML mode for CodeMirror: syntax highlighting, comment toggling and keyword completion.
// It colours what helps reading a diagram. It does not try to parse PlantUML's many diagram grammars.

import { completeFromList, type Completion } from "@codemirror/autocomplete";
import { LanguageSupport, StreamLanguage, type StringStream } from "@codemirror/language";

const KEYWORDS = [
  // participants and elements
  "actor", "agent", "annotation", "artifact", "boundary", "card", "class", "cloud", "collections",
  "component", "control", "database", "entity", "enum", "exception", "file", "folder", "frame",
  "hexagon", "interface", "abstract", "json", "label", "map", "namespace", "node", "object",
  "package", "participant", "person", "process", "queue", "rectangle", "stack", "state", "storage",
  "struct", "usecase", "yaml",
  // structure and flow
  "activate", "again", "alt", "as", "autoactivate", "autonumber", "box", "break", "critical",
  "deactivate", "destroy", "detach", "else", "elseif", "end", "endif", "endwhile", "endfork",
  "endsplit", "fork", "group", "if", "is", "kill", "loop", "newpage", "opt", "par", "partition",
  "repeat", "return", "split", "start", "stop", "then", "while", "backward",
  // notes and decoration
  "note", "over", "of", "left", "right", "top", "bottom", "end note", "legend", "endlegend",
  "title", "header", "footer", "caption", "hide", "show", "remove", "skinparam", "scale",
  "together", "direction", "extends", "implements", "link", "order",
];

const KEYWORD_SET = new Set(KEYWORDS.filter((keyword) => !keyword.includes(" ")));

const DIRECTIVES = [
  "!include", "!include_many", "!include_once", "!includesub", "!import", "!theme", "!pragma",
  "!define", "!definelong", "!enddefinelong", "!undef", "!function", "!endfunction", "!procedure",
  "!endprocedure", "!unquoted", "!return", "!if", "!ifdef", "!ifndef", "!else", "!elseif", "!endif",
  "!while", "!endwhile", "!foreach", "!endfor", "!log", "!dump_memory", "!assert", "!local", "!global",
  "!startsub", "!endsub",
];

interface State {
  inBlockComment: boolean;
}

function token(stream: StringStream, state: State): string | null {
  if (state.inBlockComment) {
    if (stream.skipTo("'/")) {
      stream.match("'/");
      state.inBlockComment = false;
    } else {
      stream.skipToEnd();
    }
    return "blockComment";
  }

  if (stream.sol()) {
    stream.eatSpace();
    if (stream.peek() === "'") {
      stream.skipToEnd();
      return "lineComment";
    }
    if (stream.match(/^@(start|end)\w*/i)) return "processingInstruction";
    if (stream.match(/^!\w+/)) return "meta";
  }
  if (stream.eatSpace()) return null;

  if (stream.match("/'")) {
    state.inBlockComment = true;
    return "blockComment";
  }
  if (stream.match(/^"(?:[^"\\]|\\.)*"?/)) return "string";
  if (stream.match(/^<<[^<>\n]+>>/)) return "typeName";
  if (stream.match(/^%\w+/)) return "macroName";
  if (stream.match(/^\$\w+/)) return "variableName";
  if (stream.match(/^#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{3}|[a-zA-Z]+)\b/)) return "atom";
  // Arrows: "->", "-->", "<-", "..>", "-[#red]->", "<|--", "*--", "o--" ...
  if (stream.match(/^(?:<<|<\|?|\*|o(?=[-.]))?(?:-+|\.+|=+)(?:\[[^\]\n]*\])?(?:-+|\.+|=+)?(?:\|?>>?|\*|o\b)?/)) {
    return stream.current().length > 1 ? "operator" : null;
  }
  if (stream.match(/^\d+(?:\.\d+)?/)) return "number";
  if (stream.match(/^[A-Za-z_][\w]*/)) {
    const word = stream.current().toLowerCase();
    return KEYWORD_SET.has(word) ? "keyword" : null;
  }
  stream.next();
  return null;
}

export const plantumlLanguage = StreamLanguage.define<State>({
  name: "plantuml",
  startState: () => ({ inBlockComment: false }),
  copyState: (state) => ({ ...state }),
  token,
  languageData: {
    commentTokens: { line: "'", block: { open: "/'", close: "'/" } },
  },
});

const COMPLETIONS: Completion[] = [
  ...["@startuml", "@enduml", "@startmindmap", "@endmindmap", "@startgantt", "@endgantt", "@startjson",
    "@endjson", "@startyaml", "@endyaml", "@startwbs", "@endwbs", "@startsalt", "@endsalt"].map(
    (label) => ({ label, type: "namespace" }),
  ),
  ...DIRECTIVES.map((label) => ({ label, type: "function" })),
  ...KEYWORDS.map((label) => ({ label, type: "keyword" })),
];

export function plantuml(): LanguageSupport {
  return new LanguageSupport(plantumlLanguage, [
    plantumlLanguage.data.of({ autocomplete: completeFromList(COMPLETIONS) }),
  ]);
}
