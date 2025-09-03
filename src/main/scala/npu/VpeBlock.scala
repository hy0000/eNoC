package npu

import noc.Adapter._
import noc.Arbiter._
import noc._
import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._
import util.BB._
import axi.Axi4ChRenamer

class ArwFlit extends PackedBundle with FairArb {
  val len    = UInt(8 bits)
  val size   = UInt(3 bits)
  val burst  = Bits(2 bits)
  val lock   = Bits(1 bits)
  val qos    = Bits(4 bits)
  val user   = Bits(userWidth bits)
  val write = Bool()
  val load = UInt(8 bits)

  override def getLoad: UInt = load

  override def getLast: Bool = True

  override def setLoad(that: UInt): Unit = load := that
}

class VpeCh extends Bundle with IMasterSlave {
  val w = chA()
  val r = Stream(Axi4R(axiConfig256S))

  override def asMaster(): Unit = {
    master(w)
    slave(r)
  }
}

class VpeBlock(nPipe: Int = 1) extends Component {
  val io = new Bundle {
    val s_i = slave(Axi4ReadOnly(axiConfig256S))
    val s_d = slave(Axi4(axiConfig256S))
    val s_arw = slave(Stream(new ArwFlit))
    val s_b = master(Stream(Axi4B(axiConfig256S)))
    val m_arw = master(Stream(new ArwFlit))
    val m_b = slave(Stream(Axi4B(axiConfig256S)))
    val m = Seq.fill(4)(master(new VpeCh))
    val s = Seq.fill(4)(slave(new VpeCh))
    val vpe_id = in UInt(2 bits)
  }
  noIoPrefix()
  Axi4SpecRenamer(io.s_i)
  Axi4SpecRenamer(io.s_d)
  Seq(io.m_arw, io.s_arw, io.m_b, io.s_b).foreach(Axi4ChRenamer(_))
  (io.m ++ io.s).foreach{ch =>
    Axi4ChRenamer(ch.r)
    ch.w.payload.setPartialName("")
  }

  for(i <- 0 until 3){
    io.s(i).w.avrPipe(1) >> io.m(i+1).w
    io.m(i+1).r.avrPipe(1) >> io.s(i).r
  }
  io.s(3).w.setBlocked()
  io.s(3).r.setIdle()

  // pack w0
  val u_w_pack = new AxiWPack
  u_w_pack.io.w << io.s_d.w
  u_w_pack.io.wp >> io.m(0).w

  // s_d_arw rr arb
  val s_d_arw = Stream(Axi4Arw(axiConfig256S))
  val u_rr_arb = StreamArbiterFactory().roundRobin.build(new Axi4Ax(axiConfig256S, axiConfig256S.arwUserWidth, readOnly = false), 2)
  u_rr_arb.io.inputs(0) << io.s_d.ar.asInstanceOf[Stream[Axi4Ax]]
  u_rr_arb.io.inputs(1) << io.s_d.aw.asInstanceOf[Stream[Axi4Ax]]
  s_d_arw.arbitrationFrom(u_rr_arb.io.output)
  s_d_arw.payload.assignSomeByName(u_rr_arb.io.output.payload)
  s_d_arw.write := u_rr_arb.io.chosenOH(1)

  // s_d_arw s_i_ar fix arb
  val u_fix_arb = StreamArbiterFactory().lowerFirst.build(Axi4Arw(axiConfig256S), 2)
  u_fix_arb.io.inputs(0).arbitrationFrom(io.s_i.ar)
  u_fix_arb.io.inputs(0).payload.assignSomeByName(io.s_i.ar.payload)
  u_fix_arb.io.inputs(0).payload.write.clear()
  u_fix_arb.io.inputs(1) << s_d_arw

  // fair arb
  val s_arw_pipe = io.s_arw.avrPipe(1)
  val arw_flit = Stream(new ArwFlit)
  arw_flit.arbitrationFrom(u_fix_arb.io.output)
  arw_flit.payload.assignSomeByName(u_fix_arb.io.output.payload)
  arw_flit.load := u_fix_arb.io.output.payload.qos.asUInt.resized

  val arw = claArb(Seq(s_arw_pipe, arw_flit)).avrPipe(1)
  io.m_arw << arw

  // r return
  val r_de = StreamDemux(io.m(0).r, io.m(0).r.id(9).asUInt, 2)
  io.s_i.r << r_de(0)
  io.s_d.r << r_de(1)

  // b return
  val b_sel = io.m_b.id===io.vpe_id
  val b_de = StreamDemux(io.m_b, b_sel.asUInt, 2)
  io.s_b << b_de(0).avrPipe(2)
  io.s_d.b << b_de(1)
}

object VpeBlockVerilog extends App {
  Config.spinal.generateVerilog(new VpeBlock())
}
