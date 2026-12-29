package example

import io.micronaut.context.ApplicationContext
import io.micronaut.controlpanel.core.config.ControlPanelConfiguration
import io.micronaut.inject.qualifiers.Qualifiers
import org.junit.jupiter.api.Assertions.{assertEquals, assertTrue}
import org.junit.jupiter.api.Test

import scala.util.Using

class MyApplicationControlPanelTest:

  @Test
  def itIsConfiguredCorrectly(): Unit =
    Using.resource(ApplicationContext.run()) { ctx =>
      // When: retrieve the panel and its configuration
      val panel = ctx.getBean(classOf[MyApplicationControlPanel])
      val cfg = ctx.getBean(classOf[ControlPanelConfiguration], Qualifiers.byName(panel.getName))

      // Then: configuration is enabled
      assertTrue(cfg.isEnabled, "Control panel should be enabled")

      // And: panel properties match configuration/application.yml
      assertEquals("My Application Control Panel", panel.getTitle)
      assertEquals("fa-plug", panel.getIcon)
      assertEquals(10, panel.getOrder)

      // And: body content matches implementation
      assertEquals("This is an application-provided control panel. This text is coming from the body.", panel.getBody.text)
    }
