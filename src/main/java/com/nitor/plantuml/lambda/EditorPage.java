package com.nitor.plantuml.lambda;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import java.util.zip.GZIPOutputStream;

/**
 * The editor page built from ui/ (a single HTML file with inline script and style) and its
 * Content-Security-Policy. The build records the hashes of the inline script and style in
 * csp-hashes.json, so the policy allows exactly that code and nothing else.
 * Loaded once per Lambda instance.
 */
final class EditorPage {

    static final String HTML_RESOURCE = "/ui/index.html";
    static final String HASHES_RESOURCE = "/ui/csp-hashes.json";

    private static volatile EditorPage instance;

    private final String html;
    private final byte[] gzipped;
    private final String version;
    private final String contentSecurityPolicy;

    private EditorPage(String html, JsonObject hashes) {
        this.html = html;
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        this.gzipped = gzip(bytes);
        this.version = HexFormat.of().formatHex(sha256(bytes), 0, 8);
        this.contentSecurityPolicy = String.join("; ",
                "default-src 'none'",
                "script-src " + sources(hashes, "script"),
                "style-src " + sources(hashes, "style"),
                // Style attributes (not <style> elements): the browser's own contenteditable editing
                // writes inline styles when it merges highlighted lines in the editor. Scripts stay
                // hash-only, and the page never inserts markup from the outside.
                "style-src-attr 'unsafe-inline'",
                // diagrams are fetched from the API routes and shown through blob: URLs
                "img-src 'self' blob: data:",
                "connect-src 'self'",
                "form-action 'none'",
                "frame-ancestors 'none'",
                "base-uri 'none'",
                "object-src 'none'");
    }

    static EditorPage get() throws IOException {
        EditorPage page = instance;
        if (page == null) {
            synchronized (EditorPage.class) {
                page = instance;
                if (page == null) {
                    String html = new String(read(HTML_RESOURCE), StandardCharsets.UTF_8);
                    JsonObject hashes = JsonParser.parseString(new String(read(HASHES_RESOURCE), StandardCharsets.UTF_8))
                            .getAsJsonObject();
                    page = new EditorPage(html, hashes);
                    instance = page;
                }
            }
        }
        return page;
    }

    String html() {
        return html;
    }

    byte[] gzipped() {
        return gzipped.clone();
    }

    /** Short hash of the page, changes with every UI build. */
    String version() {
        return version;
    }

    String contentSecurityPolicy() {
        return contentSecurityPolicy;
    }

    private static String sources(JsonObject hashes, String kind) {
        String sources = StreamSupport.stream(hashes.getAsJsonArray(kind).spliterator(), false)
                .map(hash -> "'" + hash.getAsString() + "'")
                .collect(Collectors.joining(" "));
        return sources.isEmpty() ? "'none'" : sources;
    }

    private static byte[] read(String resource) throws IOException {
        try (InputStream in = EditorPage.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("Missing resource " + resource + ". Build the UI: ./mvnw package");
            }
            return in.readAllBytes();
        }
    }

    private static byte[] gzip(byte[] bytes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(bytes.length / 3);
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
