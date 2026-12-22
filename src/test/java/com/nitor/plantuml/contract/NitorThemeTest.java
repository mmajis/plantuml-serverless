package com.nitor.plantuml.contract;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The nitor and nitor-dark themes in src/main/resources/themes, loaded inside the sandbox. */
class NitorThemeTest {

    private static final Map<String, String> BACKGROUNDS = Map.of("nitor", "#F5F5F5", "nitor-dark", "#0B0B0B");

    /** Diagram bodies: start tag, content, end tag. The theme goes after the start tag. */
    private static final Map<String, String[]> DIAGRAMS = Map.ofEntries(
            diagram("sequence", "uml", "actor A\nA -> B ++ : hi\nB --> A --\nalt x\nA -> B\nend\nnote left: note"),
            diagram("class", "uml", "abstract class Foo {\n -a: int\n +b()\n}\nenum E\nFoo --> E"),
            diagram("activity", "uml", "start\nif (ok?) then (yes)\n:Do it;\nendif\nstop"),
            diagram("component", "uml", "package P {\n [Web]\n}\ndatabase Db\n[Web] --> Db"),
            diagram("state", "uml", "[*] --> Idle\nstate Busy {\n [*] --> Working\n}\nIdle --> Busy"),
            diagram("use case", "uml", "actor User\nUser --> (Render)"),
            diagram("timing", "uml", "concise \"User\" as U\n@0\nU is Idle\n@100\nU is Busy"),
            diagram("C4", "uml", "!include <C4/C4_Container>\nPerson(u, \"User\")\nSystem(s, \"App\")\nRel(u, s, \"Uses\")"),
            diagram("mind map", "mindmap", "* Root\n** Leaf"),
            diagram("WBS", "wbs", "* Root\n** Leaf"),
            diagram("Gantt", "gantt", "[Task] requires 5 days\n[Done] happens at [Task]'s end"),
            diagram("JSON", "json", "{\"a\": [1, 2]}"));

    private static Map.Entry<String, String[]> diagram(String name, String type, String body) {
        return Map.entry(name, new String[] {type, body});
    }

    static Stream<Arguments> themedDiagrams() {
        return BACKGROUNDS.keySet().stream().flatMap(theme ->
                DIAGRAMS.keySet().stream().map(name -> Arguments.of(theme, name)));
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("themedDiagrams")
    void rendersEveryDiagramTypeOnTheBrandBackground(String theme, String name) {
        String type = DIAGRAMS.get(name)[0];
        String start = "@start" + type + "\n";
        String rest = DIAGRAMS.get(name)[1] + "\n@end" + type;
        ApiResponse plain = Lambda.get("svg", start + rest);
        ApiResponse response = Lambda.get("svg", start + "!theme " + theme + "\n" + rest);

        // Types other than @startuml are reported as 422 by the syntax check (decision D4), with the
        // image still rendered. The theme must not change the status either way.
        assertEquals(type.equals("uml") ? 200 : 422, plain.statusCode);
        assertEquals(plain.statusCode, response.statusCode, response.bodyText());
        RenderContractTest.assertSvg(response.bodyBytes());
        assertFalse(response.bodyText().contains("Syntax Error"), "rendered an error image");
        assertTrue(response.bodyText().contains("background:" + BACKGROUNDS.get(theme)),
                "expected the background " + BACKGROUNDS.get(theme));
    }

    @Test
    void c4UsesTheThemeColoursInsteadOfItsBlues() {
        String svg = svg("!theme nitor\n!include <C4/C4_Container>\nPerson(u, \"User\")\nSystem(s, \"App\")\n"
                + "Container(c, \"Api\", \"Java\")\nRel(u, s, \"Uses\")");

        for (String blue : new String[] {"#08427B", "#1168BD", "#438DD5"}) {
            assertFalse(svg.contains(blue), "C4 default colour " + blue + " is still used");
        }
        assertTrue(svg.contains("fill=\"#323232\""), "a system is dark grey");
    }

    @Test
    void highlightAddsTheRedAccentToOneElement() {
        assertFalse(svg("!theme nitor\n[Web] --> [API]").contains("#F73928"), "red is only used when asked for");
        assertTrue(svg("!theme nitor\n[Web]\n[API] <<highlight>>\n[Web] --> [API]").contains("#F73928"));
    }

    @Test
    void backgroundCanBeTransparent() {
        String svg = svg("!$NITOR_BG = \"transparent\"\n!theme nitor\n[Web] --> [API]");

        assertFalse(svg.contains("background:#F5F5F5"));
    }

    private static String svg(String body) {
        ApiResponse response = Lambda.get("svg", "@startuml\n" + body + "\n@enduml");
        assertEquals(200, response.statusCode, response.bodyText());
        return response.bodyText();
    }
}
