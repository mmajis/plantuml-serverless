package com.nitor.plantuml.contract;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * A Lambda proxy integration response, as API Gateway reads it. Header lookup is
 * case-insensitive, like HTTP.
 */
final class ApiResponse {

    final int statusCode;
    final Map<String, String> headers;
    final String rawBody;
    final boolean isBase64Encoded;

    private ApiResponse(int statusCode, Map<String, String> headers, String rawBody, boolean isBase64Encoded) {
        this.statusCode = statusCode;
        this.headers = headers;
        this.rawBody = rawBody;
        this.isBase64Encoded = isBase64Encoded;
    }

    static ApiResponse parse(String json) {
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        // API Gateway accepts the status code as a JSON number or string.
        int statusCode = Integer.parseInt(object.get("statusCode").getAsString());
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        JsonElement headerElement = object.get("headers");
        if (headerElement != null && headerElement.isJsonObject()) {
            headerElement.getAsJsonObject().entrySet()
                    .forEach(e -> headers.put(e.getKey(), e.getValue().getAsString()));
        }
        JsonElement bodyElement = object.get("body");
        String body = bodyElement == null || bodyElement.isJsonNull() ? null : bodyElement.getAsString();
        JsonElement base64Element = object.get("isBase64Encoded");
        boolean base64 = base64Element != null && !base64Element.isJsonNull() && base64Element.getAsBoolean();
        return new ApiResponse(statusCode, headers, body, base64);
    }

    Optional<String> header(String name) {
        return Optional.ofNullable(headers.get(name));
    }

    /** The response body as the HTTP client receives it. */
    byte[] bodyBytes() {
        if (rawBody == null) {
            return new byte[0];
        }
        return isBase64Encoded ? Base64.getDecoder().decode(rawBody) : rawBody.getBytes(StandardCharsets.UTF_8);
    }

    String bodyText() {
        return new String(bodyBytes(), StandardCharsets.UTF_8);
    }

    JsonObject bodyJson() {
        return JsonParser.parseString(bodyText()).getAsJsonObject();
    }

    @Override
    public String toString() {
        return "ApiResponse{statusCode=" + statusCode + ", headers=" + headers + ", isBase64Encoded="
                + isBase64Encoded + "}";
    }
}
