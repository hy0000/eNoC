package demo

import noc.Adapter._
import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._

class Mesh4x4 extends Component {
  def ddrAxiConfig:  Axi4Config = axiConfig1024M
  def coreAxiConfig: Axi4Config = axiConfig1024S

  val io = new Bundle {
    val ddr = Seq.fill(16)(master(Axi4(ddrAxiConfig)))
    val core = Seq.fill(16)(slave(Axi4(coreAxiConfig)))
  }
  stub()
  /*
  val u_die = Seq.fill(4)(new SingleDie1024)
  val dieId = Seq(0, 1, 3, 2)
  for(i <- 0 until 4){
    for(j <- 0 until 4){
      io.ddr(i*4+j) << u_die(i).io.ddr(j)
      io.core(i*4+j) >> u_die(i).io.core(j)
      u_die(i).io.ocm(j).setBlocked()
    }
    u_die(i).io.die := dieId(i)
    u_die(i).io.ucie_p.ni << u_die((i+1) % 4).io.ucie_n.no
    u_die(i).io.ucie_p.wi << u_die((i+1) % 4).io.ucie_n.wo
    u_die(i).io.ucie_p.no >> u_die((i+1) % 4).io.ucie_n.ni
    u_die(i).io.ucie_p.wo >> u_die((i+1) % 4).io.ucie_n.wi
  }
   */
}
