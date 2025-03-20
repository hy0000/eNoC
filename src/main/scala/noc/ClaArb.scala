package noc

import spinal.core._
import spinal.lib._

case class ClaArbConfig(radix: Int, loadWidth: Int = 8){
  def newPort():Stream[Fragment[UInt]] = Stream(Fragment(UInt(loadWidth bits)))
}

// channel load aware arbitrator
class ClaArb(c: ClaArbConfig) extends Component {
  val io = new Bundle {
    val inputs = Vec(slave(c.newPort()), c.radix)
    val output = master(c.newPort())
    val chosen = out UInt(log2Up(c.radix) bits)
  }

  val locked = RegInit(False)

  val mask_proposal = Bits(c.radix bits)
  val mask_locked = Reg(Bits(c.radix bits)) init 1
  val mask_routed = Mux(locked, mask_locked, mask_proposal)
  val last_fire = io.output.fire && io.output.last

  when(io.output.valid) {
    mask_locked := mask_routed
  }

  locked setWhen io.output.valid
  locked clearWhen last_fire

  val inputs_valid = Vec(io.inputs.map(_.valid)).asBits
  io.inputs.zip(mask_routed.asBools).foreach(z => z._1.ready := z._2 & io.output.ready)
  io.output.valid := (inputs_valid & mask_routed).orR
  io.output.last := (Vec(io.inputs.map(_.last)).asBits & mask_routed).orR
  io.chosen := OHToUInt(mask_routed)

  val first = Reg(Vec(Bool(), c.radix))
  val loads_org = Vec(UInt(c.loadWidth bits), c.radix)
  val load_acc = Reg(cloneOf(loads_org))
  val loads = Reg(cloneOf(loads_org))

  for(i <- 0 until c.radix){
    when(first(i) & io.inputs(i).valid){
      loads_org(i) := io.inputs(i).fragment
    }otherwise{
      loads_org(i) := load_acc(i)
    }
    //loads_org(i) := Mux(io.inputs(i).valid, io.inputs(i).fragment, U"0")

    first(i) init True
    when(last_fire){
      when(io.inputs(i).ready){
        load_acc(i) := 0
        first(i) := True
      }elsewhen (io.inputs(i).valid) {
        load_acc(i) := load_acc(i) +| io.inputs(i).fragment
        first(i) := False
      }
    }
  }
  val max_load = loads_org.reduceBalancedTree((a, b) => Mux(a>b, a, b))
  val mask_load = Vec(loads_org.map(_ === max_load)).asBits
  val mask_valid = inputs_valid & mask_load
  io.output.fragment := loads_org.reduceBalancedTree((a, b) => a +| b)
  mask_proposal := OHMasking.roundRobin(mask_valid, mask_locked.lsb ## mask_locked.takeHigh(mask_locked.getWidth-1))
}

abstract class FairArbBaseLine extends Component {
  val nNode = 8
  val c = ClaArbConfig(2, loadWidth = 7)
  val io = new Bundle {
    val inputs = Vec(slave(c.newPort()), nNode)
    val output = master(c.newPort())
  }
}

class ClaArbBaseLine extends FairArbBaseLine {
  io.output << io.inputs.reduce{(a, b) =>
    val waa = new ClaArb(c)
    waa.io.inputs(0) << a
    waa.io.inputs(1) << b
    waa.io.output.stage()
  }
}

class RoundRobinBaseLine extends FairArbBaseLine {
  io.output << io.inputs.reduce{(a, b) =>
    StreamArbiterFactory().roundRobin.fragmentLock.on(Seq(a, b)).stage()
  }
}