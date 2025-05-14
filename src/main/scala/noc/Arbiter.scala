package noc

import spinal.core._
import spinal.lib._

object Arbiter {
  private def arbGen(inputs: Seq[Stream[Flit]], isCla: Boolean): Stream[Flit] = {
    val ret = cloneOf(inputs.head)
    val radix = inputs.size
    val loadWidth = inputs.head.head.load.getWidth
    val u_arb = if(isCla){
      new ClaArb(radix, loadWidth)
    } else{
      new MaxLoadArb(radix, loadWidth)
    }.asInstanceOf[ArbIo]

    for(i <- 0 until radix){
      u_arb.io.inputs.valid(i) := inputs(i).valid
      u_arb.io.inputs.load(i) := inputs(i).head.load
      u_arb.io.inputs.last(i) := inputs(i).head.last
      inputs(i).ready := u_arb.io.inputs.ready(i)
    }

    val mux_payload = MuxOH(u_arb.io.chosen_oh, inputs.map(_.payload))

    ret.valid := u_arb.io.output.valid
    ret.head.load := u_arb.io.output.load
    ret.head.last := u_arb.io.output.last
    ret.payload.assignUnassignedByName(mux_payload)
    u_arb.io.output.ready := ret.ready
    ret
  }

  def claArb(inputs: Seq[Stream[Flit]]): Stream[Flit] = arbGen(inputs, isCla = true)

  def maxLoadArb(inputs: Seq[Stream[Flit]]): Stream[Flit] = arbGen(inputs, isCla = false)
}

abstract class ArbIo(radix: Int, loadWidth: Int) extends Component {
  val io = new Bundle {
    val inputs = new Bundle {
      val valid, last = in Bits(radix bits)
      val load = in Vec(UInt(loadWidth bits), radix)
      val ready = out Bits(radix bits)
    }
    val output = new Bundle {
      val valid, last = out Bool()
      val load = out UInt(loadWidth bits)
      val ready = in Bool()
    }
    val last_fire = out Bool()
    val chosen_oh = out Bits(radix bits)
  }
}

class MaxLoadArb(radix: Int, loadWidth: Int = 8) extends ArbIo(radix, loadWidth) {
  val locked = RegInit(False)

  val mask_proposal = Bits(radix bits)
  val mask_locked = Reg(Bits(radix bits)) init 1
  val mask_routed = Mux(locked, mask_locked, mask_proposal)
  val last_fire = io.output.valid && io.output.ready && io.output.last

  when(io.output.valid) {
    mask_locked := mask_routed
  }

  locked setWhen io.output.valid
  locked clearWhen last_fire

  io.inputs.ready := mask_routed & B(io.output.ready, radix)
  io.output.valid := (io.inputs.valid & mask_routed).orR
  io.output.last := (io.inputs.last & mask_routed).orR
  io.chosen_oh := mask_routed

  val max_load = io.inputs.load.reduceBalancedTree((a, b) => Mux(a>b, a, b))
  val mask_load = Vec(io.inputs.load.map(_ === max_load)).asBits
  val mask_valid = io.inputs.valid & mask_load
  io.output.load := max_load
  mask_proposal := OHMasking.roundRobin(mask_valid, mask_locked.lsb ## mask_locked.takeHigh(mask_locked.getWidth-1))
  io.last_fire := last_fire
}

// channel load aware arbitrator
class ClaArb(radix: Int, loadWidth: Int = 8) extends ArbIo(radix, loadWidth) {
  val u_max_load_arb = new MaxLoadArb(radix, loadWidth)

  val first = Reg(Vec(Bool(), radix))
  val loads_org = Vec(UInt(loadWidth bits), radix)
  val loads_acc = Reg(cloneOf(loads_org))
  val loads = cloneOf(loads_org)
  val last_fire = u_max_load_arb.io.last_fire

  for(i <- 0 until radix) {
    loads_org(i) := Mux(io.inputs.valid(i), io.inputs.load(i), U"0")

    first(i) init True
    loads_acc(i) init 0
    when(last_fire) {
      when(io.inputs.ready(i)) {
        loads_acc(i) := 0
        first(i) := True
      } otherwise {
        loads_acc(i) := loads_acc(i) +| loads_org(i)
        first(i) := !io.inputs.valid(i)
      }
    }

    loads(i) := Mux(first(i), loads_org(i), loads_acc(i))
  }

  u_max_load_arb.io.inputs.valid := io.inputs.valid
  u_max_load_arb.io.inputs.load := loads
  u_max_load_arb.io.inputs.last := io.inputs.last
  io.inputs.ready := u_max_load_arb.io.inputs.ready

  io.output.valid := u_max_load_arb.io.output.valid
  io.output.last := u_max_load_arb.io.output.last
  io.output.load := loads_org.reduceBalancedTree((a, b) => a +| b)
  u_max_load_arb.io.output.ready := io.output.ready
  io.chosen_oh := u_max_load_arb.io.chosen_oh
}

abstract class FairArbBaseLine extends Component {
  val nNode = 8
  val radix = 2
  val loadWidth = 6
  val io = new Bundle {
    val inputs = Vec(slave(Stream(Fragment(UInt(loadWidth bits)))), nNode)
    val output = master(Stream(Fragment(UInt(loadWidth bits))))
  }

  def connectFunc(a: Stream[Fragment[UInt]], b: Stream[Fragment[UInt]]): Stream[Fragment[UInt]] = {
    val u_arb = new ClaArb(radix, loadWidth)
    u_arb.io.inputs.valid(0) := a.valid
    u_arb.io.inputs.load(0) := a.fragment
    u_arb.io.inputs.last(0) := a.last
    a.ready := u_arb.io.inputs.ready(0)

    u_arb.io.inputs.valid(1) := b.valid
    u_arb.io.inputs.load(1) := b.fragment
    u_arb.io.inputs.last(1) := b.last
    b.ready := u_arb.io.inputs.ready(1)

    val ret = cloneOf(a)
    ret.valid := u_arb.io.output.valid
    ret.last := u_arb.io.output.last
    ret.fragment := u_arb.io.output.load
    u_arb.io.output.ready := ret.ready
    ret.stage()
  }
}

class ClaArbBaseLine extends FairArbBaseLine {
  io.output << io.inputs.reduce(connectFunc)
}

class RoundRobinBaseLine extends FairArbBaseLine {
  io.output << io.inputs.reduce{(a, b) =>
    StreamArbiterFactory().roundRobin.fragmentLock.on(Seq(a, b)).stage()
  }
}

class ClaArbBaseLine2D extends FairArbBaseLine {
  val xOut = io.inputs.grouped(nNode/4).map(g => g.reduce(connectFunc))
  io.output << xOut.reduce(connectFunc)
}