package com.nitor.plantuml.contract;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of /check: a JSON syntax check result
 * {@code {"isError": bool, "errors": [string], "diagramType": string, "errorLocation": string}}.
 */
class CheckContractTest {

    private static final Set<String> FIELDS = Set.of("isError", "errors", "diagramType", "errorLocation");

    @Test
    void validSequenceDiagram() {
        ApiResponse response = Lambda.get("check", Diagrams.SEQUENCE);

        assertEquals(200, response.statusCode, response::toString);
        assertJsonHeaders(response);
        JsonObject json = assertShape(response);
        assertFalse(json.get("isError").getAsBoolean());
        assertEquals(0, json.getAsJsonArray("errors").size());
        assertEquals("SEQUENCE", json.get("diagramType").getAsString());
        assertEquals("-1", json.get("errorLocation").getAsString());
    }

    @Test
    void validClassDiagram() {
        JsonObject json = assertShape(Lambda.get("check", Diagrams.CLASS));

        assertFalse(json.get("isError").getAsBoolean());
        assertEquals("CLASS", json.get("diagramType").getAsString());
    }

    @Test
    void sourceWithoutStartAndEndIsWrapped() {
        ApiResponse response = Lambda.get("check", Diagrams.SEQUENCE_WITHOUT_START_END);

        assertEquals(200, response.statusCode);
        assertEquals("SEQUENCE", assertShape(response).get("diagramType").getAsString());
    }

    @Test
    void syntaxErrorReturns422WithLocation() {
        ApiResponse response = Lambda.get("check", Diagrams.SYNTAX_ERROR);

        assertEquals(422, response.statusCode);
        assertJsonHeaders(response);
        JsonObject json = assertShape(response);
        assertTrue(json.get("isError").getAsBoolean());
        assertTrue(json.getAsJsonArray("errors").size() > 0);
        assertEquals("1", json.get("errorLocation").getAsString(), "the line of the error, counted from 0");
    }

    /** Decision D4: valid non-@startuml diagrams keep getting 422 for now. */
    @Test
    void nonUmlDiagramReturns422() {
        ApiResponse response = Lambda.get("check", Diagrams.MINDMAP);

        assertEquals(422, response.statusCode);
        JsonObject json = assertShape(response);
        assertTrue(json.get("isError").getAsBoolean());
        assertEquals("UNKNOWN", json.get("diagramType").getAsString());
    }

    @Test
    void undecodableSourceReturns400WithCheckResult() {
        ApiResponse response = Lambda.invoke("check", ApiEvent.forDiagram("check", "%zz"));

        assertEquals(400, response.statusCode);
        assertJsonHeaders(response);
        JsonObject json = assertShape(response);
        assertTrue(json.get("isError").getAsBoolean());
        assertEquals("UNKNOWN", json.get("diagramType").getAsString());
    }

    @Test
    void checkResultsAreNotCached() {
        ApiResponse response = Lambda.get("check", Diagrams.SEQUENCE);

        assertFalse(response.header("ETag").isPresent());
        assertFalse(response.header("Cache-Control").isPresent());
    }

    private static void assertJsonHeaders(ApiResponse response) {
        assertEquals("application/json", response.header("Content-Type").orElse(null));
        assertEquals("*", response.header("Access-Control-Allow-Origin").orElse(null));
    }

    private static JsonObject assertShape(ApiResponse response) {
        JsonObject json = response.bodyJson();
        assertEquals(FIELDS, new TreeSet<>(json.keySet()), json::toString);
        assertTrue(json.get("isError").getAsJsonPrimitive().isBoolean());
        assertTrue(json.get("errors").isJsonArray());
        json.getAsJsonArray("errors").forEach(e -> assertTrue(e.getAsJsonPrimitive().isString()));
        assertTrue(json.get("diagramType").getAsJsonPrimitive().isString());
        assertTrue(json.get("errorLocation").getAsJsonPrimitive().isString());
        return json;
    }
}
