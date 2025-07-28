package noc

import spinal.core._
import spinal.lib.bus.amba4.axi._
import spinal.lib.bus.amba4.axilite._
import spinal.lib._
import spinal.lib.fsm._
import Adapter._
import axi.Axi4Interleave

class FlitAxiBase extends PackedBundle {
  val head   = FlitHead()
  val addr   = UInt(inNocAddrWidth bits)
  val id     = UInt(inNocIdWidth bits)
}

class FlitAxi extends FlitAxiBase {
  val region = Bits(4 bits)
  val len    = UInt(8 bits)
  val size   = UInt(3 bits)
  val burst  = Bits(2 bits)
  val lock   = Bits(1 bits)
  val cache  = Bits(4 bits)
  val qos    = Bits(4 bits)
  val prot   = Bits(3 bits)
  val resp   = Bits(2 bits)
  val user   = Bits(userWidth bits)
}

class FlitAxi32 extends FlitAxiBase {
  val data = Bits(32 bits)
}

class FlitAxi256 extends FlitAxi {
  val strb   = Bits(128 bits).packTo(255)
}

case class AxiAww32(axi4Config: Axi4Config) extends Bundle {
  val addr = UInt(32 bits)
  val data = Bits(32 bits)
  val strb = Bits(4 bits)
  val id   = UInt(axi4Config.idWidth bits)
}

case class Axi32(axi4Config: Axi4Config) extends Bundle with IMasterSlave {
  val aww = Stream(AxiAww32(axi4Config))
  val ar = Stream(Axi4Ar(axi4Config))
  val r = Stream(Axi4R(axi4Config))
  val b = Stream(Axi4B(axi4Config))

  override def asMaster(): Unit = {
    master(aww)
    master(ar)
    slave(r)
    slave(b)
  }
}

case class UnpackAlpha() extends Component {
  val io = new Bundle {
    val lo = slave(chA())
    val m_aw = master(Stream(Axi4Aw(axiConfig256M)))
    val m_w = master(Stream(Axi4W(axiConfig256M)))
    val s_r = master(Stream(Axi4R(axiConfig256S)))
  }
  io.m_aw.payload.setPartialName("")
  io.m_w.payload.setPartialName("")
  io.s_r.payload.setPartialName("")

  val flit_head_buffer = Reg(new FlitAxi256)
  val aw_stage = cloneOf(io.m_aw) // important! avoid aw->w dependency
  io.m_aw <-< aw_stage

  val fsm = new StateMachine {
    val HEAD = new State with EntryPoint
    val W0, W1, R = new State

    val flit = new FlitAxi256
    flit.unpack(io.lo.fragment)

    val ax_id = axiIdExtend(flit.head.src, flit.id)
    val w_cnt = Counter(2 bits)

    aw_stage.id := ax_id
    aw_stage.payload.assignUnassignedByName(flit)
    aw_stage.payload.assignUnassignedByName(aw_stage.payload.getZero)
    io.s_r.data := io.lo.fragment
    io.s_r.last := io.lo.last
    io.s_r.payload.assignUnassignedByName(flit_head_buffer)
    io.m_w.data := io.lo.fragment
    io.m_w.strb := flit_head_buffer.strb.subdivideIn(32 bits)(w_cnt)
    io.m_w.last := io.lo.last

    aw_stage.valid := False
    io.m_w.valid := False
    io.s_r.valid := False
    io.lo.ready := False

    HEAD.whenIsActive{
      when(io.lo.valid){
        flit_head_buffer := flit
        switch(flit.head.pkg){
          is(PkgEnum.AWW.id){
            aw_stage.valid := True
            io.lo.ready := aw_stage.ready
            when(io.lo.ready){ goto(W0) }
          }
          is(PkgEnum.R.id){
            io.lo.ready := True
            goto(R)
          }
        }
      }
    }

    W0.whenIsActive{
      io.m_w.valid := io.lo.valid
      io.lo.ready := io.m_w.ready
      when(io.lo.fire){
        w_cnt.increment()
        when(io.lo.last){
          w_cnt.clear()
          goto(HEAD)
        } elsewhen w_cnt.willOverflow {
          goto(W1)
        }
      }
    }

    W1.whenIsActive{
      io.lo.ready := True
      when(io.lo.valid){
        flit_head_buffer.strb := flit.strb
        goto(W0)
      }
    }

    R.whenIsActive{
      io.s_r.valid := io.lo.valid
      io.lo.ready := io.s_r.ready
      val last_fire = io.lo.last & io.lo.fire
      when(last_fire){
        goto(HEAD)
      }
    }
  }
}

