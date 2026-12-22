# plantuml-serverless modernization plan

Status: draft for review, 2026-12-21

Goals:

1. Upgrade to the latest PlantUML (1.2026.10) without changing the public HTTP API.
2. Run PlantUML in a locked-down mode: no environment variable access, no file system access, no outbound URL fetching.
3. Upgrade every dependency to its latest version.
4. Ship with zero known vulnerabilities in dependencies and container images, and keep it that way automatically.
5. Replace the web UI with a new one built from scratch.

The Serverless Application Repository listing is out of scope. It can be added back later if it still makes sense.
(Update, 2026-12-22: `scripts/build-sar.py` now builds a package for it. See the README.)

---

## 1. Current state (what I found)

### Code

- 11 small Java classes. Each Lambda handler parses the raw API Gateway proxy event with `json-simple` and writes the proxy response by hand.
- The handlers are packaged in one container image (Lambda `java:11` base) together with a Graphviz 2.42.3 `dot` binary built from source.
- **There are no tests.**

### Public API (the compatibility contract)

All routes are `GET` under the API Gateway stage. Responses carry `Access-Control-Allow-Origin: *`.

| Path | Handler | Success response | Other responses |
|---|---|---|---|
| `/` | UIHandler | `text/html` editor page | 301 to add a trailing slash |
| `/uml/{encodedUml}` | UmlHandler | `text/html` page showing the decoded source, "Open in editor" button | 304 |
| `/png/{encodedUml}`, `/img/{encodedUml}` | PngHandler | `image/png`, ETag, `Cache-Control: public, max-age=3600` | 304, 400 JSON, 422 with the error image |
| `/svg/{encodedUml}` | SvgHandler | `image/svg+xml;charset=UTF-8` | 304, 400, 422 |
| `/txt/{encodedUml}` | TxtHandler | `text/plain;charset=UTF-8` (UTXT ASCII art) | 304, 400, 422 |
| `/map/{encodedUml}` | MapHandler | `text/plain;charset=UTF-8` (cmapx image map) | 304, 400, 422 |
| `/check/{encodedUml}` | SyntaxHandler | `application/json` `{isError, errors[], diagramType, errorLocation}` | 422 with the same JSON |

Other behaviour clients may rely on:

- A file extension suffix on the encoded string (for example `.png`) is stripped.
- Source that has no `@start...` line is wrapped in `@startuml`/`@enduml`.
- ETag = type + `Version.etag()` + MD5 of the source. Diagrams with `!include http(s)://` get no ETag.
- `?nitorStyle` on `/png` asks for a grid background (see decision D2).

### Security problems

- **PlantUML 1.2021.16**: many published CVEs since then (SSRF, local file read, XSS in SVG output). The default `LEGACY` security profile is active, with no explicit hardening.
- **log4j 1.2.17** through `aws-lambda-java-log4j` 1.0.1: end of life since 2015, with several CVEs (CVE-2019-17571, CVE-2022-23302, -23305, -23307).
- **batik-all 1.14**: CVE-2022-41704, CVE-2022-42890 and others.
- **cxf-rt-frontend-jaxrs 3.5.0**: never imported. It pulls in about 20 transitive jars, some with CVEs.
- **json-simple 1.1.1**: unmaintained, and it pulls `junit:4.10` into the runtime classpath.
- **httpcore 4.4.15**: used only for its `HttpStatus` constants.
- **npm**: both lockfiles report 70 vulnerabilities (10 critical). They come from Serverless Framework v2 and the old UI minifier toolchain.
- **UI**: loads jQuery 2.1.1, Materialize 0.97.6 and Ace 1.2.3 from third-party CDNs, with no Subresource Integrity and no CSP. It also embeds a 1999-era JavaScript deflate implementation.
- **UmlHandler**: builds HTML by string replacement and escapes only `& < >`.
- **PngHandler `nitorStyle`**: shells out to `bg.sh`, which calls ImageMagick. ImageMagick is not installed in the image, so the feature silently does nothing. Temp files in `/tmp` are never deleted.
- **Dockerfile**: downloads the Graphviz source from `www2.graphviz.org` with no checksum check.

### Bugs to fix on the way (no contract change intended)

- `getEtag()` decodes the source before the `try` block. Invalid encodings throw an uncaught `BadRequestException`, so the client gets a 502 from API Gateway instead of the intended 400.
- `SyntaxChecker.checkSyntax()` only understands `@startuml`. Valid `@startmindmap`, `@startgantt` and similar diagrams are reported as errors, so `/png` and friends return **422** for them. See decision D4.
- `UIHandler` throws a `NullPointerException` when `requestContext` is missing (for example in local testing).

### What the PlantUML upgrade breaks

I trial-compiled the current code against 1.2026.10. Only 2 compile errors came up:

