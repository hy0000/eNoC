package axi

import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._
import spinal.lib.fsm._

// Axi Exclusive Access Extend

class Monitor(cfg: Axi4Config) extends Bundle {
  val valid = Bool()
  val addr = UInt(cfg.addressWidth bits)
  val size = UInt(3 bits)
  val dirty = Bool()
}

class AxiExE(cfg: Axi4Config, nMonitor: Int) extends Component {
  val io = new Bundle {
    val s = slave(Axi4(cfg))
    val m = master(Axi4(cfg))
  }
  Axi4SpecRenamer(io.s)
  Axi4SpecRenamer(io.m)

  val monitor = Vec(Reg(new Monitor(cfg)), nMonitor)
  monitor.foreach(_.valid.init(False))

  /*
  ar lock -> | clear b | ar | r | -> NORMAL
             | halt aw          |
   */

  val awHalt, arHalt = Bool()

  val fsm = new StateMachine {
    val NORMAL = makeInstantEntry()
    val EXR0, EXW0, EXR1, EXW1 = new State

  }
}
