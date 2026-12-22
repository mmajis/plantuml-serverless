package com.nitor.plantuml.contract;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Math and LaTeX rendering, which uses the jlatexmath copy bundled in the PlantUML jar. */
class MathTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "@startmath\nx^2 + \\sqrt{y} + \\int_0^1 f(x) dx\n@endmath",
            "@startlatex\n\\alpha \\cdot \\beta\n@endlatex",
            "@startuml\nBob -> Alice : <math>x^2</math> and <latex>\\alpha</latex>\n@enduml"})
    void rendersMathAsPngAndSvg(String source) {
        ApiResponse png = Lambda.get("png", source);
        ApiResponse svg = Lambda.get("svg", source);

        // @startmath/@startlatex are reported as 422 by the syntax check (decision D4), but the
        // image is still rendered.
        int expectedStatus = source.startsWith("@startuml") ? 200 : 422;
        assertEquals(expectedStatus, png.statusCode);
        assertEquals(expectedStatus, svg.statusCode);
        RenderContractTest.assertPng(png.bodyBytes());
        RenderContractTest.assertSvg(svg.bodyBytes());
    }
}
