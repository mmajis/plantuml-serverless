#!/usr/bin/env python3
"""Checks a running PlantUML Serverless API over HTTP, the way clients see it.

Run it right after a deployment: the first request to each route then hits a cold function,
so the timings show cold start latency, followed by warm requests.

It checks status codes, content types, binary responses (PNG through API Gateway), the
security headers, gzip and ETag handling of the editor page, error responses, and that a
diagram cannot read the function's environment (%getenv).

Usage: scripts/api-check.py BASE_URL
  BASE_URL is the stage URL, for example https://abc123.execute-api.eu-north-1.amazonaws.com/plantuml
  (the ApiUrl output of the stack), the custom domain, for example https://plantuml.myexample.com
  (CustomDomainUrl), or http://localhost:8787/plantuml for the local API server.
With GITHUB_STEP_SUMMARY set, it also writes the results there as Markdown.
Needs Python 3 only.
"""
import base64
import gzip
import json
import os
import socket
import ssl
import statistics
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.dom.minidom
import zlib

PLANTUML_ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-_"
BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

SEQUENCE = "@startuml\nBob -> Alice : hello\n@enduml"
CLASSES = "@startuml\nclass Foo\nclass Bar\nFoo --> Bar\n@enduml"
C4 = ('@startuml\n!include <C4/C4_Container>\nPerson(u, "User")\nSystem(s, "Sys")\n'
      'Rel(u, s, "uses")\n@enduml')
SYNTAX_ERROR = "@startuml\nBob -> Alice : hello\nthis is not plantuml\n@enduml"
# Over the 512 KiB decoded limit, but only about a kilobyte in the URL
TOO_LARGE = "@startuml\n' " + "a" * 600_000 + "\n@enduml"
GETENV = '@startuml\nBob -> Alice : [%getenv("PATH")]\n@enduml'


def encode(source):
    """PlantUML text encoding: raw deflate, then base64 with PlantUML's alphabet."""
    compressor = zlib.compressobj(9, zlib.DEFLATED, -15)
    data = compressor.compress(source.encode()) + compressor.flush()
    b64 = base64.b64encode(data).decode().rstrip("=")
    return b64.translate(str.maketrans(BASE64_ALPHABET, PLANTUML_ALPHABET))


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


OPENER = urllib.request.build_opener(NoRedirect)


def get(url, headers=None):
    """Returns (status, headers with lower-case names, body bytes, seconds)."""
    request = urllib.request.Request(url, headers={"User-Agent": "plantuml-serverless-api-check", **(headers or {})})
    started = time.time()
    try:
        with OPENER.open(request, timeout=60) as response:
            status, raw_headers, body = response.status, response.headers, response.read()
    except urllib.error.HTTPError as error:
        status, raw_headers, body = error.code, error.headers, error.read()
    seconds = time.time() - started
    return status, {name.lower(): value for name, value in raw_headers.items()}, body, seconds


# API Gateway answers 403 with this error type for routes it does not know. Right after a deployment
# an edge-optimized API gives it for every route for a few seconds, before the stage has propagated.
NOT_YET_ROUTED = "MissingAuthenticationTokenException"
# ... and with this one for a custom domain that is not mapped to a stage yet.
NOT_YET_MAPPED = "ForbiddenException"
PROPAGATION_WAIT = 90
DOMAIN_WAIT = 300
DOMAIN_STREAK = 15
HOSTNAME_MISMATCH = 62  # OpenSSL's X509_V_ERR_HOSTNAME_MISMATCH


def domain_not_ready(error):
    """Whether a new custom domain can fail like this at first: its name does not resolve yet, or
    API Gateway still answers with its own certificate."""
    reason = error.reason
    return isinstance(reason, socket.gaierror) or (
        isinstance(reason, ssl.SSLCertVerificationError) and reason.verify_code == HOSTNAME_MISMATCH)


def get_when_ready(url, headers=None, not_ready=(NOT_YET_ROUTED, NOT_YET_MAPPED)):
    """Like get(), but waits out API Gateway's propagation after a deployment. The retried
    requests never reach a function, so the first answer that does still shows a cold start."""
    deadline = time.time() + PROPAGATION_WAIT
    while True:
        try:
            status, response_headers, body, seconds = get(url, headers)
            if status != 403 or response_headers.get("x-amzn-errortype") not in not_ready or time.time() > deadline:
                return status, response_headers, body, seconds
        except urllib.error.URLError as error:
            if not domain_not_ready(error) or time.time() > deadline:
                raise
        time.sleep(3)


