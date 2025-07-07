package axi

import spinal.core._
import spinal.lib.bus.amba4.axi._
import spinal.lib._

case class Axi4Arbiter(inputConfig: Axi4Config, n: Int) extends Component {
  val outputConfig = inputConfig.copy(idWidth = log2Up(n)+inputConfig.idWidth)
  val io = new Bundle {
    val inputs = Vec(slave(Axi4(inputConfig)), n)
    val output = master(Axi4(outputConfig))
  }
  (Seq(io.output)++io.inputs).foreach(Axi4SpecRenamer(_))

  val u_r_arb = new Axi4ReadOnlyArbiter(outputConfig, n)
  val u_w_arb = new Axi4WriteOnlyArbiterSync(outputConfig, n)

  for(i <- 0 until n){
    io.inputs(i) >> u_r_arb.io.inputs(i)
    io.inputs(i) >> u_w_arb.io.inputs(i)
  }
  io.output << u_r_arb.io.output
  io.output << u_w_arb.io.output
}
