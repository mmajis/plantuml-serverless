# PlantUML Serverless

Your own [PlantUML](https://plantuml.com) server on API Gateway and Lambda: a rendering API and a web editor.
Diagram sources stay in your AWS account, and there are no servers to run.

- **PNG, SVG and text output**, with the same URL format as the official PlantUML server
- **Web editor** with live preview at the root of the API
- **Sandboxed**: diagrams can't read files or environment variables, or fetch URLs. The PlantUML standard library
  (such as `!include <C4/C4_Container>`) and themes work
- **No Graphviz needed**: PlantUML's built-in Smetana engine does the layout

## After deploying

The stack outputs have the address of your deployment:

- `ApiUrl`: the API. Open it with a `/` at the end for the editor
- `ExampleDiagram`: an example diagram

**The API is public**: anyone who knows the URL can render diagrams with it, at your cost. Requests are throttled
(`ThrottlingRateLimit`, `ThrottlingBurstLimit`), and `ReservedConcurrency` can limit it further.

## Use it from your tools

Any tool that takes a PlantUML server URL can use it. For example, in the Visual Studio Code PlantUML extension:

```json
"plantuml.render": "PlantUMLServer",
"plantuml.server": "https://{your API}/plantuml"
```

Diagram URLs are `{ApiUrl}/svg/{encoded diagram}`, and the same with `png` and `txt`. PlantUML describes
[the encoding](https://plantuml.com/text-encoding).

## Parameters

All of them have defaults. The most useful ones:

| Parameter | Default | Purpose |
|---|---|---|
| `MemorySize` | 2048 | Memory per function in MB. More memory also means more CPU, so diagrams render faster |
| `ThrottlingRateLimit` | 50 | Requests per second for the whole API |
| `HostedZoneId`, `HostedZoneName`, `Subdomain` | empty | Serve the API on your own domain, in an existing Route 53 hosted zone |

The [project's README](https://github.com/mmajis/plantuml-serverless#deploy) describes the rest.

## Updates

AWS keeps the Java runtime patched. PlantUML, the other libraries and the fonts are updated when you deploy a new version of
this application.

## License

GNU General Public License v3.0 only. The fonts and font libraries have their own licences, which are included in the
`FontsLayer` layer.
