package com.nitor.plantuml.contract;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Diagram types that need a graph layout engine. The deployment has no Graphviz binary; every
 * diagram uses PlantUML's built-in Smetana engine (decision D3). Without it, class diagrams fail
 * on /txt and other types render a "Graphviz not found" error image.
 */
class LayoutTest {

    static Stream<Arguments> diagrams() {
        return Stream.of(
                Arguments.of("class", Diagrams.CLASS),
                Arguments.of("component", "@startuml\n[Web] --> [API]\n[API] --> [Database]\n@enduml"),
                Arguments.of("state", "@startuml\n[*] --> Idle\nIdle --> Running : start\nRunning --> [*]\n@enduml"),
                Arguments.of("use case", "@startuml\nactor User\nUser --> (Render diagram)\n@enduml"),
                Arguments.of("object", "@startuml\nobject order\nobject customer\norder --> customer\n@enduml"),
                Arguments.of("deployment", "@startuml\nnode server {\n  artifact app\n}\ndatabase db\napp --> db\n@enduml"),
                Arguments.of("C4", "@startuml\n!include <C4/C4_Container>\nPerson(user, \"User\")\n"
                        + "System(app, \"App\")\nRel(user, app, \"Uses\")\n@enduml"),
                // Users can still pick ELK, the other layout engine bundled in PlantUML.
                Arguments.of("class with ELK layout", "@startuml\n!pragma layout elk\nclass Foo\nclass Bar\nFoo --> Bar\n@enduml"));
    }

    @ParameterizedTest(name = "{0} as SVG")
    @MethodSource("diagrams")
    void rendersSvgWithoutGraphviz(String name, String source) {
        ApiResponse response = Lambda.get("svg", source);

        assertEquals(200, response.statusCode, response.bodyText());
        RenderContractTest.assertSvg(response.bodyBytes());
        assertFalse(response.bodyText().contains("Graphviz"), "rendered a Graphviz error instead of the diagram");
        assertFalse(response.bodyText().contains("Dot executable"), "rendered a Graphviz error instead of the diagram");
    }

    @ParameterizedTest(name = "{0} as PNG")
    @MethodSource("diagrams")
    void rendersPngWithoutGraphviz(String name, String source) {
        ApiResponse response = Lambda.get("png", source);

        assertEquals(200, response.statusCode);
        RenderContractTest.assertPng(response.bodyBytes());
    }

    @ParameterizedTest(name = "{0} as text")
    @MethodSource("diagrams")
    void rendersTextWithoutGraphviz(String name, String source) {
        ApiResponse response = Lambda.get("txt", source);

        assertEquals(200, response.statusCode, response.bodyText());
        RenderContractTest.assertText(response.bodyBytes());
    }
}