case class UnpackBeta() extends Component {
  import PkgEnum._
  val io = new Bundle {
    val lo = Seq.fill(2)(slave(chB()))
    val m_ar = master(Stream(Axi4Ar(axiConfig256M)))
    val m32_ar = master(Stream(Axi4Ar(axiConfig32M)))
    val m32_aw = master(Stream(Axi4Aw(axiConfig32M)))
    val m32_w = master(Stream(Axi4W(axiConfig32M)))
    val s_b = master(Stream(Axi4B(axiConfig256S)))
    val s32_r = master(Stream(Axi4R(axiConfig32S)))
    val s32_b = master(Stream(Axi4B(axiConfig32S)))
  }
  //Seq(io.m_ar, io.m32_ar, io.s_b, io.s32_b, io.s32_r)
  //  .foreach(_.payload.setPartialName(""))

  val flit = Seq.fill(2)(new FlitAxi)
  val flit32 = Seq.fill(2)(new FlitAxi32)
  for(i <- 0 until 2){
    flit(i).unpack(io.lo(i).fragment)
    flit32(i).unpack(io.lo(i).fragment)
  }

  // head field is the same in flit and flit32
  val ax_id = axiIdExtend(flit(1).head.src, flit(1).id)
  val pkgSet0 = Seq(B, R32, B32)
  val pkgSet1 = Seq(AR, AR32, AWW32)
  val sel_oh_0 = pkgSet0.map(_.id===flit(0).head.pkg)
  val sel_oh_1 = pkgSet1.map(_.id===flit(1).head.pkg)

  val de0 = StreamDemuxOh(io.lo(0), sel_oh_0)
  val de1 = StreamDemuxOh(io.lo(1), sel_oh_1)

  io.s_b.arbitrationFrom(de0(0))
  io.s_b.id := flit(0).id
  io.s_b.payload.assignUnassignedByName(flit(0))

  io.s32_r.arbitrationFrom(de0(1))
  io.s32_r.id := flit32(0).id
  io.s32_r.last.set()
  io.s32_r.payload.assignUnassignedByName(flit32(0))

  io.s32_b.arbitrationFrom(de0(2))
  io.s32_b.id := flit32(0).id
  io.s32_b.payload.assignUnassignedByName(flit32(0))

  io.m_ar.arbitrationFrom(de1(0))
  io.m_ar.id := ax_id
  io.m_ar.payload.assignUnassignedByName(flit(1))

  io.m32_ar.arbitrationFrom(de1(1))
  io.m32_ar.id := ax_id
  io.m32_ar.addr := flit32(1).addr.resized
  io.m32_ar.payload.assignUnassignedByName(flit32(1))

  val (to_m32_aww, to_m32_w) = StreamFork2(de1(2))
  io.m32_aw.arbitrationFrom(to_m32_aww)
  io.m32_aw.id := ax_id
  io.m32_aw.addr := flit32(1).addr.resized
  io.m32_aw.payload.assignUnassignedByName(flit32(1))
  io.m32_w.arbitrationFrom(to_m32_w)
  io.m32_w.last.set()
  io.m32_w.payload.assignUnassignedByName(flit32(1))
}

