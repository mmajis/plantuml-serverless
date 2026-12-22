# Render PlantUML diagrams with AWS Lambda

[![CI](https://github.com/mmajis/plantuml-serverless/actions/workflows/ci.yml/badge.svg)](https://github.com/mmajis/plantuml-serverless/actions/workflows/ci.yml)
[![CodeQL](https://github.com/mmajis/plantuml-serverless/actions/workflows/codeql.yml/badge.svg)](https://github.com/mmajis/plantuml-serverless/actions/workflows/codeql.yml)

A serverless UI + API to render [PlantUML](http://plantuml.com) diagrams.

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

The Style menu sets the diagram's look by adding, changing or removing its `!theme` line (see [Nitor theme](#nitor-theme)),
so the style goes along with links and copied source. The examples open in the Nitor style, light or dark like the editor.
A PlantUML server without these themes reports an error on that line; choose Default before taking a diagram there.

The page loads nothing from other origins. It is one HTML file built from `ui/` (TypeScript, Vite, CodeMirror 6), with a
Content-Security-Policy that allows only its own script and style, by hash.

## Nitor theme

`!theme nitor` gives a diagram the Nitor brand colours, and `!theme nitor-dark` the dark version:

![The nitor theme in light and dark](docs/nitor-theme.png)

```
@startuml
!theme nitor
[Web] --> [API]
component "Payments" as Pay <<highlight>>
[API] --> Pay
@enduml
```

The base is neutral and red is the accent. These stereotypes style single elements:

| Stereotype | Look |
| --- | --- |
| `<<highlight>>` | Light red tint with a red border. The usual choice |
| `<<accent>>` | Solid brand red. At most one per diagram |
| `<<primary>>` | Black (light grey in the dark version) |
| `<<muted>>` | Grey, for things in the background |

- For slides, put `!$NITOR_BG = "transparent"` on the line before `!theme`.
- For C4 diagrams, put `!theme` before `!include <C4/...>`. C4 then uses the theme's greys, darker for outer levels
  (lighter in the dark version).
- Without a `!theme` line, diagrams look the same as before.

The colours come from the `@nitorcreations/brand` tokens. The brand doesn't define diagram styling, so how they are used
is decided in [the theme file](src/main/resources/themes/puml-theme-nitor.puml). The theme uses a generic sans-serif
font, because the brand fonts aren't installed on the server.

## Fonts

Diagrams use Liberation Sans, and Source Code Pro for monospace text (`""text""` and `<code>`). Both are set in
[lambdacontainer/fonts.conf](lambdacontainer/fonts.conf).

- **PNG** always shows these fonts.
- **SVG** doesn't contain fonts: the browser uses its own sans-serif and monospace fonts, but keeps the word widths from
  the server. Liberation Sans is as wide as Helvetica and Arial, so text keeps its normal letter spacing there.
- For monospace text, write `skinparam defaultFontName monospace` rather than `Source Code Pro`. With the font's own
  name, an SVG falls back to a serif font for anyone who doesn't have it installed.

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

- `cfn-lint` on the CloudFormation templates, `npm audit` and `npm audit signatures` for the UI dependencies
- `./mvnw verify -Pe2e`: every test above, including the browser tests, then `scripts/api-check.py` against the local API server
- a Docker build of the image, the smoke test against it, and a [Trivy](https://trivy.dev) scan of its OS packages and
  jars. The scan fails on any vulnerability that has a fix, at any severity. Vulnerabilities without a fix are
  listed in the job log. Accepted exceptions live in [`.trivyignore.yaml`](.trivyignore.yaml), each with a
  justification and an expiry date; an expired exception fails the build again.
- a build of the [Serverless Application Repository package](#publish-to-the-aws-serverless-application-repository) from
  that image, and the same smoke test against it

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
| `MemorySize` | 2048 | Memory per function in MB. CPU scales with it, and rendering is CPU bound: in the Lambda emulator, cold starts take about 6 s at 512 MB and 1.2 s at 2048 MB, at about the same cost per request. On Lambda, the first request after a deployment also loads the new image (2 to 6.5 s measured) |
| `ThrottlingRateLimit` | 50 | Requests per second for the whole API stage |
| `ThrottlingBurstLimit` | 100 | Burst above the rate limit |
| `ReservedConcurrency` | 0 (unset) | Reserved and maximum concurrency for each of the 8 functions |
| `LogRetentionInDays` | 30 | Retention of the function log groups |
| `LogLevel` | INFO | Application log level. Logs are JSON. |
| `HostedZoneId` | empty | ID of an existing Route 53 hosted zone, for a [custom domain](#custom-domain) |
| `HostedZoneName` | empty | Domain name of that hosted zone, such as `myexample.com` |
| `Subdomain` | plantuml | Name of the service in the hosted zone. Used only with a hosted zone |

Turn on ECR image scanning for the repository SAM creates (or account-wide enhanced scanning) to get
notified about vulnerabilities found after deployment.

### Custom domain

By default the API has only its `execute-api` URL. To serve it on your own domain as well, pass an existing public
Route 53 hosted zone in the same AWS account. The deployment never creates a hosted zone. Both the ID and the name
are needed, because CloudFormation can't look up one from the other:

```bash
sam deploy --parameter-overrides HostedZoneId=Z0123456789ABCDEFGHIJ HostedZoneName=myexample.com Subdomain=plantuml-dev
```

This serves the API at the root of `https://plantuml-dev.myexample.com` (stack output `CustomDomainUrl`), without the
`/plantuml` path: a diagram is at `https://plantuml-dev.myexample.com/svg/<encoded>`. The stack creates a certificate,
an API Gateway custom domain and an alias record. The `execute-api` URL keeps working.

To remove the domain, deploy with `HostedZoneId=\"\" HostedZoneName=\"\"`. Leaving the parameters out keeps their previous
values. The CNAME record that validated the certificate stays in the hosted zone and can be deleted by hand.

### Deploy from GitHub Actions

[`.github/workflows/deploy.yml`](.github/workflows/deploy.yml) deploys to a GitHub environment with
short-lived AWS credentials from GitHub's OpenID Connect provider, so no AWS keys are stored in GitHub. The tests,
the smoke test and the vulnerability gate always run before a deployment, on the exact image it pushes. After
deploying, it checks the live API and runs the browser tests against it. One-time setup per environment:

1. In the AWS account, create a stack from [`deploy/github-deploy-role.yml`](deploy/github-deploy-role.yml).
   It creates the ECR repository, a role for CloudFormation limited to the service stack's own resources, and
   the role the workflow assumes, which only jobs in the given GitHub environment of this repository can use.
   The first stack in an account also creates the GitHub OIDC provider; pass its ARN (`OIDCProviderArn` output)
   to the next one.

   ```bash
   aws cloudformation deploy --stack-name plantuml-dev-github --template-file deploy/github-deploy-role.yml \
     --capabilities CAPABILITY_IAM --parameter-overrides GitHubEnvironment=dev ServiceStackName=plantuml-dev
   ```

2. In the repository settings, create the GitHub environment (`dev` here) and set its variables from the stack
   outputs: `AWS_REGION`, `AWS_DEPLOY_ROLE_ARN`, `AWS_CFN_EXECUTION_ROLE_ARN`, `IMAGE_REPOSITORY_URI` and
   `STACK_NAME`. Optionally set `SAM_PARAMETER_OVERRIDES`, for example `MemorySize=2048 ThrottlingRateLimit=20`.
   For a custom domain, see below.
3. Add protection rules to the environment: required reviewers, and the branches allowed to deploy. The
   workflow also refuses to deploy `production` from any branch but `master`.
4. Run the **Deploy** workflow from the Actions tab and pick the environment.

For a [custom domain](#custom-domain), first allow it in the role stack from step 1. This lets deployments manage
the records of this one name in the hosted zone, and no others:

```bash
aws cloudformation deploy --stack-name plantuml-dev-github --template-file deploy/github-deploy-role.yml \
  --capabilities CAPABILITY_IAM \
  --parameter-overrides HostedZoneId=Z0123456789ABCDEFGHIJ CustomDomainName=plantuml-dev.myexample.com
```

Then set the variables `HOSTED_ZONE_ID` and `HOSTED_ZONE_NAME` in the GitHub environment and deploy. The subdomain is
`plantuml` for the `production` environment and `plantuml-<environment>` for others, such as `plantuml-dev`; set the
variable `SUBDOMAIN` to use another one. The checks after the deployment then run against the custom domain. To remove
the domain, delete the variables and deploy, and only then remove it from the role stack. To change its name, remove
the old one first.

Every push to `master`, such as a merged pull request, is deployed to `dev` automatically after the CI build, tests and
image scan pass (the `deploy-dev` job in [`ci.yml`](.github/workflows/ci.yml)). It deploys the image that CI built and
scanned, without building it again. A deployment started by hand builds and scans its own image. If `dev` has required reviewers, the
deployment waits for their approval. If a check fails after the deployment, the run fails but the new version stays
deployed. Other environments are deployed by hand.

### Check a deployment

`scripts/api-check.py` checks a deployed API over HTTP: every route, binary PNG responses, security headers,
gzip and ETags, error responses, and that `%getenv` cannot read the function's environment. It waits while API
Gateway is still propagating a new deployment (403 `MissingAuthenticationTokenException` on every route) or a new
custom domain (a certificate for another name, until every API Gateway server has the new one). Run right
after a deployment, its first requests show cold start times. Every time includes the network, so it also prints a
baseline: a request the gateway answers without a function.

```bash
scripts/api-check.py https://abc123.execute-api.eu-north-1.amazonaws.com/plantuml
```

The browser tests run against a deployment too:

```bash
cd ui && E2E_BASE_URL=https://abc123.execute-api.eu-north-1.amazonaws.com/plantuml/ npx playwright test
```

## Publish to the AWS Serverless Application Repository

The [Serverless Application Repository](https://aws.amazon.com/serverless/serverlessrepo/) (SAR) lets others deploy the
service from the AWS console. Its packages are files in S3, and AWS documents no support for container images in ECR. So
`scripts/build-sar.py` repackages the image as .zip functions with the fonts in a layer, and generates the SAR template
from `template.yml`. CI builds and smoke tests this
package on every change. Publishing is done by hand.

Once per AWS account, create the S3 bucket that SAR reads the package from. Its name is in the stack output `BucketName`:

```bash
aws cloudformation deploy --region us-east-1 --stack-name plantuml-sar-bucket --template-file deploy/sar-bucket.yml
```

For each version, first push its tag (such as `v1.0.0`), because the listing links to the source code there. Check out the
tag, [build the image](#build) and package it. On an ARM computer, such as a Mac with Apple silicon, build the image with
`docker build --platform linux/amd64`, because the functions run on x86_64.

```bash
scripts/build-sar.py --version 1.0.0
```

```bash
python3 scripts/smoke-test.py plantuml-serverless-sar:local
```

```bash
sam package --region us-east-1 --template-file target/sar/template.yaml --s3-bucket BUCKET_NAME \
  --output-template-file target/sar/packaged.yaml
```

```bash
sam publish --region us-east-1 --template target/sar/packaged.yaml
```

A new application is private: only the publishing account sees it. Deploy it from the
[SAR console](https://console.aws.amazon.com/serverlessrepo/home?region=us-east-1) and
[check the deployment](#check-a-deployment). Then make it public, in all regions, with the application ARN from
`sam publish`. Versions published after that are public right away.

```bash
aws serverlessrepo put-application-policy --region us-east-1 --application-id APPLICATION_ARN \
  --statements 'Principals=*,Actions=Deploy'
```

The listing's text is in [`sar/README.md`](sar/README.md) and in `scripts/build-sar.py`.
