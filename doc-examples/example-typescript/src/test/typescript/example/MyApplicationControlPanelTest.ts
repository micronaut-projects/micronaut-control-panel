import { ApplicationContext } from "java:io.micronaut.context";
import { ControlPanelConfiguration } from "java:io.micronaut.controlpanel.core.config";
import { HttpClient } from "java:io.micronaut.http.client";
import { Client } from "java:io.micronaut.http.client.annotation";
import { Qualifiers } from "java:io.micronaut.inject.qualifiers";
import { MicronautTest } from "java:io.micronaut.test.extensions.junit5.annotation";
import { Inject } from "java:jakarta.inject";
import { Assertions, Test } from "java:org.junit.jupiter.api";
import { MyApplicationControlPanel } from "./MyApplicationControlPanel";

const TEXT = "This is an application-provided control panel. This text is coming from the body.";

@MicronautTest
export class MyApplicationControlPanelTest {

    @Inject
    private context!: ApplicationContext;

    @Inject
    private panel!: MyApplicationControlPanel;

    @Inject @Client("/")
    private client!: HttpClient;

    @Test
    itIsConfiguredCorrectly(): void {
        const configuration = this.context.getBean(ControlPanelConfiguration, Qualifiers.byName(this.panel.getName()));
        Assertions.assertTrue(configuration.isEnabled(), "Control panel should be enabled");

        Assertions.assertEquals("My Application Control Panel", this.panel.getTitle());
        Assertions.assertEquals("fa-plug", this.panel.getIcon());
        Assertions.assertEquals(10, this.panel.getOrder());

        Assertions.assertEquals(TEXT, this.panel.getBody().text);
    }

    @Test
    async itsViewsReadTheBody(): Promise<void> {
        const list = (await this.client.retrieve("/control-panel/categories/my-application"))!;
        Assertions.assertTrue(list.includes("This is the body of the application-provided control panel"), list);

        const detail = (await this.client.retrieve("/control-panel/my-application"))!;
        Assertions.assertTrue(detail.includes(TEXT), detail);
    }
}