case class AwwPack(encodings: Seq[Encoding]) extends Component {
  import Adapter._
  val io = new Bundle {
    val li = Vec(master(chA()), 4)
    val aw = slave(Stream(Axi4Aw(axiConfig256S)))
    val w  = slave(Stream(Axi4W(axiConfig256S)))
    val coor = in(IntraCoor())
  }
  io.aw.payload.setPartialName("")
  io.w.payload.setPartialName("")
  val u_addr_map = new AddrMapping(encodings)

  val fsm = new StateMachine {
    val AW = new State with EntryPoint
    val W0, W1 = new State

    val aw_stage = io.aw.stage()
    val w_stage = (0 until 3).scanLeft(io.w)((a, _) => a.stage())

    val w_has_last = w_stage.map(w => w.valid & w.last).orR
    val w_all_valid = w_stage.map(_.valid).andR
    val w_cnt = Counter(2 bits)
    val ch_sel_lock = Reg(UInt(2 bits))
    val ch_sel = UInt(2 bits)
    ch_sel := ch_sel_lock

    u_addr_map.io.addr_i := aw_stage.addr
    val flit = new FlitAxi256
    flit.addr := u_addr_map.io.addr_o
    flit.strb := Vec(w_stage.reverse.map(_.strb)).asBits
    flit.head.dest := u_addr_map.io.dest
    flit.head.src  := io.coor
    flit.head.rid  := u_addr_map.io.dest.rid
    flit.head.load := 1
    flit.head.pkg  := PkgEnum.AWW.id
    flit.assignUnassignedByName(aw_stage.payload)
    flit.assignUnassignedByName(flit.getZero)

    aw_stage.ready.clear()
    w_stage.last.ready.clear()

    val noc = cloneOf(io.li.head)
    noc.setIdle()
    noc.last := False
    noc.fragment := flit.packed.resized

    val w_buffer_ready = w_has_last | w_all_valid

    AW.whenIsActive{
      noc.valid := aw_stage.valid & w_buffer_ready
      aw_stage.ready := noc.ready & w_buffer_ready
      ch_sel_lock := u_addr_map.io.ch
      ch_sel := u_addr_map.io.ch
      when(noc.fire){
        goto(W0)
      }
    }

    W0.whenIsActive{
      noc.valid := w_stage.last.valid
      noc.last := w_stage.last.last
      noc.fragment := w_stage.last.data
      w_stage.last.ready := noc.ready
      when(noc.fire){
        w_cnt.increment()
        when(noc.last){
          w_cnt.clear()
          goto(AW)
        } elsewhen w_cnt.willOverflowIfInc {
          goto(W1)
        }
      }
    }

    W1.whenIsActive{
      noc.valid := True
      noc.last := False
      noc.fragment(127 downto 0) := 0
      noc.fragment(255 downto 128) := flit.strb
      when(noc.ready){
        goto(W0)
      }
    }
  }

  StreamDemux(fsm.noc, fsm.ch_sel, 4).zip(io.li).foreach(z => z._1.queue(16) >> z._2)
}

case class ArPack(encodings: Seq[Encoding]) extends Component {
  import Adapter._
  val io = new Bundle {
    val li = master(chB())
    val ar = slave(Stream(Axi4Ar(axiConfig256S)))
    val coor = in(IntraCoor())
  }
  io.ar.payload.setPartialName("")
  val u_addr_map = new AddrMapping(encodings)

  val ar = io.ar
  u_addr_map.io.addr_i := ar.addr
  val flit = new FlitAxi
  flit.addr := u_addr_map.io.addr_o
  flit.head.dest := u_addr_map.io.dest
  flit.head.src  := io.coor
  flit.head.rid  := u_addr_map.io.dest.rid // TODO: path gen
  flit.head.load := 1
  flit.head.pkg := PkgEnum.AR.id
  flit.assignUnassignedByName(ar.payload)
  flit.assignUnassignedByName(flit.getZero)

  io.li.arbitrationFrom(ar)
  io.li.fragment := flit.packed.resized
  io.li.last := True
}