def wait_for_custom_domain(base):
    """Waits until a custom domain answers DOMAIN_STREAK times in a row. A new domain reaches API
    Gateway's servers one by one, so a good answer can be followed by a bad one from another server.
    The requests never reach a function."""
    deadline = time.time() + DOMAIN_WAIT
    streak, problem = 0, None
    while streak < DOMAIN_STREAK:
        if time.time() > deadline:
            sys.exit("%s is not ready after %d s: %s" % (base, DOMAIN_WAIT, problem))
        try:
            _, response_headers, _, _ = get(base + "/no-such-route")
            ready = response_headers.get("x-amzn-errortype") != NOT_YET_MAPPED
            if not ready:
                problem = "403 " + NOT_YET_MAPPED
        except urllib.error.URLError as error:
            if not domain_not_ready(error):
                raise
            ready, problem = False, error.reason
        if not ready:
            print("Waiting for the custom domain: %s" % problem, flush=True)
        streak = streak + 1 if ready else 0
        time.sleep(1 if ready else 3)


def network_baseline(base):
    """Median time of a request that API Gateway answers itself, without a function: the network
    and gateway part of every timing below. Locally, an unknown route answers the same way."""
    times = [get_when_ready(base + "/no-such-route", not_ready=(NOT_YET_MAPPED,))[3] for _ in range(5)]
    return statistics.median(times)


class Checker:
    def __init__(self, base):
        self.base = base.rstrip("/")
        self.results = []  # (name, ok, detail, seconds)
        self.baseline = 0.0

    def check(self, name, path, want_status, checks=(), headers=None):
        status, response_headers, body, seconds = get_when_ready(self.base + path, headers)
        problems = []
        if status != want_status:
            problems.append("status %s, wanted %s" % (status, want_status))
        for check in checks:
            try:
                problem = check(response_headers, body)
            except Exception as error:  # a check that cannot even parse the response
                problem = "%s: %s" % (type(error).__name__, error)
            if problem:
                problems.append(problem)
        self.results.append((name, not problems, "; ".join(problems), seconds))
        print("%s %-34s %6.0f ms  %s" % ("OK  " if not problems else "FAIL", name, seconds * 1000, "; ".join(problems)),
              flush=True)
        return status, response_headers, body

    def ok(self):
        return all(ok for _, ok, _, _ in self.results)


def header(name, contains):
    return lambda h, b: None if contains in h.get(name, "") else "%s is %r, wanted it to contain %r" % (
        name, h.get(name), contains)


def content_type(value):
    return header("content-type", value)


def png(h, b):
    return None if b.startswith(b"\x89PNG\r\n\x1a\n") else "body is not a PNG (binary media type broken?)"


def svg(h, b):
    document = xml.dom.minidom.parseString(b)
    return None if document.documentElement.tagName == "svg" else "body is not an SVG document"


def json_body(*keys):
    def check(h, b):
        data = json.loads(b)
        missing = [key for key in keys if key not in data]
        return "JSON without %s" % ", ".join(missing) if missing else None
    return check


def no_environment(h, b):
    text = b.decode("utf-8", "replace")
    if "/usr" in text or "/bin" in text:
        return "%getenv returned the environment"
    return None if "[]" in text else "expected an empty value between the brackets"


def gzipped_page(h, b):
    if h.get("content-encoding") != "gzip":
        return "Content-Encoding is %r, wanted gzip" % h.get("content-encoding")
    return None if b"<!doctype html>" in gzip.decompress(b).lower() else "gzipped body is not the editor page"


def has_etag(h, b):
    return None if h.get("etag") else "no ETag"


NOSNIFF = header("x-content-type-options", "nosniff")
EDITOR_CSP = header("content-security-policy", "script-src 'sha256-")
NO_FRAMES = header("x-frame-options", "DENY")
CORS = header("access-control-allow-origin", "*")
SVG_CSP = header("content-security-policy", "default-src 'none'")
HTML = content_type("text/html")


