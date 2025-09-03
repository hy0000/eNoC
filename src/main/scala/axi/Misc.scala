package axi

import spinal.core._
import spinal.lib._

object Axi4ChRenamer {
  def apply[T<:Data](that: Stream[T]): Unit = {
    def doIt(): Unit = {
      that.flatten.foreach(bt => {
        bt.setName(bt.getName().replace("_payload_", ""))
        bt.setName(bt.getName().replace("_valid", "valid"))
        bt.setName(bt.getName().replace("_ready", "ready"))
        if (bt.getName().startsWith("io_")) bt.setName(bt.getName().replaceFirst("io_", ""))
      })
    }
    if(Component.current == that.component)
      that.component.addPrePopTask(() => doIt())
    else
      doIt()
  }
}