case class Ar32Pack(encodings: Seq[Encoding]) extends Component {
  import Adapter._
  val io = new Bundle {
    val li = master(chB())
    val ar = slave(Stream(Axi4Ar(axiConfig32S)))
    val coor = in(IntraCoor())
  }
  io.ar.payload.setPartialName("")
  val u_addr_map = new AddrMapping(encodings)

  val ar = io.ar
  u_addr_map.io.addr_i := ar.addr
  val flit = new FlitAxi
  flit.addr := u_addr_map.io.addr_o
  flit.head.dest := u_addr_map.io.dest
  flit.head.src  := io.coor
  flit.head.rid  := u_addr_map.io.dest.rid // TODO: path gen
  flit.head.load := 1
  flit.head.pkg := PkgEnum.AR32.id
  flit.assignUnassignedByName(ar.payload)
  flit.assignUnassignedByName(flit.getZero)

  io.li.arbitrationFrom(ar)
  io.li.fragment := flit.packed.resized
  io.li.last := True
}

case class RPack() extends Component {
  import Adapter._
  val io = new Bundle {
    val li = master(chA())
    val r = slave(Stream(Axi4R(axiConfig256M)))
    val coor = in(IntraCoor())
  }
  io.r.payload.setPartialName("")
  val r_stage = (0 until 3).scanLeft(io.r)((a, _) => a.stage())
  val r_has_last = r_stage.map(r => r.valid & r.last).orR
  val r_all_valid = r_stage.map(_.valid).andR
  val r_buffer_ready = r_has_last | r_all_valid

  val fsm = new StateMachine {
    val HEAD = new State with EntryPoint
    val R = new State
    val (dest, id) = axiIdSplit(r_stage.last.id)
    val noc = cloneOf(io.li)
    noc.valid := False
    noc.payload.clearAll()
    r_stage.last.ready.clear()
    val flit = new FlitAxi256
    flit.id := id
    flit.head.dest := dest
    flit.head.src  := io.coor
    flit.head.rid  := dest.rid
    flit.head.load := 1
    flit.head.pkg  := PkgEnum.R.id
    flit.assignUnassignedByName(r_stage.last.payload)
    flit.assignUnassignedByName(flit.getZero)

    HEAD.whenIsActive{
      noc.valid := r_stage.last.valid & r_buffer_ready
      noc.last := False
      noc.fragment := flit.packed
      when(noc.fire){
        goto(R)
      }
    }

    R.whenIsActive{
      noc.valid := r_stage.last.valid
      noc.last := r_stage.last.last
      noc.fragment := r_stage.last.data
      r_stage.last.ready := noc.ready
      when(noc.lastFire){
        goto(HEAD)
      }
    }
  }
  fsm.noc >> io.li
}

case class R32Pack() extends Component {
  import Adapter._
  val io = new Bundle {
    val li = master(chB())
    val r = slave(Stream(Axi4R(axiConfig32M)))
    val coor = in(IntraCoor())
  }
  io.r.payload.setPartialName("")

  val (dest, id) = axiIdSplit(io.r.id)
  val flit = new FlitAxi32
  flit.id := id
  flit.head.dest := dest
  flit.head.src  := io.coor
  flit.head.rid  := dest.rid // TODO: path gen
  flit.head.load := 1
  flit.head.pkg  := PkgEnum.R32.id
  flit.assignUnassignedByName(io.r.payload)
  flit.assignUnassignedByName(flit.getZero)

  io.li.arbitrationFrom(io.r)
  io.li.fragment := flit.packed.resized
  io.li.last := True
}

case class BPack() extends Component {
  import Adapter._
  val io = new Bundle {
    val li = master(chB())
    val b = slave(Stream(Axi4B(axiConfig256M)))
    val coor = in(IntraCoor())
  }
  io.b.setPartialName("")

  val (dest, id) = axiIdSplit(io.b.id)
  val flit = new FlitAxi256
  flit.id := id
  flit.head.dest := dest
  flit.head.src  := io.coor
  flit.head.rid  := dest.rid // TODO: path gen
  flit.head.load := 1
  flit.head.pkg  := PkgEnum.B.id
  flit.assignUnassignedByName(io.b.payload)
  flit.assignUnassignedByName(flit.getZero)

  io.li.arbitrationFrom(io.b)
  io.li.fragment := flit.packed.resized
  io.li.last := True
}

