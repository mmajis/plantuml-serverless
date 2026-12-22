# Changelog

## 1.0.0 (unreleased)

A rewrite of the service around a current, sandboxed PlantUML. The HTTP API keeps its routes, status codes and
response formats, so existing clients (such as editor plugins that use a PlantUML server URL) should keep working.
Upgrade from any earlier release: versions up to 0.3.1 are insecure.

### Security

- PlantUML 1.2026.10 runs in its `SANDBOX` security profile, and the functions refuse to start under any other
  profile. Diagrams can no longer read environment variables (`%getenv`, which exposed the function's AWS
  credentials), local files or URLs.
- Input limits: 16 KiB encoded in the URL and 512 KiB decoded. Larger input gets `400`.
- Security headers on every response (`X-Content-Type-Options: nosniff`), a Content-Security-Policy that blocks
  scripts in SVG responses, and a strict hash-based policy for the editor page.
- Functions have no AWS permissions beyond writing their own logs. The API stage is throttled.
- Unexpected errors return a generic `500` with the details in the log only.
- No known vulnerabilities in the dependencies or the container image. CI scans every change and runs weekly.

### Changes you may notice

- `!include`, `!includeurl`, `%load_json`, `<img:...>` and similar can no longer read files or URLs. The
  standard library (`!include <C4/C4_Container>` and the rest) and built-in themes still work.
- Diagrams are laid out with Smetana, PlantUML's built-in layout engine, instead of Graphviz. Some diagrams look
  different. `!pragma layout elk` selects the ELK engine instead.
- Rendered output changes in general, as PlantUML has evolved since 2021.
- `?nitorStyle` is ignored.
- An undecodable diagram returns `400` on every route (it used to fail with `502`).
- ETags change (SHA-256), so cached diagrams are fetched again once.
- Error images from PlantUML show the `!pragma layout smetana` line the service adds.

### Fonts

- Diagrams use Liberation Sans, which is as wide as Helvetica and Arial. Browsers no longer squeeze or stretch the text
  of SVG diagrams, which was most visible in the italic labels of C4 diagrams. Box sizes change slightly.
- Monospace text uses Source Code Pro.
- ETags change whenever the code, themes, PlantUML or fonts in the image do, so browsers don't keep showing an
  old version of a diagram.

### Nitor theme

- `!theme nitor` and `!theme nitor-dark` render diagrams in the Nitor brand colours, C4 included. Diagrams without a
  `!theme` line don't change.

### Editor

- New web editor, written from scratch: live preview in SVG, PNG or ASCII art, syntax errors marked on their
  line, nine examples, copy menu (share link, image URL, Markdown, HTML, encoded string, source), download, zoom,
  light and dark themes, Vim and Emacs keybindings, and a layout for phones.
- The editor uses the Nitor brand colours, in light and dark.
- A Style menu switches a diagram between the default look and the Nitor themes by editing its `!theme` line.
  Examples open in the Nitor style that matches the editor's light or dark theme.
- Shared links (`/uml/{encoded}`) open the diagram read-only, with a button to edit it. Old links and drafts
  saved by the previous editor still work.

### Operations

- Java 25 on the AWS Lambda `java:25` base image (Amazon Linux 2023). The image no longer contains Graphviz.
- Deployed with AWS SAM only. The Serverless Framework configuration is gone.
- The AWS Serverless Application Repository listing, which was removed, can be published again: `scripts/build-sar.py`
  repackages the container image as .zip functions with a font layer.
- New template parameters: `MemorySize` (default 2048 MB, see the README for cold start measurements),
  `ThrottlingRateLimit`, `ThrottlingBurstLimit`, `ReservedConcurrency`, `LogRetentionInDays` and `LogLevel`.
  Logs are JSON.
- Optional custom domain in an existing Route 53 hosted zone (`HostedZoneId`, `HostedZoneName` and `Subdomain`).
- Optional deployment from GitHub Actions with OpenID Connect, without stored AWS keys
  (`deploy/github-deploy-role.yml`, `.github/workflows/deploy.yml`).
- `master` is deployed to the `dev` environment automatically after CI passes, with the
  image that CI tested and scanned.
- Tests: API contract and security suites, browser tests, a container smoke test and a check for deployed APIs
  (`scripts/api-check.py`).
