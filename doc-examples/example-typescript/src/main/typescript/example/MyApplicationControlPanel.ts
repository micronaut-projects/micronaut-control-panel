import { AbstractControlPanel, ControlPanel } from "java:io.micronaut.controlpanel.core";
import { ControlPanelConfiguration } from "java:io.micronaut.controlpanel.core.config";
import { Introspected, ReflectiveAccess } from "java:io.micronaut.core.annotation";
import { Named, Singleton } from "java:jakarta.inject";

//tag::class[]
const NAME = "my-application"; // <2>

@ReflectiveAccess // <5>
@Introspected
export class Body {
    constructor(readonly text: string) {
    }
}

@Singleton
export class MyApplicationControlPanel extends AbstractControlPanel<Body> { // <1>

    constructor(@Named(NAME) configuration: ControlPanelConfiguration) {
        // the value of NAME: super(...) of a Java class takes parameters and literals only
        super("my-application", configuration); // <3>
    }

    override getBody(): Body {
        return new Body("This is an application-provided control panel. This text is coming from the body.");
    }

    override getCategory(): ControlPanel.Category {
        return new ControlPanel.Category(NAME, "My Application", "fas fa-copy", 1); // <4>
    }
}
//end::class[]