case class B32Pack() extends Component {
  import Adapter._
  val io = new Bundle {
    val li = master(chB())
    val b = slave(Stream(Axi4B(axiConfig32M)))
    val coor = in(IntraCoor())
  }
  io.b.setPartialName("")

  val (dest, id) = axiIdSplit(io.b.id)
  val flit = new FlitAxi32
  flit.id := id
  flit.head.dest := dest
  flit.head.src  := io.coor
  flit.head.rid  := dest.rid // TODO: path gen
  flit.head.load := 1
  flit.head.pkg  := PkgEnum.B32.id
  flit.assignUnassignedByName(io.b.payload)
  flit.assignUnassignedByName(flit.getZero)

  io.li.arbitrationFrom(io.b)
  io.li.fragment := flit.packed.resized
  io.li.last := True
}

case class Aww32Pack(encodings: Seq[Encoding]) extends Component {
  import Adapter._
  val io = new Bundle {
    val li = master(chB())
    val aw = slave(Stream(Axi4Aw(axiConfig32S)))
    val w = slave(Stream(Axi4Aw(axiConfig32S)))
    val coor = in(IntraCoor())
  }
  io.aw.payload.setPartialName("")
  io.w.payload.setPartialName("")
  val u_addr_map = new AddrMapping(encodings)

  val aw_unburst = io.aw.unburstify
  val aww = StreamJoin(Seq(aw_unburst, io.aw)).translateWith{
    val ret = AxiAww32(axiConfig32S)
    ret.assignUnassignedByName(io.aw.payload)
    ret.assignUnassignedByName(io.w.payload)
    ret
  }

  u_addr_map.io.addr_i := aww.addr
  val flit = new FlitAxi32
  flit.head.pkg := PkgEnum.AWW32.id
  flit.addr := u_addr_map.io.addr_o
  flit.head.dest := u_addr_map.io.dest
  flit.head.src  := io.coor
  flit.head.rid  := u_addr_map.io.dest.rid // TODO: path gen
  flit.head.load := 1
  flit.assignUnassignedByName(aww.payload)
  flit.assignUnassignedByName(flit.getZero)

  io.li.arbitrationFrom(aww)
  io.li.fragment := flit.packed.resized
  io.li.last := True
}

case class AdapterMst(encodings: Seq[Encoding]) extends Component {
  val io = new Bundle {
    val ali = Seq.fill(4)(master(chA()))
    val alo = Seq.fill(4)(slave(chA()))
    val bli = Seq.fill(2)(master(chB()))
    val blo = Seq.fill(2)(slave(chB()))
    val s = slave(Axi4(axiConfig256S))
    val m32 = master(Axi4(axiConfig32M))
    val s32 = slave(Axi4(axiConfig32S))
    val coor = in(IntraCoor())
  }
  Axi4SpecRenamer(io.s)

  io.s32.setBlocked() // TODO

  val u_unpack_alpha = Seq.fill(4)(UnpackAlpha())
  val u_unpack_beta = UnpackBeta()
  val u_aww_pack = AwwPack(encodings)
  val u_ar_pack = ArPack(encodings)
  val u_r32_pack = R32Pack()
  val u_b32_pack = B32Pack()

  for(i <- 0 until 4){
    u_unpack_alpha(i).io.lo << io.alo(i)
    u_unpack_alpha(i).io.m_aw.setBlocked()
    u_unpack_alpha(i).io.m_w.setBlocked()
    u_aww_pack.io.li(i) >> io.ali(i)
  }

  io.s.r << StreamArbiterFactory().roundRobin.on(
    u_unpack_alpha.map(_.io.s_r)
  )

  u_unpack_beta.io.lo.zip(io.blo).foreach(z => z._1 << z._2)
  u_unpack_beta.io.s_b >> io.s.b
  u_unpack_beta.io.m_ar.setBlocked()
  u_unpack_beta.io.m32_ar >> io.m32.ar
  u_unpack_beta.io.m32_w >> io.m32.w
  u_unpack_beta.io.m32_aw >> io.m32.aw
  u_unpack_beta.io.s32_r.setBlocked() // TODO
  u_unpack_beta.io.s32_b.setBlocked() // TODO

  u_aww_pack.io.aw << io.s.aw
  u_aww_pack.io.w << io.s.w
  u_aww_pack.io.coor := io.coor

  u_ar_pack.io.ar << io.s.ar
  u_ar_pack.io.coor := io.coor

  u_r32_pack.io.r << io.m32.r
  u_r32_pack.io.coor := io.coor

  u_b32_pack.io.b << io.m32.b
  u_b32_pack.io.coor := io.coor

  io.bli(0) << StreamArbiterFactory().roundRobin.on(
    Seq(u_r32_pack.io.li, u_b32_pack.io.li)
  )

  io.bli(1) << u_ar_pack.io.li
}

