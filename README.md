# Render PlantUML diagrams with AWS Lambda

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
  blocks scripts. HTML pages can't be framed.
- API Gateway throttles the whole stage (parameters `ThrottlingRateLimit` and `ThrottlingBurstLimit`).

## Build

Requires JDK 25 and Docker. Maven comes with the wrapper.

```bash
./mvnw clean package
```

```bash
docker build -f lambdacontainer/Dockerfile -t plantuml-serverless:local .
```

## Test

`./mvnw test` runs the unit, API contract and security tests (`src/test/java/com/nitor/plantuml/contract/`).

`scripts/smoke-test.py` starts the built image once per handler with the Lambda Runtime Interface Emulator and
checks each route, including that `%getenv` can't read a secret and that logs come out as JSON:

```bash
scripts/smoke-test.py plantuml-serverless:local
```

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
