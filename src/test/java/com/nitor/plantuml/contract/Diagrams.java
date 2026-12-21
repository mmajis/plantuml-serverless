package com.nitor.plantuml.contract;

/** Diagram sources shared by the tests. */
final class Diagrams {

    /** A valid sequence diagram. Sequence diagrams never need a layout engine. */
    static final String SEQUENCE = "@startuml\nBob -> Alice : hello\n@enduml";

    /** Another valid diagram, for ETag comparisons. */
    static final String OTHER_SEQUENCE = "@startuml\nAlice -> Bob : hi there\n@enduml";

    /** The body of {@link #SEQUENCE} without the start and end lines. */
    static final String SEQUENCE_WITHOUT_START_END = "Bob -> Alice : hello";

    /** A sequence diagram with a hyperlink, which produces an image map entry. */
    static final String SEQUENCE_WITH_LINK =
            "@startuml\nBob -> Alice : [[https://example.com/target hello]]\n@enduml";

    /** A valid class diagram. */
    static final String CLASS = "@startuml\nclass Foo\nclass Bar\nFoo --> Bar\n@enduml";

    /** Invalid syntax on line 2 (counted from 0: the @startuml line is line 0). */
    static final String SYNTAX_ERROR = "@startuml\nthis is not valid plantuml\n@enduml";

    /** A valid mind map. The current code reports these as errors (decision D4: kept as is). */
    static final String MINDMAP = "@startmindmap\n* root\n** child\n@endmindmap";

    /**
     * "Bob -> Alice : hello" encoded by a third-party PlantUML client; the template.yml
     * ExampleDiagram output uses it.
     */
    static final String EXTERNALLY_ENCODED = "SyfFKj2rKt3CoKnELR1Io4ZDoSa70000";

    private Diagrams() {
    }
}