class AxiSlvReadCtrl(config: Axi4Config, readDelay: Int) extends Component {
  require(isPow2(readDelay))
  val io = new Bundle {
    val s = slave(Axi4ReadOnly(config))
    val m = master(Axi4ReadOnly(config))
  }
  Axi4SpecRenamer(io.s)
  Axi4SpecRenamer(io.m)

  val credit_cnt = Reg(UInt(log2Up(readDelay) bits)) init 0
  val credit_inc0 = io.s.ar.valid.mux(io.s.ar.len + 1, U"0")
  val credit_inc1 = io.s.ar.ready.mux(credit_inc0, U"0")
  val credit_dec = io.s.r.fire.asUInt
  val credit_next0 = credit_cnt +^ credit_inc0
  val credit_next1 = credit_cnt + credit_inc1 - credit_dec

  credit_cnt := credit_next1.resized
  val halt = credit_next0 >= readDelay

  io.s.ar.haltWhen(halt).stage() >> io.m.ar
  io.s.r << io.m.r.queue(readDelay)
}

class AdapterSlv extends Component {
  val io = new Bundle {
    val ali = master(chA())
    val alo = slave(chA())
    val bli = Seq.fill(2)(master(chB()))
    val blo = Seq.fill(2)(slave(chB()))
    val m = master(Axi4(axiConfig256M))
    val m32 = master(Axi4(axiConfig32M))
    val coor = in(IntraCoor())
  }
  Axi4SpecRenamer(io.m)

  val u_unpack_alpha = UnpackAlpha()
  val u_unpack_beta = UnpackBeta()
  val u_r_pack = RPack()
  val u_b_pack = BPack()
  val u_r32_pack = R32Pack()
  val u_b32_pack = B32Pack()
  val u_axi_r_ctrl = new AxiSlvReadCtrl(axiConfig256M, 64)
  u_unpack_alpha.io.s_r.setBlocked()
  u_unpack_beta.io.s_b.setBlocked()
  u_unpack_alpha.io.lo << io.alo
  u_unpack_beta.io.lo.zip(io.blo).foreach(z => z._1 << z._2)
  u_axi_r_ctrl.io.m >> io.m
  u_axi_r_ctrl.io.s.ar << u_unpack_beta.io.m_ar
  io.m.aw << u_unpack_alpha.io.m_aw
  io.m.w << u_unpack_alpha.io.m_w
  u_axi_r_ctrl.io.s.r >> u_r_pack.io.r
  io.m.b >> u_b_pack.io.b
  io.m32.aw << u_unpack_beta.io.m32_aw
  io.m32.w << u_unpack_beta.io.m32_w
  io.m32.ar << u_unpack_beta.io.m32_ar
  io.m32.b >> u_b32_pack.io.b
  io.m32.r >> u_r32_pack.io.r
  u_unpack_beta.io.s32_r.setBlocked()
  u_unpack_beta.io.s32_b.setBlocked()

  u_r_pack.io.coor := io.coor
  u_b_pack.io.coor := io.coor
  u_r32_pack.io.coor := io.coor
  u_b32_pack.io.coor := io.coor

  io.ali << u_r_pack.io.li
  io.bli(0) << StreamArbiterFactory().fragmentLock.roundRobin.on(Seq(
    u_b_pack.io.li, u_b32_pack.io.li, u_r32_pack.io.li
  ))
  io.bli(1).setIdle()
}