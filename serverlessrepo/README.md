# PlantUML Serverless

An API Gateway + Lambda service for rendering PlantUML diagrams. 

> [!WARNING]
> **This project is unmaintained.** It is built on an old version of PlantUML that has known
> security vulnerabilities, such as server-side request forgery (SSRF) and reading files from the server it runs on.
> Don't expose a deployment of it to untrusted users or render untrusted diagram sources with it. If you use it
> anyway, upgrade PlantUML to the latest release first.

To try your own deployment, see the stack outputs after deploying for UI and example diagram links.

A basic UI is provided at the root path: https://{apigw endpoint}/plantuml/.

## Drop in replacement for official PlantUML server

This can be used as a drop in replacement for scenarios
where http://www.plantuml.com/plantuml is used a a rendering endpoint. You can avoid sending the diagram source to a server outisde your control and use an encrypted HTTPS endpoint for the diagram traffic.

This doesn't support everything the official PlantUML server does but should be good for most intents and purposes (PNG, SVG and TXT rendering).

For example, to have Visual Studio Code PlantUML plugin render using your own serverless deployment, set the following properties in vscode for the plugin: 

```json
    "plantuml.render": "PlantUMLServer",
    "plantuml.server": "https://your-endpoint-here"
```

## Details for API usage

The plantuml text to render needs to be encoded as described here: <http://plantuml.com/pte>. The UI does the encoding and you can see the encoded source in the URL for the rendered diagram. Also, have a look at <https://github.com/markushedvall/node-plantuml> to encode with a CLI.

Make requests like this: https://{apigw endpoint}/png/{encoded plantuml}

## Example Diagrams

Example PNG diagram: https://{apigw endpoint}/png/SyfFKj2rKt3CoKnELR1Io4ZDoSa70000

SVG format is also supported: https://{apigw endpoint}/svg/SyfFKj2rKt3CoKnELR1Io4ZDoSa70000

Made with ❤️ by [@mmajis](https://twitter.com/mmajis) at [@NitorCreations](https://twitter.com/NitorCreations). Available on the [AWS Serverless Application Repository](https://aws.amazon.com/serverless)

## License

GNU General Public License v3.0 only (GPL-3.0)