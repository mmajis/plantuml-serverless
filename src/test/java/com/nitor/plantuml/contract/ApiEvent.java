package com.nitor.plantuml.contract;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds API Gateway REST API (v1) Lambda proxy integration events, in the shape API Gateway
 * sends them to the functions defined in template.yml.
 */
final class ApiEvent {

    private static final Gson GSON = new GsonBuilder().serializeNulls().create();

    private String resource;
    private String path;
    private final Map<String, String> headers = new LinkedHashMap<>();
    private final Map<String, String> queryStringParameters = new LinkedHashMap<>();
    private final Map<String, String> pathParameters = new LinkedHashMap<>();

    private ApiEvent() {
    }

    /** An event for a {@code /{route}/{encodedUml}} request, for example route "png". */
    static ApiEvent forDiagram(String route, String encodedUml) {
        ApiEvent event = new ApiEvent();
        event.resource = "/" + route + "/{encodedUml}";
        event.path = "/" + route + "/" + encodedUml;
        event.pathParameters.put("encodedUml", encodedUml);
        return event;
    }

    /** An event for the UI root; {@code path} is the full request path including the stage. */
    static ApiEvent forUi(String path) {
        ApiEvent event = new ApiEvent();
        event.resource = "/";
        event.path = path;
        return event;
    }

    ApiEvent header(String name, String value) {
        headers.put(name, value);
        return this;
    }

    ApiEvent query(String name, String value) {
        queryStringParameters.put(name, value);
        return this;
    }

    String toJson() {
        Map<String, Object> requestContext = new LinkedHashMap<>();
        requestContext.put("resourcePath", resource);
        requestContext.put("httpMethod", "GET");
        requestContext.put("path", path);
        requestContext.put("stage", "plantuml");
        requestContext.put("requestId", "test-request-id");

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("resource", resource);
        event.put("path", path);
        event.put("httpMethod", "GET");
        event.put("headers", headers.isEmpty() ? null : headers);
        event.put("multiValueHeaders", null);
        event.put("queryStringParameters", queryStringParameters.isEmpty() ? null : queryStringParameters);
        event.put("multiValueQueryStringParameters", null);
        event.put("pathParameters", pathParameters.isEmpty() ? null : pathParameters);
        event.put("stageVariables", null);
        event.put("requestContext", requestContext);
        event.put("body", null);
        event.put("isBase64Encoded", false);
        return GSON.toJson(event);
    }
}
