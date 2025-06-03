package noc2

import noc._
import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._
import spinal.lib.fsm._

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

case class Adapter256() extends Component {
  import Adapter._
  import PkgEnum._
  val mAxiConfig = axiConfig1024M.copy(dataWidth = 256)
  val sAxiConfig = axiConfig1024S.copy(dataWidth = 256)
  val io = new Bundle {
    val li = master(Stream(Fragment(Bits(256 bits))))
    val lo = slave(Stream(Fragment(Bits(256 bits))))
    val m = master(Axi4(mAxiConfig))
    val s = slave(Axi4(sAxiConfig))
    val coor = in(IntraCoor())
  }
  val localFifoDepth = 4
  Axi4SpecRenamer(io.m)
  Axi4SpecRenamer(io.s)

  val u_ar_mapping, u_aw_mapping = AddrMapping()
  val mrq = io.m.r.queue(16)

  val unpack_fsm = new StateMachine {
    val HEAD = new State with EntryPoint
    val W, R = new State

    val flit = Flit256()
    flit.unpack(io.lo.payload)
    val first = io.lo.isFirst
    val flit_buffered = RegNextWhen(flit, first)
    val ax_id = axiIdExtend(flit.head.src, flit.ax.id, 0)

    io.m.ar.id := ax_id
    io.m.aw.id := ax_id
    io.m.ar.payload.assignUnassignedByName(flit.ax)
    io.m.ar.payload.assignUnassignedByName(io.m.ar.payload.getZero)
    io.s.b.payload.assignUnassignedByName(flit.ax)
    io.m.aw.payload.assignUnassignedByName(flit.ax)
    io.m.aw.payload.assignUnassignedByName(io.m.aw.payload.getZero)
    io.s.r.data := io.lo.payload
    io.s.r.last := io.lo.last
    io.s.r.payload.assignUnassignedByName(flit_buffered.ax)
    io.m.w.data := io.lo.payload
    io.m.w.strb.setAll() // TODO
    io.m.w.last := io.lo.last

    io.m.ar.valid := False
    io.m.aw.valid := False
    io.m.w.valid := False
    io.s.r.valid := False
    io.s.b.valid := False
    io.lo.ready := False

    HEAD.whenIsActive{
      when(io.lo.valid){
        switch(flit.head.pkg){
          is(N_AR.id){
            io.m.ar.valid := True
            io.lo.ready := io.m.ar.ready
          }
          is(N_B.id){
            io.s.b.valid := True
            io.lo.ready := io.s.b.ready
          }
          is(W_AWW1024.id){
            io.m.aw.valid := True
            io.lo.ready := io.m.aw.ready
            when(io.lo.ready){ goto(W) }
          }
          is(W_R1024.id){
            io.lo.ready := True
            goto(R)
          }
        }
      }
    }

    W.whenIsActive{
      io.m.w.valid := io.lo.valid
      io.lo.ready := io.m.w.ready
      when(io.lo.lastFire){
        goto(HEAD)
      }
    }

    R.whenIsActive{
      io.s.r.valid := io.lo.valid
      io.lo.ready := io.s.r.ready
      when(io.lo.lastFire){
        goto(HEAD)
      }
    }
  }

  val s_aww_pack_fsm = new StateMachine {
    val AW = new State with EntryPoint
    val W = new State

    u_aw_mapping.io.addr_i := io.s.aw.addr
    val flit = Flit256()
    flit.ax.addr := u_aw_mapping.io.addr_o
    flit.ax.strb.setAll()
    flit.ax.assignUnassignedByName(io.s.aw.payload)
    flit.ax.assignUnassignedByName(flit.ax.getZero)
    val noc = cloneOf(io.li)
    noc.valid := False
    noc.payload.clearAll()
    io.s.aw.ready.clear()
    io.s.w.ready.clear()

    flit.head.hop  := 0
    flit.head.dest := u_aw_mapping.io.dest
    flit.head.src  := io.coor
    flit.head.rid  := u_aw_mapping.io.dest.rid
    flit.head.load := 1
    flit.head.pkg  := W_AWW1024.id
    flit.head.last := False

    AW.whenIsActive{
      noc.valid := io.s.aw.valid
      noc.last := False
      noc.fragment := flit.packed.resized
      io.s.aw.ready := noc.ready
      when(noc.fire){
        goto(W)
      }
    }

    W.whenIsActive{
      noc.valid := io.s.w.valid
      noc.last := io.s.w.last
      noc.fragment := io.s.w.data
      io.s.w.ready := noc.ready
      when(noc.lastFire){
        goto(AW)
      }
    }
  }

  val m_r_pack_fsm = new StateMachine {
    val HEAD = new State with EntryPoint
    val R = new State
    val (_, dest, id) = axiIdSplit(mrq.id)
    val noc = cloneOf(io.lo)
    noc.valid := False
    noc.payload.clearAll()
    mrq.ready.clear()
    val flit = Flit256()
    flit.ax.id := id
    flit.ax.assignUnassignedByName(mrq.payload)
    flit.ax.assignUnassignedByName(flit.ax.getZero)
    flit.head.hop  := 0
    flit.head.dest := dest
    flit.head.src  := io.coor
    flit.head.rid  := dest.rid
    flit.head.load := 1
    flit.head.pkg  := W_R1024.id
    flit.head.last := True

    HEAD.whenIsActive{
      noc.valid := mrq.valid
      noc.last := False
      noc.fragment := flit.packed.resized
      when(noc.fire){
        goto(R)
      }
    }

    R.whenIsActive{
      noc.valid := mrq.valid
      noc.last := mrq.last
      noc.fragment := mrq.data
      mrq.ready := noc.ready
      when(noc.lastFire){
        goto(HEAD)
      }
    }
  }

  val m_b_pack = new Area {
    val (_, dest, id) = axiIdSplit(io.m.b.id)
    val flit = Flit256()
    flit.ax.id := id
    flit.ax.assignUnassignedByName(io.m.b.payload)
    flit.ax.assignUnassignedByName(flit.ax.getZero)
    flit.head.hop  := 0
    flit.head.dest := dest
    flit.head.src  := io.coor
    flit.head.rid  := dest.rid // TODO: path gen
    flit.head.load := 1
    flit.head.pkg  := N_B.id
    flit.head.last := True

    val noc = cloneOf(io.lo)
    noc.arbitrationFrom(io.m.b)
    noc.fragment := flit.packed.resized
    noc.last := True
  }

  val s_ar_pack = new Area {
    val ar = io.s.ar
    u_ar_mapping.io.addr_i := ar.addr
    val flit = Flit256()
    flit.ax.addr := u_ar_mapping.io.addr_o
    flit.ax.assignUnassignedByName(ar.payload)
    flit.ax.assignUnassignedByName(flit.ax.getZero)
    flit.head.hop  := 0
    flit.head.dest := u_ar_mapping.io.dest
    flit.head.src  := io.coor
    flit.head.rid  := u_ar_mapping.io.dest.rid // TODO: path gen
    flit.head.load := 1
    flit.head.pkg  := N_AR.id
    flit.head.last := True
    flit.packed
    val noc = cloneOf(io.li)
    noc.arbitrationFrom(ar)
    noc.fragment := flit.packed.resized
    noc.last := True
  }

  val i_ports = Seq(
    s_aww_pack_fsm.noc,
    m_r_pack_fsm.noc,
    m_b_pack.noc,
    s_ar_pack.noc
  )

  io.li << StreamArbiterFactory().roundRobin.fragmentLock.on(i_ports)
}