- `net.sourceforge.plantuml.LineLocation` moved to `net.sourceforge.plantuml.utils.LineLocation`.
- `SyntaxResult.getUmlDiagramType()` became `getDiagramType()`. A probe shows it still returns the same names (`CLASS`, `SEQUENCE`, ...), so the `diagramType` field in `/check` stays compatible.

`SourceStringReader.outputImage`, `FileFormatOption`, `TranscoderUtil`, `AsciiEncoder` and `Version.etag()` still exist with the same signatures.

### Security behaviour of PlantUML 1.2026.10 (probe results)

| Input | Default (`LEGACY`) | `SANDBOX` |
|---|---|---|
| `%getenv("HOME")`, `%getenv("AWS_SECRET_ACCESS_KEY")` | empty | empty |
| `!include /etc/hostname` | fails | fails |
| `!include https://...` | fails | fails |
| `%file_exists("/etc/passwd")` | 0 | 0 |
| `!include <C4/C4_Container>` (bundled stdlib) | works | works |

The new version is already much stricter by default. We will still pin `SANDBOX` explicitly and test for it, so a future PlantUML default change cannot quietly loosen it.

One note: outside `INSECURE`, `%getenv` can still read variables whose names start with `plantuml` (except `plantuml.security*`). We must never put anything sensitive in a variable with that prefix, and a test will check this.

---

## 2. Decisions needed before starting

