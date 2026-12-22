#!/usr/bin/env python3
"""Smoke test for the Lambda container image.

Starts the image once per handler with the Lambda Runtime Interface Emulator that the
AWS base image ships with, sends it an API Gateway proxy event and checks the response.
It also checks that %getenv cannot read a secret from the function's environment, that
logs come out as JSON when Lambda asks for that format, and that text is measured with the
fonts set in lambdacontainer/fonts.conf.

Usage: scripts/smoke-test.py [image]     (default image: plantuml-serverless:local)
Needs Docker and Python 3, nothing else.
"""
import base64
import json
import re
import subprocess
import sys
import time
import urllib.request
import zlib

IMAGE = sys.argv[1] if len(sys.argv) > 1 else "plantuml-serverless:local"
IMAGE_REVISION = subprocess.check_output(
    ["docker", "run", "--rm", "--entrypoint", "cat", IMAGE, "/var/task/image-revision"], text=True).strip()
CANARY = "canary-secret-in-container"
BASE_PORT = 9100

PLANTUML_ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-_"
BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"


def encode(source):
    """PlantUML text encoding: raw deflate, then base64 with PlantUML's alphabet."""
    compressor = zlib.compressobj(9, zlib.DEFLATED, -15)
    data = compressor.compress(source.encode()) + compressor.flush()
    b64 = base64.b64encode(data).decode().rstrip("=")
    return b64.translate(str.maketrans(BASE64_ALPHABET, PLANTUML_ALPHABET))


def api_event(route, source):
    """API Gateway REST proxy event, as the PlantUMLAPI stage (named plantuml) sends it."""
    event = {
        "resource": "/",
        "path": "/",
        "httpMethod": "GET",
        "headers": {"Accept": "*/*"},
        "queryStringParameters": None,
        "pathParameters": None,
        "requestContext": {"path": "/plantuml/", "stage": "plantuml"},
        "body": None,
        "isBase64Encoded": False,
    }
    if route:
        encoded = encode(source)
        event["resource"] = "/%s/{encodedUml}" % route
        event["path"] = "/%s/%s" % (route, encoded)
        event["pathParameters"] = {"encodedUml": encoded}
        event["requestContext"]["path"] = "/plantuml/%s/%s" % (route, encoded)
    return event


def invoke(port, event):
    url = "http://127.0.0.1:%d/2015-03-31/functions/function/invocations" % port
    request = urllib.request.Request(url, data=json.dumps(event).encode(), method="POST")
    with urllib.request.urlopen(request, timeout=120) as response:
        return json.loads(response.read())


def invoke_when_ready(port, event):
    last_error = None
    for _ in range(30):
        try:
            started = time.time()
            return invoke(port, event), time.time() - started
        except OSError as error:
            last_error = error
            time.sleep(1)
    raise RuntimeError("container did not answer: %s" % last_error)


SEQUENCE = "@startuml\nBob -> Alice : hi\n@enduml"
CLASSES = "@startuml\nclass Foo\nclass Bar\nFoo --> Bar\n@enduml"
C4 = ('@startuml\n!include <C4/C4_Container>\nPerson(u, "User")\nSystem(s, "Sys")\n'
      'Rel(u, s, "uses")\n@enduml')
GETENV = '@startuml\nBob -> Alice : [%%getenv("AWS_SECRET_ACCESS_KEY")]\n@enduml'.replace("%%", "%")
FONTS = '@startuml\nBob -> Alice : plain **bold** //italic// ""mono""\n@enduml'
MATH = "@startmath\nx^2+\\sqrt{y}\n@endmath"

SVG = "image/svg+xml;charset=UTF-8"
TEXT = "text/plain;charset=UTF-8"

# Width of each word in em. The first three are Helvetica's, which Arial and Liberation Sans share.
# The last is Source Code Pro's; DejaVu Sans Mono, for example, would give 2.408.
WORD_WIDTHS = {"plain": 2.112, "bold": 2.111, "italic": 2.000, "mono": 2.400}