class Axi4Demux4(axiConfig: Axi4Config, awPending: Int = 8) extends Component {
  val io = new Bundle {
    val input = slave(Axi4(axiConfig))
    val outputs = Vec(master(Axi4(axiConfig)), 4)
  }

  val awSel = io.input.aw.addr(23 downto 22).asBits.asUInt
  val awFork = StreamFork2(io.input.aw)
  val awDe = StreamDemux(awFork._1, awSel, 4)
  val wSel = awFork._2.translateWith(awSel).queue(awPending)
  val wHalt = io.input.w.haltWhen(!wSel.valid)
  val wDe = StreamDemux(wHalt, wSel.payload, 4)
  wSel.ready := wHalt.last && wHalt.fire

  val arSel = io.input.ar.addr(23 downto 22).asBits.asUInt
  val arDe = StreamDemux(io.input.ar, arSel, 4)

  for(i <- io.outputs.indices){
    awDe(i).queue(16) >> io.outputs(i).aw
    wDe(i).queue(32) >> io.outputs(i).w
    arDe(i).queue(16) >> io.outputs(i).ar
  }

  io.input.r << StreamArbiterFactory().transactionLock.roundRobin.on(io.outputs.map(_.r))
  io.input.b << StreamArbiterFactory().transactionLock.roundRobin.on(io.outputs.map(_.b))
}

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