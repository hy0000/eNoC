package noc

import noc.Adapter._
import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._
import spinal.lib.fsm._

class UnpackCh0 extends Component {
  // unpack AXI B/R
  import PkgEnum._
  val io = new Bundle {
    val lo = slave(chA())
    val s_r = master(Stream(Axi4R(axiConfig256S)))
    val s_b = master(Stream(Axi4B(axiConfig256S)))
  }
  io.s_r.payload.setPartialName("")
  io.s_b.payload.setPartialName("")

  val flit_head_buffer = Reg(new FlitAxi)
  val flit = new FlitAxi
  flit.unpack(io.lo.fragment)

  io.s_b.id := flit.id
  io.s_b.payload.assignUnassignedByName(flit)

  io.s_r.id := flit_head_buffer.id
  io.s_r.last := io.lo.last
  io.s_r.data := io.lo.fragment
  io.s_r.payload.assignUnassignedByName(flit)

  val fsm = new StateMachine {
    val HEAD = new State with EntryPoint
    val R = new State

    io.s_b.valid := False
    io.s_r.valid := False
    io.lo.ready := False

    HEAD.whenIsActive{
      when(io.lo.valid){
        flit_head_buffer := flit
        switch(flit.head.pkg){
          is(PkgEnum.B.id){
            io.s_b.valid := True
            io.lo.ready := io.s_b.ready
          }
          is(PkgEnum.R.id){
            io.lo.ready := True
            goto(R)
          }
        }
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

class UnpackCh1 extends Component {
  // unpack AXI AR/AWW
  val io = new Bundle {
    val lo = slave(chA())
    val m_ar = master(Stream(Axi4Ar(axiConfig256M)))
    val m_aw = master(Stream(Axi4Aw(axiConfig256M)))
    val m_w = master(Stream(Axi4W(axiConfig256M)))
  }
  io.m_aw.payload.setPartialName("")
  io.m_w.payload.setPartialName("")
  io.m_ar.payload.setPartialName("")

  val flit_head_buffer = Reg(new FlitAxi256)
  val aw_stage = cloneOf(io.m_aw) // important! avoid aw->w dependency
  io.m_aw <-< aw_stage

  val fsm = new StateMachine {
    val HEAD = new State with EntryPoint
    val W0, W1 = new State

    val flit = new FlitAxi256
    flit.unpack(io.lo.fragment)

    val ax_id = axiIdExtend(flit.head.src, flit.id)
    val w_cnt = Counter(2 bits)

    io.m_ar.id := ax_id
    io.m_ar.payload.assignUnassignedByName(flit)
    io.m_ar.payload.assignUnassignedByName(io.m_ar.payload.getZero)

    aw_stage.id := ax_id
    aw_stage.payload.assignUnassignedByName(flit)
    aw_stage.payload.assignUnassignedByName(aw_stage.payload.getZero)

    io.m_w.data := io.lo.fragment
    io.m_w.strb := flit_head_buffer.strb.subdivideIn(32 bits)(w_cnt)
    io.m_w.last := io.lo.last

    io.m_ar.valid := False
    aw_stage.valid := False
    io.m_w.valid := False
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
          is(PkgEnum.AR.id){
            io.m_ar.valid := True
            io.lo.ready := io.m_ar.ready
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
  }
}

class BPackV3 extends Component {
  import Adapter._
  val io = new Bundle {
    val li = master(chA())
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
  io.li.fragment := flit.packed
  io.li.last := True
}

class ArPackV3(encodings: Seq[Encoding]) extends Component {
  import Adapter._
  val io = new Bundle {
    val li = Vec(master(chA()), 4)
    val ar = slave(Stream(Axi4Ar(axiConfig256S)))
    val coor = in(IntraCoor())
  }
  io.ar.payload.setPartialName("")
  val u_addr_map = new AddrMapping(encodings)
  val len_buf = Reg(UInt(8 bits))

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

  val noc = cloneOf(io.li.head)
  noc.arbitrationFrom(ar)
  noc.fragment := flit.packed.resized
  noc.last := True

  StreamDemux(noc, u_addr_map.io.ch, 4).zip(io.li).foreach(z => z._1.queue(4) >> z._2)
}

class AdapterSlvV3 extends Component {
  val io = new Bundle {
    val li = master(chA())
    val lo = slave(chA())
    val m = master(Axi4(axiConfig256M))
    val coor = in(IntraCoor())
  }
  Axi4SpecRenamer(io.m)

  val u_unpack_ch1 = new UnpackCh1
  val u_r_pack = RPack()
  val u_b_pack = new BPackV3

  u_unpack_ch1.io.lo << io.lo
  io.li << StreamArbiterFactory().fragmentLock.roundRobin.on(
    Seq(u_b_pack.io.li, u_r_pack.io.li)
  )

  u_unpack_ch1.io.m_ar >> io.m.ar
  u_unpack_ch1.io.m_aw >> io.m.aw
  u_unpack_ch1.io.m_w >> io.m.w
  u_r_pack.io.r << io.m.r
  u_b_pack.io.b << io.m.b

  u_r_pack.io.coor := io.coor
  u_b_pack.io.coor := io.coor
}

class AdapterMstV3(encodings: Seq[Encoding]) extends Component {
  val io = new Bundle {
    val li = Seq.fill(4)(master(chA()))
    val lo = Seq.fill(4)(slave(chA()))
    val s = slave(Axi4(axiConfig256S))
    val coor = in(IntraCoor())
  }
  Axi4SpecRenamer(io.s)

  val u_unpacker_ch0 = Seq.fill(4)(new UnpackCh0)
  val u_aww_pack = AwwPack(encodings)
  val u_ar_pack = new ArPackV3(encodings)

  for(i <- 0 until 4){
    u_unpacker_ch0(i).io.lo << io.lo(i)
    io.li(i) << StreamArbiterFactory().fragmentLock.roundRobin.on(
      Seq(u_aww_pack.io.li(i), u_ar_pack.io.li(i))
    )
  }

  io.s.r << StreamArbiterFactory().roundRobin.on(
    u_unpacker_ch0.map(_.io.s_r)
  )

  io.s.b << StreamArbiterFactory().roundRobin.on(
    u_unpacker_ch0.map(_.io.s_b)
  )

  u_ar_pack.io.ar << io.s.ar
  u_aww_pack.io.aw << io.s.aw
  u_aww_pack.io.w << io.s.w
  u_ar_pack.io.coor := io.coor
  u_aww_pack.io.coor := io.coor
}
