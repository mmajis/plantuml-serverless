# Render PlantUML diagrams with AWS Lambda

A serverless UI + API to render [PlantUML](http://plantuml.com) diagrams.

> [!WARNING]
> **This project is unmaintained.** It is built on an old version of PlantUML that has known
> security vulnerabilities, such as server-side request forgery (SSRF) and reading files from the server it runs on.
> Don't expose a deployment of it to untrusted users or render untrusted diagram sources with it. If you use it
> anyway, upgrade PlantUML to the latest release first.

## Drop in replacement for official PlantUML server

This can be used as a drop in replacement for scenarios
where http://www.plantuml.com/plantuml is used as a rendering endpoint. You can avoid sending the diagram source to a server outside your control and use an encrypted HTTPS endpoint for the diagram traffic.

This doesn't support everything the official PlantUML server does but should be good for most intents and purposes (PNG, SVG and TXT rendering).

For example, to have Visual Studio Code PlantUML plugin render using your own serverless deployment, set the following properties in vscode for the plugin: 

```json
    "plantuml.render": "PlantUMLServer",
    "plantuml.server": "https://your-endpoint-here"
```

## Build

Requires JDK 25 and Node.js. Maven comes with the wrapper.

- `npm ci`
- `./mvnw clean package`

## Test

`./mvnw test` runs the API contract tests and the security tests in `src/test/java/com/nitor/plantuml/contract/`.

Tests for planned behaviour that the code doesn't have yet are tagged `target-behaviour` and skipped by default. To run only those:

```bash
./mvnw test -DexcludedGroups=none -Dgroups=target-behaviour
```

See [docs/MODERNIZATION_PLAN.md](docs/MODERNIZATION_PLAN.md) for the plan.

## Deploy

You can deploy with Serverless framework or AWS SAM.

This used to be available on the AWS Serverless Application Repository, but currently that's not possible because it
doesn't appear to support lambda functions packaged as container images.

### Serverless framework:

- Run `sls deploy`.

This deploys the default `dev` stage. To deploy the `prod` stage, run `sls deploy --stage prod`. The service URL is shown in the deploy output.

### AWS SAM

- Run `sam-deploy.sh`
