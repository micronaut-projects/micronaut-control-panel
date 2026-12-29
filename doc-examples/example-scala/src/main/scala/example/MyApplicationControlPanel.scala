package example

import io.micronaut.controlpanel.core.{AbstractControlPanel, ControlPanel}
import io.micronaut.controlpanel.core.config.ControlPanelConfiguration
import io.micronaut.core.annotation.ReflectiveAccess
import jakarta.inject.{Named, Singleton}

//tag::class[]
@Singleton
class MyApplicationControlPanel(@Named(MyApplicationControlPanel.Name) configuration: ControlPanelConfiguration)
  extends AbstractControlPanel[MyApplicationControlPanel.Body](MyApplicationControlPanel.Name, configuration): // <1> <3>

  override def getBody: MyApplicationControlPanel.Body =
    MyApplicationControlPanel.Body("This is an application-provided control panel. This text is coming from the body.")

  override def getCategory: ControlPanel.Category =
    ControlPanel.Category(MyApplicationControlPanel.Name, "My Application", "fas fa-copy", 1) // <4>

object MyApplicationControlPanel:
  final val Name = "my-application" // <2>

  @ReflectiveAccess // <5>
  case class Body(text: String)
//end::class[]
