// Example diagrams for the Examples menu. The end-to-end tests render every one of them,
// so they must stay valid under the server's sandbox (no local files, no URLs).

export interface Example {
  id: string;
  name: string;
  source: string;
}

export const EXAMPLES: readonly Example[] = [
  {
    id: "sequence",
    name: "Sequence",
    source: `@startuml
title Ordering a coffee
autonumber

actor Customer
participant "Ordering app" as App
participant "Payment service" as Pay
database Orders

Customer -> App : Choose a flat white
App -> Pay : Authorize 4.50 EUR
activate Pay
Pay --> App : Authorized
deactivate Pay
App -> Orders : Store order
App --> Customer : Ready in 4 minutes

note right of Customer
  Ctrl+Enter renders,
  the preview also updates
  as you type.
end note
@enduml
`,
  },
  {
    id: "class",
    name: "Class",
    source: `@startuml
skinparam classAttributeIconSize 0

interface Renderer {
  +render(source: String): Image
}

abstract class Diagram {
  #source: String
  +type(): DiagramType
}

class SequenceDiagram
class ClassDiagram
enum DiagramType {
  SEQUENCE
  CLASS
  ACTIVITY
}

Diagram <|-- SequenceDiagram
Diagram <|-- ClassDiagram
Diagram --> DiagramType
Renderer ..> Diagram : uses
@enduml
`,
  },
  {
    id: "activity",
    name: "Activity",
    source: `@startuml
start
:Receive pull request;
if (Tests pass?) then (yes)
  :Request review;
  while (Changes requested?) is (yes)
    :Update branch;
  endwhile (no)
  :Merge;
else (no)
  :Fix the build;
  stop
endif
:Deploy to production;
stop
@enduml
`,
  },
  {
    id: "component",
    name: "Component",
    source: `@startuml
left to right direction

actor User
node "API Gateway" as Gateway
package "AWS Lambda" {
  component "Render functions" as Render
  component "Syntax check" as Check
}
cloud "PlantUML library" as Lib

User --> Gateway : HTTPS
Gateway --> Render
Gateway --> Check
Render --> Lib
Check --> Lib
@enduml
`,
  },
  {
    id: "state",
    name: "State",
    source: `@startuml
[*] --> Draft
Draft --> InReview : submit
InReview --> Draft : request changes
InReview --> Approved : approve
Approved --> Published : publish
Published --> [*]

state InReview {
  [*] --> Waiting
  Waiting --> Reviewing : reviewer assigned
}
@enduml
`,
  },
  {
    id: "usecase",
    name: "Use case",
    source: `@startuml
left to right direction
actor Author
actor Reader

rectangle "Documentation site" {
  usecase "Write a page" as Write
  usecase "Embed a diagram" as Embed
  usecase "Read a page" as Read
}

Author --> Write
Author --> Embed
Reader --> Read
Embed ..> Write : <<extends>>
@enduml
`,
  },
  {
    id: "c4",
    name: "C4 container",
    source: `@startuml
!include <C4/C4_Container>

Person(user, "Developer", "Writes diagrams in their editor")
System_Boundary(sys, "PlantUML Serverless") {
  Container(api, "API Gateway", "REST API", "Routes requests")
  Container(fn, "Render functions", "AWS Lambda, Java 25", "Render PNG, SVG and text")
}

Rel(user, api, "Requests diagrams", "HTTPS")
Rel(api, fn, "Invokes")
@enduml
`,
  },
  {
    id: "mindmap",
    name: "Mind map",
    source: `@startmindmap
* Diagram types
** UML
*** Sequence
*** Class
*** Activity
** Other
*** Mind map
*** Gantt
*** JSON
@endmindmap
`,
  },
  {
    id: "json",
    name: "JSON",
    source: `@startjson
{
  "service": "plantuml-serverless",
  "formats": ["svg", "png", "txt"],
  "sandbox": true,
  "limits": { "encoded": 16384, "decoded": 524288 }
}
@endjson
`,
  },
];

export const DEFAULT_EXAMPLE = EXAMPLES[0]!;