| # | Decision | Recommendation |
|---|---|---|
| D1 | ~~Deployment tooling~~ | **Decided: AWS SAM only.** `serverless.yml` and the Serverless Framework npm dependency are removed in Phase 3. |
| D2 | ~~`?nitorStyle`~~ | **Decided: drop support.** The parameter is ignored like any unknown query parameter, so old URLs still return a normal PNG. `bg.sh`, `bg.png` and the process execution are removed. |
| D3 | ~~Layout engine~~ | **Decided: Smetana** (PlantUML's built-in pure Java port of Graphviz). No native `dot` binary in the image. |
| D4 | ~~Status codes~~ | **Decided: keep as is for now.** Valid non-`@startuml` diagrams keep returning 422. The contract tests record the current behaviour. |
| D5 | ~~Java version~~ | Decided: latest LTS everywhere. See section 3, toolchain. |
| D6 | ~~UI hosting~~ | **Decided: keep serving the UI from the UIHandler Lambda at `/`**, as a single self-contained HTML file. |
| D7 | ~~What `/map` returns~~ | **Decided: keep the current response.** Found in Phase 0: `/map` has never returned an image map; it returns PlantUML's one-line diagram description (for example `(2 participants)`). `MapContractTest` keeps it that way. |

---

## 3. Work plan

The order matters: lock down current behaviour with tests first, then change things.

### Toolchain (applies to every phase)

Use the latest long-term supported version of every tool, and pin each one in the repository. Local builds, CI and the container image then all use the same versions.

| Tool | Today | Target (as of 2026-12-21) | Pinned in |
|---|---|---|---|
| Java | 11 (Lambda `java:11`) | **25 LTS** (**done**): Amazon Corretto 25 in Lambda, any JDK 25 locally and in CI | `java.version` / `maven.compiler.release` in `pom.xml`, `maven-enforcer` `requireJavaVersion [25,)`, `.sdkmanrc`, `lambdacontainer/Dockerfile`, CI `setup-java` |
| Maven | whatever is installed, no wrapper | **3.9.16** (**done**; latest stable, Maven 4 is still a release candidate) through Maven Wrapper 3.3.4, with the distribution SHA-256 pinned | `.mvn/wrapper/maven-wrapper.properties`, `requireMavenVersion` |
| Node.js | unpinned (the old build used any `node` on PATH) | **26 LTS** ("Lithium", 26.15.1) (**done**) | `.nvmrc`, `engines.node` in `ui/package.json`, CI `setup-node`, `frontend-maven-plugin` `nodeVersion` |
| npm | unpinned, lockfile v1 | **11.21.3**, the version bundled with Node 26 (npm 12 targets the non-LTS Node line) (**done**) | `packageManager` and `engines.npm` in `ui/package.json`, lockfile v3 |
| Lambda base image | `public.ecr.aws/lambda/java:11` (Amazon Linux 2) | `public.ecr.aws/lambda/java:25` (Amazon Linux 2023), pinned by digest (**done**) | `lambdacontainer/Dockerfile` |
| Graphviz | 2.42.3 (2019) | **Removed.** Smetana layout runs inside PlantUML (D3) | n/a |
| AWS SAM CLI | unpinned | latest release (1.175.0 verified) | `samconfig.toml`, README, CI |
| GitHub Actions | none | latest major of each action, pinned by commit SHA (**done**) | `.github/workflows/*` |
| Maven plugins, npm devDependencies | old or unpinned | latest (**Maven plugins done**, all lifecycle plugins pinned) | `pom.xml`, `ui/package.json` |

Dependabot (Phase 5) keeps all of these current: Maven, npm, the Docker base image digest and GitHub Actions. Changing Node or Java to a newer LTS stays a deliberate change, not an automatic one.

### Phase 0: Safety net (characterization tests) **(done)**

Tests live in `src/test/java/com/nitor/plantuml/contract/`. They call the handlers the way the Lambda runtime does: an API Gateway proxy event in, a proxy response out.

- **Contract tests** (54, all pass on the current code): `RenderContractTest` (/png, /img, /svg, /txt), `MapContractTest`, `CheckContractTest`, `PageContractTest` (/ and /uml) and `RouteTableTest`. They cover:
  - status codes, `Content-Type`, CORS, ETag and Cache-Control, 304 on a matching `If-None-Match` (either header case)
  - `isBase64Encoded`, and the `/check` JSON field names, types and values
  - body type (PNG magic bytes, SVG parses as XML, non-empty text)
  - suffix stripping, automatic `@startuml` wrapping, a source encoded by a third-party client, 422 for syntax errors and for non-`@startuml` diagrams (D4), 400 from `/check` for an undecodable path
  - the trailing-slash redirect on `/`, no markup injection on `/uml`
  - the route-to-handler table, API definition, stage name and binary media types in `template.yml`

  They don't check rendered pixels or SVG content, because those legitimately change between PlantUML versions.
- **Security tests** (`SecurityTest`, 26). Each one plants a unique canary: fake AWS credential environment variables set in the Surefire configuration, temporary files, or a local HTTP server that records requests. The test then checks that the canary never reaches the output and that no request is made. Covered:
  - `%getenv` of AWS credentials, `HOME`, `PATH` and Java system properties
  - `!include`, `!include_many`, `!include_once` and `!includesub` of local files
  - `%load_json` and `%file_exists` on local files, and `<img:>` with a local file
  - `!include*`, `!includeurl`, `%load_json`, `<img:>` and `!theme ... from` with URLs
  - `javascript:` links and markup injection in SVG
  - positive controls: the bundled stdlib (C4) and themes still work
- **Planned fixes** (`PlannedFixesTest`, 8): 400 instead of 502 for an undecodable path on the render routes, and `?nitorStyle` ignored (D2).

**Result on the current code (PlantUML 1.2021.16):** 22 of the 26 security tests fail. A diagram can print the function's AWS credentials, read local files, make requests to any URL (SSRF), and put `<script>` and `javascript:` links into SVG. Only the `%load_json` cases and the positive controls pass. Any running deployment of the current version should be treated as exposed (see the README warning).

Tests that fail on the current code are tagged `target-behaviour` and skipped by default, so the build stays green while each one stays tracked. Each later phase removes the tag from the tests it fixes. At the end of Phase 2, no test may be left tagged. Commands:

- `mvn test`: contract tests plus the security tests that already pass.
- `mvn test -DexcludedGroups=none -Dgroups=target-behaviour`: only the tagged tests (30, all failing today).

### Phase 1: Java and dependency upgrade **(done)**

What changed:

- **Toolchain**: Java 25, Maven Wrapper (Maven 3.9.16 with a pinned SHA-256), every Maven plugin pinned to its latest version. `maven-enforcer` requires Java 25 and Maven 3.9.16, plugin versions and dependency convergence.
- **PlantUML 1.2026.10**. The two API breaks are fixed (`LineLocation` moved, `getUmlDiagramType()` became `getDiagramType()`, same values).
- **Dependencies** (runtime classpath went from 73 jars to 8):
  - kept and updated: `aws-lambda-java-core` 1.4.1, `gson` 2.15.0
  - logging: Log4j 1.x replaced by `aws-lambda-java-log4j2` 1.6.5 with Log4j 2.26.1. TEXT or JSON format and the log level follow the function's Lambda logging configuration. Diagram sources are only logged at DEBUG level.
  - removed: `cxf-rt-frontend-jaxrs`, `json-simple`, `httpcore`, `aws-lambda-java-log4j`, `batik-all`, `jlatexmath`
  - not added: `aws-lambda-java-events`. The handlers read and write the proxy JSON with Gson, so the typed event classes would only add a dependency.
  - PlantUML's transitive dependencies are excluded. Its jar already bundles ELK, EMF, Xtext, Guava, jlatexmath and OpenPDF, and the separate jars were duplicate copies of the same classes. `LayoutTest` and `MathTest` check that ELK layout and math still render.
- **Code**: the six handlers share one request flow in `LambdaBase` (ETag, render, syntax check, response). Class names and `handleRequest` entry points are unchanged, so `template.yml` needs no change.
- **Bug fixes**:
  - an undecodable path returns 400 JSON on every route (it used to escape as an exception, so API Gateway answered 502)
  - unexpected rendering failures return 500 JSON instead of crashing the invocation
  - `UIHandler` no longer fails on events without `requestContext`
  - `/uml` also escapes quotes and template placeholders
- **Smetana by default** (D3) through a PlantUML config line (`!pragma layout smetana`). Error line numbers are unchanged. One cosmetic side effect: PlantUML's error image echoes the config line after `@startuml`. Users can still choose `!pragma layout elk`.
- **Moved forward from Phase 2 and 3**:
  - **SANDBOX security profile** (`PlantUmlSecurity`), pinned before any PlantUML class loads; startup fails if any other profile is active. This was needed now: PlantUML 1.2026.10 supports `%load_json`, and under the default profile it read local files, which the old version could not. A Phase 0 security test caught this regression.
  - `?nitorStyle`, `bg.sh`, `bg.png` and the process execution are removed (D2).
  - The Graphviz build stage is removed from the Dockerfile. The image is a single stage on `lambda/java:25` with `fontconfig` and `dejavu-sans-fonts` (both confirmed in the Amazon Linux 2023 repository). The image has not been built yet: there was no Docker daemon in the environment.
- **Tests**: 118 pass, none tagged `target-behaviour`. All 26 security tests pass. The two SVG tests now parse the SVG and look for active content (script elements, `on*` attributes, `javascript:` links). Matching strings had flagged inert text and title attributes.
- **Vulnerability scan** (Trivy 0.77.0 on the runtime jars): one finding, CVE-2026-102554 (HIGH) in the Guava copy bundled inside the PlantUML jar. It can't be upgraded without repackaging PlantUML, and the vulnerable code path (Java deserialization of an attacker-controlled stream) is not reachable from a request. It is recorded in `.trivyignore.yaml` with the justification and an expiry date of 2027-03-31. Remove it when PlantUML ships Guava 33.7.2 or later.

### Phase 2: Security hardening **(done)**

Done together with Phase 3 on 2026-12-21. 140 tests pass.

- **Sandbox**: the code pins the `SANDBOX` profile and fails at startup otherwise (Phase 1). `template.yml` also sets `PLANTUML_SECURITY_PROFILE=SANDBOX` on every function. `PLANTUML_ALLOW_JAVASCRIPT_IN_LINK` stays unset and `PLANTUML_LIMIT_SIZE` at its default.
- **Response headers** (`LambdaBase`), added without changing existing ones:
  - every response: `X-Content-Type-Options: nosniff` (errors included)
  - SVG: `Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; img-src data:`
  - HTML (`/` and `/uml`): `Content-Security-Policy: frame-ancestors 'none'; base-uri 'none'; object-src 'none'`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`. The old UI uses inline script, so the HTML policy can't restrict scripts yet. Phase 4 adds a strict `script-src` with the new UI.
- **Input limits** (`PlantUmlUtil.decodeUml`): 16 KiB encoded, 512 KiB decoded, both `400` with a JSON body. 16 KiB is well above what fits in a URL in practice. The decoded limit has to stay below 1 MiB: above that PlantUML's decoder silently gives up and renders an "unable to decode" image with status 200. A 2000-class diagram still renders.
- **Errors**: unexpected exceptions return `500` with a generic JSON message. The stack trace goes to the log only.
- **Abuse and cost protection** (`template.yml`): stage throttling (parameters `ThrottlingRateLimit` 50 and `ThrottlingBurstLimit` 100) and optional reserved concurrency per function (`ReservedConcurrency`, 0 leaves it unset, so a small account's concurrency pool is not used up by default). Function timeout lowered from 30 s to 20 s: the API Gateway integration limit is 29 s, and first renders take 0.5 to 1.5 s in the emulator. WAF is left out; it is easy to attach to the stage later if needed.
- **IAM**: one shared role allowed only `logs:CreateLogStream` and `logs:PutLogEvents` on the stack's own log groups. Log groups have 30 days retention by default (`LogRetentionInDays`).
- `/uml` server-side templating stays until Phase 4 replaces the page. Its escaping is covered by an XSS test.

### Phase 3: Container image and infrastructure **(done)**

- **Dockerfile**: single stage on `public.ecr.aws/lambda/java:25` pinned by digest. It runs `dnf upgrade --releasever=latest` before installing the fonts. The base image locks its package repositories to the Amazon Linux release it was built from, and the newest base image (same digest) still had 61 HIGH and MEDIUM findings with published fixes in glibc, sqlite, rpm and others. With the upgrade, a Trivy image scan finds zero vulnerabilities (OS packages and jars), apart from the documented Guava exception.
- **Smoke test**: `scripts/smoke-test.py` runs the built image once per handler with the Lambda Runtime Interface Emulator in the base image, sends API Gateway events and checks status, content type, that `%getenv` can't read a secret from the environment, and that logs are JSON under the template's logging settings. 10 of 10 cases pass. It replaces the planned `sam local start-api` check: it needs only Docker and exercises the real image entry point.
- **template.yml**:
  - REST API definition, paths and `x-amazon-apigateway-binary-media-types: */*` unchanged (diffed against the old template; the only addition is the throttling `MethodSettings`). `RouteTableTest` checks routes, handlers, binary types and the stage name.
  - Parameters for throttling, reserved concurrency, log retention and log level. JSON logs (`LoggingConfig`) with the application level from the parameter and the system level at WARN. Logging moved to Log4j 2 with the Lambda appender, which writes JSON records with the request ID.
  - A log group per function with retention, and the shared minimal role.
  - `AWS::ServerlessRepo::Application` metadata removed.
  - `cfn-lint` and `sam validate --lint` (SAM CLI 1.175.0) pass. `sam build` builds the image once and uses it for all 8 functions.
- **Deviation, ECR repository**: not defined in the stack. `sam deploy` has to push the image before CloudFormation creates the functions, so a repository created by the same stack does not exist yet at push time. `samconfig.toml` uses `resolve_image_repos`, which lets SAM create and manage the repository; that removes the manual `aws ecr create-repository` step, which was the goal. The README tells operators to turn on ECR scanning (or account-level enhanced scanning).
- **Removed**: `serverless.yml` (D1), `serverlessrepo/`, `sam-deploy.sh` (replaced by `samconfig.toml` and README steps), `test.html`, the root `package.json` and lock file (the Serverless Framework dependency and `html-minifier`, which had a high severity ReDoS advisory), `ui/build/build.js` and the stale `ui/package-lock.json`. Maven now copies `ui/index.html` as a resource without minifying it, so the build needs no Node.js until Phase 4. `npm audit` has nothing left to scan.
- **README**: the build, test, deploy and security sections describe the new setup. The warning now says the last release is insecure and that this branch is not released yet. Phase 6 replaces it.

### Phase 4: New web UI (from scratch) **(done)**

Done on 2026-12-21. The old `ui/index.html` (Ace, jQuery and Materialize from CDNs, a 1999 deflate implementation) and `umlsource.html` are deleted.

- **Stack**: Vite 8, TypeScript 7 and CodeMirror 6, without a UI framework. `vite-plugin-singlefile` builds one HTML file (582 kB, 188 kB gzipped; most of it is CodeMirror, and the Vim bindings add about 120 kB). Node.js 26.15.1 LTS and npm 11.21.3, pinned in `.nvmrc`, `ui/package.json` (`engines`, `packageManager`) and the pom. 60 npm packages, `npm audit` reports 0 vulnerabilities.
- **Features**: split view with a resizable divider; live preview (debounced) with SVG, PNG and ASCII art; syntax errors from `/check` underlined on their line with a gutter marker (the mapping from `errorLocation` handles sources with and without `@startuml`); status bar with render time, diagram type and the encoded size against the 16 KiB limit; nine examples (sequence, class, activity, component, state, use case, C4 from the standard library, mind map, JSON); copy menu (link, image URL, Markdown, HTML, encoded string, source); download with a file name from the diagram title; zoom (fit, steps, keyboard); light, dark and system themes; Default, Vim and Emacs keybindings; a PlantUML syntax mode with keyword completion and comment toggling; keyboard shortcuts with a help dialog; responsive layout for phones.
- **Compatibility**: drafts and the keybinding choice saved by the old UI (local storage keys `uml` and `mode`) are picked up. Diagrams over the size limit are not sent. Mind maps and other non-`@startuml` diagrams render without a false syntax error (the UI skips `/check` for them, D4 unchanged on the server).
- **Encoding**: the browser's `CompressionStream('deflate-raw')` plus PlantUML's base64 alphabet. The decoder also reads `~1` and `~h` forms and the zero padding other encoders leave behind. Fixtures encoded by PlantUML's Java encoder and by the browser are checked in both directions (Vitest and `BrowserEncodingTest`).
- **`/uml/{encoded}`**: the same page in a read-only mode, with "Open in editor". The page decodes the diagram from its own URL, so no request data goes into the HTML. The handler still rejects undecodable input with 400 and keeps its ETag and cache headers (the ETag now also changes with each UI build). `/` keeps the trailing slash redirect.
- **Content-Security-Policy**: `default-src 'none'; script-src` and `style-src` with only the SHA-256 hashes of the page's inline script and style (written to `csp-hashes.json` at build time); `img-src 'self' blob: data:; connect-src 'self'; form-action 'none'; frame-ancestors 'none'; base-uri 'none'; object-src 'none'`. Two findings shaped this:
  - CodeMirror adds `<style>` elements at runtime, which the hash list blocks. The editor now lives in a shadow root, where CodeMirror uses constructable stylesheets instead, which CSP does not restrict.
  - Chrome's own contenteditable editing writes inline `style` attributes when it merges highlighted lines. The policy allows those through `style-src-attr 'unsafe-inline'`. Scripts and style elements stay hash-only, and the page never inserts markup from outside. The build fails if the HTML contains inline event handlers, `style` attributes or resources from other origins.
- **Delivery**: `UIHandler` and `UmlHandler` send the page gzipped when the client accepts gzip (base64 body, which API Gateway passes as binary because the binary media types match everything). `/` sends `ETag` and `Cache-Control: no-cache`, so browsers revalidate and get a 304 until the next deployment. This is per route; the API's other responses are unchanged.
- **Build integration**: `frontend-maven-plugin` 2.0.2 installs Node and npm into `ui/node`, runs `npm ci`, `npm run build` (type check, Vite build, CSP hashes) and Vitest. `./mvnw package` still produces everything. `-Dskip.npm -Dskip.installnodenpm` skips the UI for Java-only work.
- **Local development**: `LocalApiServer` (test scope) serves the real handlers over HTTP as API Gateway would (`./mvnw test-compile exec:java@local-api`). `npm run dev` forwards API calls to it.
- **Tests**: Vitest (39) for the encoder, URL handling and error line mapping. Playwright (20) against the local API server with production headers: rendering, live updates, errors, formats, download, every example, copy URLs, shared view, broken links, old drafts, the size limit, Vim mode and help. Every test fails on a CSP violation or page error. They run with `./mvnw verify -Pe2e`. Java: `EditorPageTest` (16) checks that the policy lists exactly the inline script and style hashes, gzip handling, caching and that the shared view contains no request data. The planned Playwright run against `sam local start-api` became the local API server: it needs no Docker and enforces the same headers.
- **Design review**: checked from screenshots in light and dark, desktop and phone sizes. No separate review was done.

### Phase 5: Vulnerability scanning and CI **(done)**

Done on 2026-12-21. Decisions: D8 Dependabot (not Renovate), D9 the image scan fails on any vulnerability that has a fix, at any severity, D10 no OWASP Dependency-Check, D11 a pull request to `master` at the end of the phase.

- **`ci.yml`**, on every push and pull request, weekly on `master` (Mondays) and on demand:
  - job `verify`: `cfn-lint` 1.64.0 on `template.yml`; Corretto 25; `npm audit --audit-level=low` and `npm audit signatures` with the Node.js that Maven installs; Chromium for Playwright; `./mvnw verify -Pe2e` (Java, Vitest and Playwright tests). Test reports and Playwright traces are uploaded when something fails.
  - job `image`: Docker build from the `verify` output, `scripts/smoke-test.py`, then Trivy 0.77.0 (release binary with a pinned SHA-256, not the Trivy action). The report step lists every finding, fixable or not, and the accepted exceptions; the gate step fails on any fixable finding. The vulnerability databases are cached for a day.
  - job `security-report` (only `master`): uploads the Trivy SARIF to code scanning.
  - The planned separate Trivy scan of `target/dependency` was dropped: the image scan already covers those jars.
- **`codeql.yml`**: Java (build mode `none`), TypeScript and the workflow files (`actions`), `security-extended` queries, on push, pull request and weekly.
- **`dependabot.yml`**: weekly updates for Maven, npm (`/ui`), the base image digest (`/lambdacontainer`) and GitHub Actions. PlantUML gets its own pull request; other minor and patch updates are grouped; majors come one by one. Version updates wait 7 days after a release (`cooldown`), except base image digests, which carry security fixes. New major versions of the Lambda Java image and of `@types/node` are ignored, so a new Java or Node.js LTS stays a deliberate change.
- **Workflow hardening**: every action pinned by commit SHA (Dependabot updates the pins), `permissions: {}` at the top and per-job grants (`security-events: write` only for code scanning uploads), `persist-credentials: false`, no `pull_request_target`, job timeouts, no secrets. `actionlint` 1.7.12 (with shellcheck) and `zizmor` 1.33.1 (pedantic) report nothing.
- **Not done: Maven dependency submission.** It needs a third-party action with `contents: write`, and adds little: the runtime has 8 jars, Trivy scans them in the image on every change, and the libraries bundled inside the PlantUML jar are invisible to GitHub's dependency graph anyway.
- **Other files**: `SECURITY.md` (private reporting through GitHub, supported versions, security model), README badges and a CI section, `.dockerignore` reduced to the Maven output (the context no longer includes `ui/node`), Playwright traces on retry in CI.
- **Gates proven to fail** with the same commands CI runs: a vulnerable npm package (`minimist` 1.2.5), an expired `.trivyignore.yaml` entry (the Guava finding comes back), `log4j-core` 2.14.1 planted in the image (Log4Shell and 7 others), the unpatched base image (54 fixable OS findings, which the Dockerfile's `dnf upgrade` removes), and an inline `<style>` added at runtime (the browser test reports the CSP violation).
- **First run on GitHub** (empty caches): all jobs green in 3 minutes. `verify` 85 s (164 Java, 39 Vitest and 20 Playwright tests, `npm audit` 0 vulnerabilities, 61 packages with verified registry signatures), `image` 88 s (smoke test 10 of 10, Trivy: 0 findings, 1 suppressed), CodeQL 31 to 78 s per language. The image scan finds nothing apart from the documented Guava exception.
- **CodeQL findings on the first pull request run** (7, all fixed): six in `ui/scripts/csp-hashes.mjs`, whose regular expressions for reading the built page were incomplete HTML filters (they missed forms like `</script >`). The script now uses parse5, a spec-compliant HTML parser, and produces the same hashes. One for MD5 in the ETag digest, not a security use, now SHA-256 (ETags change once after deployment). The first pull request run also failed once on a Maven download from Maven Central; CI now caches the Maven wrapper's distribution.
- **Tools Dependabot does not update** (bump by hand): Node.js and npm (`.nvmrc`, `ui/package.json`, `node.version` and `npm.version` in the pom), Java, `CFN_LINT_VERSION` and `TRIVY_VERSION` with `TRIVY_SHA256` in `ci.yml`, and `SAM_CLI_VERSION` in `deploy.yml`. Dependabot does update the Maven version the wrapper downloads, URL and checksum (its first pull request after the merge moved Maven from 3.9.16 to 3.10.3).
- **Repository settings** (need an admin, not done from here): secret scanning, push protection and private vulnerability reporting on; a ruleset on `master` requiring a pull request and the `Build and test`, `Container image` and CodeQL checks; read-only default workflow token; the Actions policy that requires SHA-pinned actions.
- **Only on `master`**: Dependabot version updates, scheduled runs and code scanning alerts work from the default branch, so they start once this branch is merged. The 100 open Dependabot alerts and 10 old Dependabot pull requests are all for the root `package-lock.json`, which this branch deletes; they should close after the merge.

### Phase 6: Release **(prepared; deployment and tag need an AWS account)**

Started on 2026-12-21. Deployment uses GitHub Actions with OpenID Connect (option 1 of three: a cloud session has no identity provider that AWS can trust, and AWS signs requests in a way the environment's network secrets cannot provide, so the alternatives were a stored key or deploying from the user's own computer).

- **Deployment without stored keys**:
  - `deploy/github-deploy-role.yml`, one stack per target environment: the GitHub OIDC provider (first stack in an account only), the ECR repository (scan on push, keeps 20 images, pull allowed for this stack's functions only), a CloudFormation execution role limited to resources named after the service stack (API Gateway excepted, its ARNs carry no names), and the deploy role. The deploy role trusts only `repo:mmajis/plantuml-serverless:environment:<name>`, so the GitHub environment's protection rules apply to every deployment. It can push to its repository, run change sets on its one stack through the execution role, and read the stack's outputs; it holds no Lambda, API Gateway or IAM permissions itself. `cfn-lint` passes.
  - `.github/workflows/deploy.yml` (manual, per GitHub environment): checks the environment's variables, refuses `production` from any branch but `master`, builds and tests (`./mvnw package`), builds the image with `sam build` (BuildKit; SAM builds one image for all 8 functions), runs the smoke test and the Trivy gate on that exact image, deploys with `sam deploy --config-env ci` (no S3 bucket, no SAM-managed repository), then runs `scripts/api-check.py` and the Playwright suite against the live URL. `actionlint` and `zizmor` report nothing.
  - Verified here: the template lints, `sam build --config-env ci` builds the image, the smoke test passes on it, and `sam deploy` with dummy credentials parses the configuration and gets as far as pushing the image. Not verified: anything that needs AWS (the role permissions in practice, whether `sam deploy` asks for an S3 bucket later, the deployment itself).
- **First dev deployment** (2026-12-22): every step up to `sam deploy` passed, including the OIDC sign-in and the image push, and SAM did not ask for an S3 bucket. The change set failed because, with an execution role, CloudFormation runs the SAM transform as that role, which lacked `cloudformation:CreateChangeSet` on the transform. Fixed, and the execution role's actions were then checked against the handler permissions in the CloudFormation resource schemas of every resource type the stack uses (Lambda function and permission, log group, IAM role, REST API, deployment, stage), leaving out only features the template does not use. That added IAM list and update actions, log data protection and index policy reads, and a few Lambda configuration actions. With that, the second run deployed the stack (`https://tr1oglz8aj.execute-api.eu-north-1.amazonaws.com/plantuml/`), and 15 of 16 API checks passed. The one failure was the very first request, half a second after the deployment: API Gateway answered 403 `MissingAuthenticationTokenException` because the new edge-optimized stage had not propagated yet (the same request returned the 301 redirect a moment later). `api-check.py` now retries that specific gateway error for up to 90 s, which never invokes a function, so the first answered request still measures a cold start. It also prints a network baseline. Measured from GitHub's runner, with a baseline of about 0.4 s: first requests after the deployment 2.1 to 6.6 s (Lambda loads the new image), later cold starts 2.0 to 2.7 s, warm requests about the baseline. Run again from a cloud session afterwards: 16 of 16.
- **Post-deploy checks**: `scripts/api-check.py BASE_URL` checks 16 things over HTTP (every route, PNG through API Gateway, security headers, gzip and ETag/304 on the editor page, 422 and 400 responses, `%getenv` returning nothing) and records cold and warm timings, also in the job summary. The Playwright suite runs against any URL with `E2E_BASE_URL`. Both pass against the local API server (16 of 16, 20 of 20).
- **Cold starts**: the Lambda Java 25 base image already applies C1-only tiered compilation and a platform AOT cache by default, so the classic JVM flags are in place. Measured with the image under the Lambda emulator, CPU capped like Lambda (1769 MB = 1 vCPU), median cold start / warm request:

  | Memory | Sequence SVG | C4 SVG | Editor page | Warm SVG |
  |---|---|---|---|---|
  | 512 MB | 6.1 s | 10.2 s | 4.4 s | 99 ms |
  | 1024 MB | 2.8 s | 3.9 s | 2.2 s | 16 ms |
  | 1769 MB | 1.6 s | 2.3 s | 1.0 s | 9 ms |
  | 2048 MB | 1.2 s | 2.2 s | 0.8 s | 8 ms |
  | 3008 MB | 0.7 s | 1.5 s | 0.5 s | 7 ms |

  New template parameter `MemorySize`, default 2048 MB (was a fixed 512 MB). Rendering is CPU bound, so the cost per request stays about the same (512 MB x 99 ms is three times the GB-seconds of 2048 MB x 8 ms). The real numbers come from the first deployment's API check. An application AOT cache was not pursued: the Lambda runtime loads handler classes through its own class loader, which the AOT cache does not cover. SnapStart would need a zip package with a fonts layer instead of the container image.
- **Release notes**: `CHANGELOG.md` (1.0.0, unreleased) lists the security changes, the behaviour changes users may notice and the new editor. The README warning now names v0.3.1 and older as insecure, and the README documents the GitHub Actions setup and the API check.
- **Left for the user** (needs an AWS account or repository admin rights):
  1. Create the role stack and the `dev` GitHub environment, run the Deploy workflow, and read the API check (cold and warm timings).
  2. Point the VS Code PlantUML extension (`plantuml.server`) at the dev URL and render a few diagrams.
  3. Compare with the old stack if one is still running (only for the record: the old release should be taken down).
  4. Merge the pull request, then tag `v1.0.0` on `master`, create the GitHub release from `CHANGELOG.md`, and drop "not tagged yet" from the README warning.
  5. Repeat step 1 for `production`, with required reviewers on the environment.

---

## 4. Risks

| Risk | Mitigation |
|---|---|
| Rendered output differs from 1.2021 (layout, fonts, error images) | Expected and accepted. Contract tests check structure, not pixels. Release notes say so. |
| Users relied on `!include https://...` or `!includeurl` | It is a deliberate break, required by the security goal. Document it. If needed later, offer an opt-in `ALLOWLIST` profile with an explicit URL allow list as a deployment parameter. |
| Smetana layouts differ from Graphviz, and some complex diagrams may lay out worse or fail | Accepted (D3). Phase 1 renders a corpus of real-world diagrams (class, component, state, C4, deployment) and reviews them. If gaps show up, ELK (`!pragma layout elk`, already bundled) is a second pure Java option. |
| Java 25 cold starts with a 28 MB PlantUML jar plus ELK | Measure in Phase 6. Memory tuning and CDS first. |
| A PlantUML upgrade loosens defaults | Explicit `SANDBOX`, a startup assertion and the security test suite on every Dependabot PR. |

## 5. Rough size

| Phase | Estimate |
|---|---|
| 0: Characterization tests | 1 day |
| 1: Java and dependency upgrade | 1 day |
| 2: Security hardening | 1 day |
| 3: Container image and infrastructure | 1 day |
| 4: New UI | 3 to 4 days |
| 5: CI and scanning | 1 day (done) |
| 6: Release | 0.5 day (prepared; deploy and tag pending) |

Phases 1 to 3 and phase 4 can run in parallel once phase 0 is done.
