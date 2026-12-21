# Render PlantUML diagrams with AWS Lambda

[![CI](https://github.com/mmajis/plantuml-serverless/actions/workflows/ci.yml/badge.svg)](https://github.com/mmajis/plantuml-serverless/actions/workflows/ci.yml)
[![CodeQL](https://github.com/mmajis/plantuml-serverless/actions/workflows/codeql.yml/badge.svg)](https://github.com/mmajis/plantuml-serverless/actions/workflows/codeql.yml)

A serverless UI + API to render [PlantUML](http://plantuml.com) diagrams.

> [!WARNING]
> **The last release is unmaintained and insecure.** It is built on an old version of PlantUML with known
> vulnerabilities, such as server-side request forgery (SSRF), reading files and environment variables
> (including AWS credentials) from the server it runs on. Don't deploy it.
> This branch modernizes the project: latest PlantUML in its sandbox security profile, current dependencies,
> Java 25 and AWS SAM. It is not released yet. See [docs/MODERNIZATION_PLAN.md](docs/MODERNIZATION_PLAN.md).

## Drop in replacement for official PlantUML server

This can be used as a drop in replacement for scenarios
where http://www.plantuml.com/plantuml is used as a rendering endpoint. You can avoid sending the diagram source to a server outside your control and use an encrypted HTTPS endpoint for the diagram traffic.

This doesn't support everything the official PlantUML server does but should be good for most intents and purposes (PNG, SVG and TXT rendering).

For example, to have Visual Studio Code PlantUML plugin render using your own serverless deployment, set the following properties in vscode for the plugin: 

```json
    "plantuml.render": "PlantUMLServer",
    "plantuml.server": "https://your-endpoint-here"
```

## Security

- PlantUML runs in its `SANDBOX` security profile. Diagrams can't read environment variables
  (`%getenv`), local files or URLs (`!include`, `%load_json`, `<img>` and similar). The standard library
  (`!include <C4/...>`, themes) still works. The handlers refuse to start if the profile is not active.
- Encoded diagrams are limited to 16 KiB in the URL and 512 KiB decoded. Longer input gets `400`.
- Responses carry `X-Content-Type-Options: nosniff`. SVG responses carry a Content Security Policy that
  blocks scripts. The editor page allows only its own script and style (by hash), can't be framed and
  never contains data from the request: shared `/uml/` links are decoded in the browser.
- API Gateway throttles the whole stage (parameters `ThrottlingRateLimit` and `ThrottlingBurstLimit`).
- To report a vulnerability, see [SECURITY.md](SECURITY.md).

## Editor

The deployment serves an editor at its root URL (`https://<api>/plantuml/`): live preview as SVG, PNG or ASCII art,
syntax errors marked on their line, examples, Vim and Emacs keybindings, light and dark themes, copy and download.
The diagram is kept in the URL and in the browser's local storage. "Link to this diagram" gives a
`/plantuml/uml/<encoded>` link that opens the diagram read-only.

The page loads nothing from other origins. It is one HTML file built from `ui/` (TypeScript, Vite, CodeMirror 6), with a
Content-Security-Policy that allows only its own script and style, by hash.

## Build

Requires JDK 25 and Docker. Maven comes with the wrapper, and it downloads the pinned Node.js (26 LTS) and npm for the
UI build into `ui/node`.

```bash
./mvnw clean package
```

```bash
docker build -f lambdacontainer/Dockerfile -t plantuml-serverless:local .
```

## Test

`./mvnw verify` runs the Java unit, API contract and security tests (`src/test/java/com/nitor/plantuml/contract/`) and the
UI unit tests (Vitest, `ui/test/`).

The browser tests (Playwright, `ui/e2e/`) run the editor against the real handlers. They need a Chromium for Playwright:

```bash
cd ui && npx playwright install chromium
```

```bash
./mvnw verify -Pe2e
```

`scripts/smoke-test.py` starts the built image once per handler with the Lambda Runtime Interface Emulator and
checks each route, including that `%getenv` can't read a secret and that logs come out as JSON:

```bash
scripts/smoke-test.py plantuml-serverless:local
```

### Continuous integration

[`.github/workflows/ci.yml`](.github/workflows/ci.yml) runs on every push and pull request, and every Monday on `master`:

- `cfn-lint` on `template.yml`, `npm audit` and `npm audit signatures` for the UI dependencies
- `./mvnw verify -Pe2e`: every test above, including the browser tests
- a Docker build of the image, the smoke test against it, and a [Trivy](https://trivy.dev) scan of its OS packages and
  jars. The scan fails on any vulnerability that has a fix, at any severity. Vulnerabilities without a fix are
  listed in the job log. Accepted exceptions live in [`.trivyignore.yaml`](.trivyignore.yaml), each with a
  justification and an expiry date; an expired exception fails the build again.

On `master`, the scan results also go to the repository's Security tab. [CodeQL](.github/workflows/codeql.yml)
analyzes the Java code, the TypeScript editor and the workflow files. [Dependabot](.github/dependabot.yml) proposes
weekly updates for Maven, npm, the base image digest and GitHub Actions.

To run the scan locally against an image you built:

```bash
trivy image --scanners vuln --ignorefile .trivyignore.yaml --ignore-unfixed --exit-code 1 plantuml-serverless:local
```

## UI development

Start the handlers on a local API server (http://localhost:8080/plantuml/):

```bash
./mvnw test-compile exec:java@local-api
```

In another terminal, start Vite with hot reload on http://localhost:5173/. It forwards API calls to the local server:

```bash
cd ui && npm ci && npm run dev
```

Use Node.js 26 (`.nvmrc`) or the copy Maven installed: `export PATH="$PWD/ui/node:$PATH"`.
`./mvnw package -Dskip.npm -Dskip.installnodenpm` skips the UI build when only Java changed (the page from the
last build in `ui/dist` is used).

## Deploy

Deploy with [AWS SAM](https://docs.aws.amazon.com/serverless-application-model/). `samconfig.toml` holds the
defaults: stack name `plantuml-sam`, and SAM creates the S3 bucket and the ECR repository for the image.

```bash
./mvnw clean package
```

```bash
sam build
```

```bash
sam deploy --guided
```

After the first `--guided` run, `sam deploy` is enough. The API URL is in the stack output `ApiUrl`.

Template parameters:

| Parameter | Default | Purpose |
|---|---|---|
| `ThrottlingRateLimit` | 50 | Requests per second for the whole API stage |
| `ThrottlingBurstLimit` | 100 | Burst above the rate limit |
| `ReservedConcurrency` | 0 (unset) | Reserved and maximum concurrency for each of the 8 functions |
| `LogRetentionInDays` | 30 | Retention of the function log groups |
| `LogLevel` | INFO | Application log level. Logs are JSON. |

Turn on ECR image scanning for the repository SAM creates (or account-wide enhanced scanning) to get
notified about vulnerabilities found after deployment.

The project used to be listed in the AWS Serverless Application Repository. It may come back there later.