def run(base):
    checker = Checker(base)
    seq, classes = encode(SEQUENCE), encode(CLASSES)

    url = urllib.parse.urlsplit(checker.base)
    if url.scheme == "https" and not url.path:
        wait_for_custom_domain(checker.base)
    baseline = network_baseline(checker.base)
    checker.baseline = baseline
    print("Network baseline (a request the gateway answers without a function): %.0f ms" % (baseline * 1000))
    print("First request per route (cold right after a deployment):")
    # At the root of a custom domain there is no path to add the slash to.
    if url.path:
        checker.check("GET / without trailing slash", "", 301, [header("location", url.path + "/")])
    _, page_headers, _ = checker.check("GET / (editor page, gzip)", "/", 200,
                                       [HTML, EDITOR_CSP, NO_FRAMES, NOSNIFF, gzipped_page, header("etag", "ui-")],
                                       {"Accept-Encoding": "gzip"})
    checker.check("GET /uml/{diagram}", "/uml/" + seq, 200, [HTML, EDITOR_CSP, NO_FRAMES])
    _, svg_headers, _ = checker.check("GET /svg/{diagram}", "/svg/" + seq, 200,
                                      [content_type("image/svg+xml"), svg, SVG_CSP, NOSNIFF, CORS, has_etag])
    checker.check("GET /png/{diagram}", "/png/" + classes, 200, [content_type("image/png"), png, NOSNIFF])
    checker.check("GET /img/{diagram}", "/img/" + classes, 200, [content_type("image/png"), png])
    checker.check("GET /txt/{diagram}", "/txt/" + seq, 200, [content_type("text/plain")])
    checker.check("GET /map/{diagram}", "/map/" + seq, 200, [content_type("text/plain")])
    checker.check("GET /check/{diagram}", "/check/" + seq, 200,
                  [content_type("application/json"), json_body("isError", "diagramType")])

    print("Behaviour:")
    checker.check("C4 from the standard library", "/svg/" + encode(C4), 200, [svg])
    checker.check("syntax error gives 422", "/svg/" + encode(SYNTAX_ERROR), 422, [svg])
    checker.check("syntax error in /check", "/check/" + encode(SYNTAX_ERROR), 422,
                  [json_body("isError", "errorLocation", "errors")])
    checker.check("input over the size limit gives 400", "/svg/" + encode(TOO_LARGE), 400, [content_type("application/json")])
    checker.check("%getenv cannot read the environment", "/txt/" + encode(GETENV), 200, [no_environment])
    if page_headers.get("etag"):
        checker.check("editor page 304 on matching ETag", "/", 304, headers={"If-None-Match": page_headers["etag"]})
    if svg_headers.get("etag"):
        checker.check("diagram 304 on matching ETag", "/svg/" + seq, 304, headers={"If-None-Match": svg_headers["etag"]})

    print("Warm requests:")
    warm = []
    for i in range(10):
        status, _, _, seconds = get_when_ready("%s/svg/%s" % (checker.base, encode(SEQUENCE + "\n' %d %f" % (i, time.time()))))
        if status == 200:
            warm.append(seconds)
    if warm:
        print("svg, 10 new diagrams: median %.0f ms, max %.0f ms (baseline %.0f ms)"
              % (statistics.median(warm) * 1000, max(warm) * 1000, baseline * 1000))
    return checker, warm


def write_summary(checker, warm):
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    if not path:
        return
    lines = ["## API check", "",
             "Network baseline (a request the gateway answers without a function): %.0f ms. "
             "Every time below includes it." % (checker.baseline * 1000), "",
             "| Check | Result | Time |", "|---|---|---|"]
    for name, ok, detail, seconds in checker.results:
        lines.append("| %s | %s | %.0f ms |" % (name, "OK" if ok else "FAIL: " + detail, seconds * 1000))
    if warm:
        lines += ["", "Warm `/svg` requests (10 new diagrams): median %.0f ms, max %.0f ms."
                  % (statistics.median(warm) * 1000, max(warm) * 1000)]
    with open(path, "a", encoding="utf-8") as summary:
        summary.write("\n".join(lines) + "\n")


def main():
    if len(sys.argv) != 2:
        print(__doc__)
        return 2
    checker, warm = run(sys.argv[1])
    write_summary(checker, warm)
    failed = sum(1 for _, ok, _, _ in checker.results if not ok)
    print("%d of %d checks passed" % (len(checker.results) - failed, len(checker.results)))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
