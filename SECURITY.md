# Security policy

## Reporting a vulnerability

Please report vulnerabilities privately through GitHub: open the repository's **Security** tab
and choose **Report a vulnerability**. Do not open a public issue for a security problem.

Include the request (or the diagram source) that shows the problem and what you expected to
happen.

## Supported versions

Only the latest release and the `master` branch get security fixes. Releases before the 2026
modernization (v0.3.1 and older) are not safe to run: see the [changelog](CHANGELOG.md).

## Security model

The service renders untrusted diagram sources, so it assumes every request is hostile:

- PlantUML runs with the `SANDBOX` security profile, and the service refuses to start under any
  other profile. Diagrams cannot read environment variables (`%getenv`), local files or URLs.
- Requests are size limited, and the functions have no AWS permissions beyond writing their logs.
- SVG and HTML responses carry a restrictive Content-Security-Policy.

The test suite checks each of these (`src/test/java/com/nitor/plantuml/contract/SecurityTest.java`
and friends), and CI scans the container image for known vulnerabilities on every change and
once a week.
