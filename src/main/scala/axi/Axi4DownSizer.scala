package axi

import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._

class Axi4DownSizer(sCfg: Axi4Config) extends Component {
  val mCfg = sCfg.copy(dataWidth = 256)
  val io = new Bundle {
    val s = slave(Axi4(sCfg))
    val m = master(Axi4(mCfg))
  }
  Axi4SpecRenamer(io.s)
  Axi4SpecRenamer(io.m)
  io.m.ar.arbitrationFrom(io.s.ar)
  io.m.ar.size := Axi4.size.BYTE_32.asUInt
  io.m.ar.len := (((io.s.ar.len+1)<<2)-1).resized
  io.m.ar.payload.assignUnassignedByName(io.s.ar.payload)
  io.m.aw.arbitrationFrom(io.s.aw)
  io.m.aw.size := Axi4.size.BYTE_32.asUInt
  io.m.aw.len := (((io.s.aw.len+1)<<2)-1).resized
  io.m.aw.payload.assignUnassignedByName(io.s.aw.payload)
  val (w_repeat, w_cnt) = io.s.w.repeat(4)
  io.m.w.arbitrationFrom(w_repeat)
  io.m.w.data := io.s.w.data.subdivideIn(256 bits)(w_cnt)
  io.m.w.strb := io.s.w.strb.subdivideIn(32 bits)(w_cnt)
  io.m.w.last := w_cnt===3 && io.s.w.last
  val r_cnt = Counter(4, inc = io.m.r.fire)
  val rDe = StreamDemux(io.m.r, r_cnt, 4).map(_.queue(16))
  io.s.r.arbitrationFrom(StreamJoin(rDe))
  io.s.r.data := rDe.map(_.data).reduce((a, b) => b ## a)
  io.s.r.resp := rDe.last.resp
  io.s.r.id := rDe.last.id
  io.s.r.last := rDe.last.last
  io.s.b << io.m.b
}

/*
case class AxiAdapter2() extends Component {
  import Adapter._

  val mConfig256 = axiConfig1024M.copy(dataWidth = 256)

  val io = new Bundle {
    val li = Seq.fill(4)(master(Stream(Fragment(Bits(256 bits)))))
    val lo = Seq.fill(4)(slave(Stream(Fragment(Bits(256 bits)))))
    val m = Seq.fill(4)(master(Axi4(mConfig256)))
    val s = slave(Axi4(axiConfig1024S))
    val coor = in(IntraCoor())
  }
  val localFifoDepth = 4
  io.m.map(Axi4SpecRenamer(_))
  Axi4SpecRenamer(io.s)

  val u_s_demux = new Axi4Demux4(axiConfig1024S)
  val u_down_sizer = Seq.fill(4)(new Axi4DownSizer(axiConfig1024S))
  val u_adapter = Seq.fill(4)(Adapter256())

  u_s_demux.io.input << io.s

  for(i <- 0 until 4){
    u_down_sizer(i).io.s << u_s_demux.io.outputs(i)
    u_adapter(i).io.s << u_down_sizer(i).io.m
    u_adapter(i).io.li >> io.li(i)
    u_adapter(i).io.lo << io.lo(i)
    u_adapter(i).io.m >> io.m(i)
    u_adapter(i).io.coor := io.coor
  }
}
 */