# handler, route, diagram source, expected status, expected Content-Type, extra environment
CASES = [
    ("UIHandler", None, None, 200, "text/html", {}),
    ("UmlHandler", "uml", SEQUENCE, 200, "text/html", {}),
    ("PngHandler", "png", CLASSES, 200, "image/png", {}),
    ("SvgHandler", "svg", C4, 200, SVG, {}),
    ("TxtHandler", "txt", "@startuml\nclass Foo\nFoo --> Foo\n@enduml", 200, TEXT, {}),
    ("MapHandler", "map", SEQUENCE, 200, TEXT, {}),
    ("SyntaxHandler", "check", SEQUENCE, 200, "application/json", {}),
    ("SvgHandler", "svg", GETENV, 200, SVG, {}),
    ("SvgHandler", "svg", FONTS, 200, SVG, {}),
    # Diagrams that do not start with @startuml keep the 422 status (decision D4).
    ("PngHandler", "png", MATH, 422, "image/png", {}),
    # The same JSON log format and level settings that template.yml gives every function.
    ("SvgHandler", "svg", SEQUENCE, 200, SVG,
     {"AWS_LAMBDA_LOG_FORMAT": "JSON", "AWS_LAMBDA_LOG_LEVEL": "DEBUG"}),
]


def font_problems(svg):
    problems = []
    for word, want in WORD_WIDTHS.items():
        match = re.search(r'<text ([^>]*)>%s</text>' % word, svg)
        attributes = dict(re.findall(r'([\w-]+)="([^"]*)"', match.group(1))) if match else {}
        if "textLength" not in attributes:
            problems.append('no measured text "%s"' % word)
            continue
        width = float(attributes["textLength"]) / float(attributes["font-size"])
        if abs(width - want) > 0.005:
            problems.append('"%s" is %.3f em wide, wanted %.3f: not the expected font' % (word, width, want))
    return problems


def json_debug_lines(logs):
    lines = []
    for line in logs.splitlines():
        try:
            record = json.loads(line)
        except ValueError:
            continue
        if isinstance(record, dict) and record.get("level") == "DEBUG":
            lines.append(record)
    return lines


def run_case(port, handler, route, source, want_status, want_type, env):
    command = ["docker", "run", "-d", "--rm", "-p", "127.0.0.1:%d:8080" % port,
               "-e", "AWS_SECRET_ACCESS_KEY=" + CANARY]
    for name, value in env.items():
        command += ["-e", "%s=%s" % (name, value)]
    command += [IMAGE, "com.nitor.plantuml.lambda.%s::handleRequest" % handler]
    container = subprocess.check_output(command, text=True).strip()
    try:
        response, seconds = invoke_when_ready(port, api_event(route, source))
        status = int(response.get("statusCode", 0))
        content_type = (response.get("headers") or {}).get("Content-Type")
        body = response.get("body") or ""
        body = base64.b64decode(body) if response.get("isBase64Encoded") else body.encode()

        problems = []
        if status != want_status:
            problems.append("status %s, wanted %s" % (status, want_status))
        if content_type != want_type:
            problems.append("Content-Type %s, wanted %s" % (content_type, want_type))
        if not body:
            problems.append("empty body")
        if handler in ("UIHandler", "UmlHandler"):
            policy = (response.get("headers") or {}).get("Content-Security-Policy", "")
            if "script-src 'sha256-" not in policy:
                problems.append("editor page without its hash-based Content-Security-Policy")
        if source == FONTS:
            problems += font_problems(body.decode())
        if handler in ("PngHandler", "SvgHandler") and status == 200:
            if IMAGE_REVISION not in (response.get("headers") or {}).get("ETag", ""):
                problems.append("ETag without the image revision")
        if CANARY.encode() in body:
            problems.append("secret from the environment leaked into the response")

        logs = subprocess.run(["docker", "logs", container], capture_output=True, text=True)
        logs = logs.stdout + logs.stderr
        if env.get("AWS_LAMBDA_LOG_FORMAT") == "JSON" and not json_debug_lines(logs):
            problems.append("no JSON DEBUG log line in the container output")

        label = "%-13s %-6s" % (handler, route or "/")
        if problems:
            print("FAIL %s %s" % (label, "; ".join(problems)))
            print(logs[-2000:])
            return False
        print("OK   %s status=%s bytes=%d first-invoke=%.1fs%s" % (
            label, status, len(body), seconds, " (JSON logs)" if env else ""))
        return True
    finally:
        subprocess.run(["docker", "rm", "-f", container], capture_output=True)


def main():
    results = [run_case(BASE_PORT + i, *case) for i, case in enumerate(CASES, start=1)]
    failed = results.count(False)
    print("%d of %d cases passed" % (len(results) - failed, len(results)))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
