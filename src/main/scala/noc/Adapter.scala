package noc

import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._
import spinal.lib.bus.amba4.axilite._
import spinal.lib.bus.amba3.apb._
import spinal.lib.fsm._

import scala.collection.mutable

object Adapter {
  val inNocIdWidth = 12
  val inNocAddrWidth = 32
  val mstAddrWidth = inNocAddrWidth + 8
  val axiConfig1024 = Axi4Config(
    addressWidth = inNocAddrWidth, dataWidth = 1024, idWidth = inNocIdWidth,
    useCache = false, useRegion = false, useProt = false, useBurst = false
  )
  val axiConfig32 = axiConfig1024.copy(dataWidth = 32, useStrb = false, useLock = false, useLen = false, useLast = false)
  val axiConfig512 = axiConfig1024.copy(dataWidth = 512)

  val axiConfig1024M = getMstAxiConfig(axiConfig1024)
  val axiConfig1024S = getSlvAxiConfig(axiConfig1024)
  val axiConfig32M = getMstAxiConfig(axiConfig32)
  val axiConfig32S = getSlvAxiConfig(axiConfig32)

  def getSlvAxiConfig(axi4Config: Axi4Config): Axi4Config = {
    axi4Config.copy(addressWidth = mstAddrWidth)
  }

  def getMstAxiConfig(axi4Config: Axi4Config): Axi4Config = {
    val idExtendWidth = FlitHead().src.getBitsWidth + 1
    axi4Config.copy(idWidth = axi4Config.idWidth + idExtendWidth)
  }

  val wideWidth = (new NocAxiAWW1024).getBitsWidth
  val narrowWidth = (new NocAxiAWW32).getBitsWidth

  def axiIdExtend(src: IntraCoor, id: UInt, vc: Int): UInt = {
    assert(id.getWidth==inNocIdWidth)
    (B(vc, 1 bits) ## src.asBits ## id.asBits).asUInt
  }

  def axiIdSplit(id: UInt): (UInt, IntraCoor, UInt) = {
    val src = IntraCoor()
    src.assignFromBits(id(id.high-1 downto inNocIdWidth).asBits)
    (id.msb.asUInt, src, id.takeLow(inNocIdWidth).asUInt)
  }
}

object PkgEnum extends Enumeration {
  val W_AWW512  = Value(0, "W_AWW0")
  val W_AWW1024 = Value(1, "W_AWW1")
  val W_R1024   = Value(2, "W_R")
  val N_AR      = Value(3, "N_AR")
  val N_B       = Value(4, "N_B")
  val N_R32     = Value(5, "N_R32")
  val N_AWW32   = Value(6, "N_AWW32")
}

class NocAxiAx extends PackedBundle {
  import Adapter._
  val id      = UInt(inNocIdWidth bits).packFrom(1024)
  val lock    = Bits(1 bits)
  val size    = UInt(3 bits)
  val addr    = UInt(inNocAddrWidth bits)
  val len     = UInt(8 bits)
}

class NocAxiAWW1024 extends NocAxiAx {
  val data = Bits(1024 bits).packFrom(0)
}

class NocAxiAWW512 extends NocAxiAx {
  val data = Bits(512 bits).packFrom(0)
  val strb = Bits(512/8 bits)
}

class NocAxiR1024 extends PackedBundle {
  import Adapter._
  val data = Bits(1024 bits).packFrom(0)
  val id = UInt(inNocIdWidth bits)
  val last = Bool().packFrom(1024 + 16)
  val resp = Bits(2 bits).packFrom(1024 + 20)
}

class NocAxiAr extends PackedBundle {
  import Adapter._
  val id      = UInt(inNocIdWidth bits)
  val lock    = Bits(1 bits)
  val size    = UInt(3 bits)
  val len     = UInt(8 bits)
  val addr_h  = UInt(inNocAddrWidth-32 bits)
  val addr_l  = UInt( 32 bits).packFrom(36)

  def getAddr: UInt = addr_h @@ addr_l

  def setAddr(a: UInt): Unit = {
    addr_l := a(31 downto 0).asBits.asUInt
    addr_h := a(inNocAddrWidth-1 downto 32).asBits.asUInt
  }
}

class NocAxiB extends PackedBundle {
  import Adapter._
  val id   = UInt(inNocIdWidth bits)
  val resp = Bits(2 bits).packFrom(32)
}

class NocAxiR32 extends PackedBundle {
  val data = Bits(32 bits)
  val resp = Bits(2 bits)
}

class NocAxiAWW32 extends PackedBundle {
  val data = Bits(32 bits)
  val strb = Bits(4 bits)
  val addr = UInt(32 bits)
}

case class WideUnpack() extends Component {
  import Adapter._
  import PkgEnum._
  val axiConfigM0 = getSlvAxiConfig(axiConfig1024)
  val axiConfigM1 = getSlvAxiConfig(axiConfig512)
  val axiConfigS = getMstAxiConfig(axiConfig1024)
  val io = new Bundle {
    val lo = slave(Stream(Flit.raw(wideWidth)))
    val m0_aw = master(Stream(Axi4Aw(axiConfigM0)))
    val m0_w = master(Stream(Axi4W(axiConfigM0)))
    val m1_aw = master(Stream(Axi4Aw(axiConfigM1)))
    val m1_w = master(Stream(Axi4W(axiConfigM1)))
    val s_r = master(Stream(Axi4R(axiConfigS)))
  }

  val flit = Flit(Adapter.wideWidth)
  flit.unpack(io.lo.payload)
  val first = RegNextWhen(flit.head.last, io.lo.fire, True)
  val sel_oh = Seq(W_AWW1024, W_AWW512, W_R1024).map(flit.head.pkg===_.id)
  val de = StreamDemuxOh(io.lo, sel_oh)

  val aww512 = new NocAxiAWW512
  aww512.unpack(flit.body)
  val (for_m0_aw, for_m0_w) = StreamFork2(de(0))
  io.m0_aw.arbitrationFrom(for_m0_aw.takeWhen(first))
  io.m0_aw.id := axiIdExtend(flit.head.src, aww512.id, vc = 0)
  io.m0_aw.payload.assignUnassignedByName(aww512)
  io.m0_aw.payload.setPartialName("")

  io.m0_w.arbitrationFrom(for_m0_w)
  io.m0_w.payload.assignAllByName(aww512)
  io.m0_w.strb.setAll()
  io.m0_w.payload.setPartialName("")

  val aww1024 = new NocAxiAWW1024
  aww1024.unpack(flit.body)
  val (for_m1_aw, for_m1_w) = StreamFork2(de(1))

  io.m1_aw.arbitrationFrom(for_m1_aw.takeWhen(first))
  io.m1_aw.id := axiIdExtend(flit.head.src, aww1024.id, vc = 0)
  io.m1_aw.payload.assignUnassignedByName(aww1024)
  io.m1_aw.payload.setPartialName("")

  io.m1_w.arbitrationFrom(for_m1_w)
  io.m1_w.payload.assignAllByName(aww1024)
  io.m1_w.strb.setAll()
  io.m1_w.payload.setPartialName("")

  io.s_r.arbitrationFrom(de(1))
  val r1024 = new NocAxiR1024
  r1024.unpack(flit.body)
  io.s_r.assignAllByName(r1024)
  io.s_r.payload.setPartialName("")
}

case class NarrowVc0Unpack() extends Component {
  import Adapter._
  import PkgEnum._
  val axiConfigM = getSlvAxiConfig(axiConfig1024)
  val axiConfigS = getMstAxiConfig(axiConfig1024)
  val io = new Bundle {
    val lo = slave(Stream(Flit.raw(narrowWidth)))
    val m_ar = master(Stream(Axi4Ar(axiConfigM)))
    val s_b = master(Stream(Axi4B(axiConfigS)))
  }

  val flit = Flit(Adapter.narrowWidth)
  flit.unpack(io.lo.payload)
  val first = RegNextWhen(flit.head.last, io.lo.fire, True)
  val sel_oh = Seq(N_AR, N_B).map(flit.head.pkg===_.id)
  val de = StreamDemuxOh(io.lo, sel_oh)

  val ar = new NocAxiAr
  ar.unpack(flit.body)

  io.m_ar.arbitrationFrom(de(0))
  io.m_ar.id := axiIdExtend(flit.head.src, ar.id, vc = 0)
  io.m_ar.assignUnassignedByName(ar)
  io.m_ar.payload.setPartialName("")

  io.s_b.arbitrationFrom(de(0))
  io.s_b.id := axiIdExtend(flit.head.src, ar.id, vc = 0)
  io.s_b.assignUnassignedByName(ar)
  io.s_b.payload.setPartialName("")
}

case class NarrowVc1Unpack() extends Component {
  import Adapter._
  import PkgEnum._
  val axiConfigM1 = getSlvAxiConfig(axiConfig1024)
  val axiConfigS1 = getMstAxiConfig(axiConfig1024)
  val axiConfigM2 = getSlvAxiConfig(axiConfig32)
  val axiConfigS2 = getMstAxiConfig(axiConfig32)
  val io = new Bundle {
    val lo = slave(Stream(Flit.raw(narrowWidth)))
    val m1_ar = master(Stream(Axi4Ar(axiConfigM1)))
    val s1_b = master(Stream(Axi4B(axiConfigS1)))
    val m2_ar = master(Stream(Axi4Ar(axiConfigM2)))
    val m2_aw = master(Stream(Axi4Aw(axiConfigM2)))
    val m2_w = master(Stream(Axi4W(axiConfigM2)))
    val s2_b = master(Stream(Axi4B(axiConfigS2)))
    val s2_r = master(Stream(Axi4R(axiConfigS2)))
  }

  val flit = Flit(Adapter.narrowWidth)
  flit.unpack(io.lo.payload)
  val first = RegNextWhen(flit.head.last, io.lo.fire, True)
  val sel_oh = Seq(N_AR, N_B, N_R32, N_AWW32).map(flit.head.pkg===_.id)
  val de = StreamDemuxOh(io.lo, sel_oh)

  val ar = new NocAxiAr
  ar.unpack(flit.body)
}

class Adapter(mAxi1024En: Boolean,
              sAxi1024En: Boolean,
              sAxi512En: Boolean,
              mAxi32En: Boolean,
              sAxi32En: Boolean) extends Component {
  import Adapter._
  import PkgEnum._

  val mAxi1024Config = getSlvAxiConfig(axiConfig1024)
  val sAxi1024Config = getMstAxiConfig(axiConfig1024)
  val sAxi512Config = getMstAxiConfig(axiConfig1024)
  val mAxi32Config = getSlvAxiConfig(axiConfig32)
  val sAxi32Config = getMstAxiConfig(axiConfig32)

  val io = new Bundle {
    val w = new Bundle {
      val lo = master(Stream(Flit.raw(wideWidth)))
      val li = slave(Stream(Flit.raw(wideWidth)))
    }
    val n = new Bundle {
      val lo = Seq.fill(2)(master(Stream(Flit.raw(narrowWidth))))
      val li = Seq.fill(2)(slave(Stream(Flit.raw(narrowWidth))))
    }
    val m1024 = ifGen(mAxi1024En)(master(Axi4(mAxi1024Config)))
    val s1024 = ifGen(sAxi512En)(slave(Axi4(sAxi1024Config)))
    val s512 = ifGen(sAxi512En)(slave(Axi4(sAxi512Config)))
    val m32 = ifGen(mAxi32En)(master(Axi4(mAxi32Config)))
    val s32 = ifGen(mAxi32En)(master(Axi4(sAxi32Config)))
  }

  val w_unpack = new Area {
    val m1024Set = Set(W_AWW1024, W_AWW512)
    val sSet = Set(W_R1024)
    val pkgSet = mutable.Set[PkgEnum.Value]()
    if(mAxi1024En) pkgSet ++= m1024Set
    if(sAxi1024En | sAxi512En) pkgSet ++= sSet

    val flit = Flit(Adapter.wideWidth)
    flit.unpack(io.w.lo.payload)
    val sel_oh = pkgSet.toSeq.map(flit.head.pkg===_.id)
    val de = StreamDemuxOh(io.w.lo, sel_oh)
  }

}


class AdapterBase(wideWidth: Int, narrowWidth: Int) extends Component {
  import PkgEnum._
  val io = new Bundle {
    val w = new Bundle {
      val lo = master(Stream(Flit.raw(wideWidth)))
      val li = slave(Stream(Flit.raw(wideWidth)))
    }
    val n = new Bundle {
      val lo = Seq.fill(2)(master(Stream(Flit.raw(narrowWidth))))
      val li = Seq.fill(2)(slave(Stream(Flit.raw(narrowWidth))))
    }
  }

  val w_unpack = new Area {
    val flit = Flit(wideWidth)
    flit.unpack(io.w.lo.payload)
    val sel_oh = Seq(W_AWW512, W_AWW1024, W_R1024).map(flit.head.pkg===_.id)
    val de = StreamDemuxOh(io.w.lo, sel_oh)
  }

  val n0_unpack = new Area {
  }

  val n1_unpack = new Area {
    val flit = Flit(narrowWidth)
    flit.unpack(io.n.li(1).payload)
    val sel_oh = Seq(N_AR, N_B, N_R32, N_AWW32).map(flit.head.pkg===_.id)
    val de = StreamDemuxOh(io.n.li(1), sel_oh)
  }

  val w_pack = new Area {

  }
}

class AxiAdapter extends Component {
  import Adapter._
  import PkgEnum._
  val mAxiConfig = getMstAxiConfig(axiConfig1024)
  val sAxiConfig = getSlvAxiConfig(axiConfig1024)
  val io = new Bundle {
    val wi = master(Stream(Flit(wideWidth)))
    val ni = master(CStream(Flit(narrowWidth), 2))
    val wo = slave(Stream(Flit(wideWidth)))
    val no = slave(CStream(Flit(narrowWidth), 2))
    val m = master(Axi4(mAxiConfig))
    val s = slave(Axi4(sAxiConfig))
    val coor = in(IntraCoor())
  }
  val localFifoDepth = 4
  Axi4SpecRenamer(io.m)
  Axi4SpecRenamer(io.s)

  val u_ar_mapping, u_aw_mapping = AddrMapping()

  val no_vc = Vec(io.no.toStreams(localFifoDepth))
  val ni_vc = cloneOf(no_vc)

  val wPkgSet = Seq(W_AWW1024, W_R1024)
  val nVc0pkgSet = Seq(N_B, N_AR)

  val wo_unpack = new Area {
    val flit = io.wo
    val sel_oh = wPkgSet.map(flit.head.pkg===_.id)
    val first = RegNextWhen(flit.head.last, flit.fire, True)
    val de = StreamDemuxOh(flit, sel_oh)

    val (for_aw, for_w) = StreamFork2(de(0))
    val noc_aww = new NocAxiAWW1024
    val noc_r = new NocAxiR1024
    noc_aww.unpack(flit.body)
    noc_r.unpack(flit.body)

    io.m.aw.arbitrationFrom(for_aw.takeWhen(first))
    io.m.aw.id := axiIdExtend(flit.head.src, noc_aww.id, vc = 0)
    io.m.aw.qos := 0
    io.m.aw.payload.assignUnassignedByName(noc_aww)

    io.m.w.arbitrationFrom(for_w)
    io.m.w.strb.setAll()
    io.m.w.last := flit.head.last
    io.m.w.payload.assignUnassignedByName(noc_aww)

    io.s.r.arbitrationFrom(de(1))
    io.s.r.payload.assignUnassignedByName(noc_r)
  }

  val no_vc0_unpack = new Area {
    val flit = no_vc(0)
    val sel_oh = nVc0pkgSet.map(flit.head.pkg===_.id)
    val de = StreamDemuxOh(flit, sel_oh)

    val noc_ar = new NocAxiAr
    val noc_b = new NocAxiB
    noc_ar.unpack(flit.body)
    noc_b.unpack(flit.body)

    io.s.b.arbitrationFrom(de(0))
    io.s.b.payload.assignUnassignedByName(noc_b)
    io.m.ar.arbitrationFrom(de(1))
    io.m.ar.id := axiIdExtend(flit.head.src, noc_ar.id, vc = 0)
    io.m.ar.qos := 0
    io.m.ar.addr := noc_ar.addr_h @@ noc_ar.addr_l
    io.m.ar.payload.assignUnassignedByName(noc_ar)
  }

  val s_aww_pack = new Area {
    val aw_sync = io.s.aw.stage()
    val w_sync = io.s.w.s2mPipe().haltWhen(!aw_sync.valid)
    aw_sync.ready := w_sync.last & w_sync.fire
    u_aw_mapping.io.addr_i := aw_sync.addr

    val noc = w_sync.translateWith{
      val flit = Flit(wideWidth)
      val body = new NocAxiAWW1024
      body.addr := u_aw_mapping.io.addr_o
      body.assignUnassignedByName(aw_sync.payload)
      body.assignUnassignedByName(w_sync.payload)
      flit.body := body.packed.resized
      flit.head.hop  := 0
      flit.head.dest := u_aw_mapping.io.dest
      flit.head.src  := io.coor
      flit.head.rid  := u_aw_mapping.io.dest.rid // TODO: path gen
      flit.head.load := 1
      flit.head.pkg  := W_AWW1024.id
      flit.head.last := w_sync.last
      flit
    }
  }

  val m_r_pack = new Area {
    val r = io.m.r
    val (_, dest, id) = axiIdSplit(r.id)
    val noc = io.m.r.translateWith{
      val flit = Flit(wideWidth)
      val body = new NocAxiR1024
      body.id := id
      body.assignUnassignedByName(r.payload)
      flit.body := body.packed.resized
      flit.head.hop  := 0
      flit.head.dest := dest
      flit.head.src  := io.coor
      flit.head.rid  := dest.rid // TODO: path gen
      flit.head.load := 1
      flit.head.pkg  := W_R1024.id
      flit.head.last := True
      flit
    }
  }

  val m_b_pack = new Area {
    val b = io.m.b
    val (_, dest, id) = axiIdSplit(b.id)
    val noc = b.translateWith{
      val flit = Flit(narrowWidth)
      val body = new NocAxiB
      body.id := id
      body.assignUnassignedByName(b.payload)
      flit.body := body.packed.resized
      flit.head.hop  := 0
      flit.head.dest := dest
      flit.head.src  := io.coor
      flit.head.rid  := dest.rid // TODO: path gen
      flit.head.load := 1
      flit.head.pkg  := N_B.id
      flit.head.last := True
      flit
    }
  }

  val s_ar_pack = new Area {
    val ar = io.s.ar
    u_ar_mapping.io.addr_i := ar.addr
    val noc = ar.translateWith{
      val flit = Flit(narrowWidth)
      val body = new NocAxiAr
      body.addr_l := u_ar_mapping.io.addr_o(31 downto 0)
      body.addr_h := 0
      body.assignUnassignedByName(ar.payload)
      flit.body := body.packed
      flit.head.hop  := 0
      flit.head.dest := u_ar_mapping.io.dest
      flit.head.src  := io.coor
      flit.head.rid  := u_ar_mapping.io.dest.rid // TODO: path gen
      flit.head.load := 1
      flit.head.pkg  := N_AR.id
      flit.head.last := True
      flit
    }
  }

  no_vc(1).setBlocked()
  ni_vc(1).setIdle()

  ni_vc(0) << StreamArbiterFactory().roundRobin.on(Seq(m_b_pack.noc, s_ar_pack.noc))
  io.ni << CStream(ni_vc, localFifoDepth)
  io.wi << StreamArbiterFactory().roundRobin.on(Seq(s_aww_pack.noc, m_r_pack.noc))
}

/*
case class PathGen() extends Component {
  val io = new Bundle {
    val dest, coor = in(IntraCoor())
    val d2d_path_x, d2d_path_y = in(IntraCoor())
    val path = out(Flit.interCoor())
    val en = in Bool()
  }
  noIoPrefix()
  val x_not_match = Bool()//io.dest.x=/=io.coor.x
  val y_not_match = Bool()//io.dest.y=/=io.coor.y

  io.path := io.dest.rid
  when(io.en){
    when(x_not_match){
      io.path := io.d2d_path_x
    }elsewhen y_not_match {
      io.path := io.d2d_path_y
    }
  }
}
*/


class SspId(idWidth: Int) extends Component {
  val io = new Bundle {
    val query = slave(Flow(UInt(idWidth bits)))
    val halt = out Bool()
    val clear = slave(Flow(UInt(idWidth bits)))
  }

  val U_scb = Mem(Bool(), wordCount = 1<<idWidth)
  val scb_r = U_scb.readSyncPort
  val scb_w = U_scb.writePort
  
  val fsm = new StateMachine {
    val init = makeInstantEntry()
    val work = new State()
    val cnt = Counter(idWidth bits)
    
    init.whenIsActive{
      cnt.increment()
      scb_r.cmd.valid.set()
      scb_r.cmd.payload := cnt
      io.halt.clear()
      when(cnt.willOverflow){
        goto(work)
      }
    }
  }
}


case class AddrMapping() extends Component {
  import Adapter._
  val io = new Bundle {
    val addr_i = in(UInt(mstAddrWidth bits))
    val addr_o = out(UInt(inNocAddrWidth bits))
    val dest = out(new IntraCoor)
  }
  noIoPrefix()
  io.addr_o := (io.addr_i(31 downto 24) ## io.addr_i(21 downto 0)).asUInt.resized
  io.dest.die := io.addr_i(mstAddrWidth-1 downto mstAddrWidth-2).asBits
  io.dest.rid := 0
  val addH = io.addr_i(mstAddrWidth-3 downto 32)
  when(addH===0){
    // ddr space 4KB granu
    val ddrId = io.addr_i(23 downto 22).asBits
    switch(ddrId){
      is(B"00"){ io.dest.rid := 0x00}
      is(B"01"){ io.dest.rid := 0x01}
      is(B"10"){ io.dest.rid := 0x02}
      is(B"11"){ io.dest.rid := 0x04}
    }
  }elsewhen(addH===1){
    val ocmId = io.addr_i(23 downto 22).asBits
    switch(ocmId){
      is(B"00"){ io.dest.rid := 0x11}
      is(B"01"){ io.dest.rid := 0x21}
      is(B"10"){ io.dest.rid := 0x13}
      is(B"11"){ io.dest.rid := 0x23}
    }
  }
}

case class AdapterNocIf() extends Bundle {
  import Adapter._
  val w = new Bundle {
    val lo = slave(Stream(Flit.raw(wideWidth)))
    val li = master(Stream(Flit.raw(wideWidth)))
  }
  val n = new Bundle {
    val lo = Seq.fill(2)(slave(Stream(Flit.raw(narrowWidth))))
    val li = Seq.fill(2)(master(Stream(Flit.raw(narrowWidth))))
  }
}

case class AdapterRegFields() extends Bundle {

}

case class AdapterFull() extends Component {
  import Adapter._
  import PkgEnum._
  val io = new Bundle {
    val w = new Bundle {
      val lo = slave(Stream(Flit.raw(wideWidth)))
      val li = master(Stream(Flit.raw(wideWidth)))
    }
    val n = new Bundle {
      val lo = slave(CStream(Flit.raw(narrowWidth), 2))
      val li = master(CStream(Flit.raw(narrowWidth), 2))
    }
    val axi1024m = new Bundle {
      val aww = master(Stream(Flit.raw(wideWidth)))
      val r = slave(Stream(Flit.raw(wideWidth)))
      val ar = master(Stream(Flit.raw(narrowWidth)))
      val b = slave(Stream(Flit.raw(narrowWidth)))
    }
    val axi512m = new Bundle {
      val aww = master(Stream(Flit.raw(wideWidth)))
      val r = slave(Stream(Flit.raw(wideWidth)))
      val ar = master(Stream(Flit.raw(narrowWidth)))
      val b = slave(Stream(Flit.raw(narrowWidth)))
    }
    val axi1024s = new Bundle {
      val aww = slave(Stream(Flit.raw(wideWidth)))
      val r = master(Stream(Flit.raw(wideWidth)))
      val ar = slave(Stream(Flit.raw(narrowWidth)))
      val b = master(Stream(Flit.raw(narrowWidth)))
    }
    val lite32m = new Bundle {
      val aww = master(Stream(Flit.raw(narrowWidth)))
      val r = slave(Stream(Flit.raw(narrowWidth)))
      val ar = master(Stream(Flit.raw(narrowWidth)))
      val b = slave(Stream(Flit.raw(narrowWidth)))
    }
    val lite32s = new Bundle {
      val aww = slave(Stream(Flit.raw(narrowWidth)))
      val r = master(Stream(Flit.raw(narrowWidth)))
      val ar = slave(Stream(Flit.raw(narrowWidth)))
      val b = master(Stream(Flit.raw(narrowWidth)))
    }
  }

  val n_lo_s = io.n.lo.toStreams(4)

  val w_unpack = new Area {
    val flit = Flit(wideWidth)
    flit.unpack(io.w.lo.payload)
    val sel_oh = Seq(W_AWW512, W_AWW1024, W_R1024).map(flit.head.pkg===_.id)
    val de = StreamDemuxOh(io.w.lo, sel_oh)
  }

  val n0_unpack = new Area {
    val flit = Flit(wideWidth)
    flit.unpack(n_lo_s(0).payload)
    val sel_oh = Seq(W_AWW512, W_AWW1024, W_R1024).map(flit.head.pkg===_.id)
    val de = StreamDemuxOh(io.w.lo, sel_oh)
  }
  /*
  val n1_unpack = new Area {
    val ns = io.n.lo.toStreams()
    val flit = Flit(narrowWidth)
    flit.unpack(io.n.lo(1).payload)
    val sel_oh = Seq(N_AR, N_B, N_R32, N_AWW32).map(flit.head.pkg===_.id)
    val de = StreamDemuxOh(io.n.li(1), sel_oh)
  }
   */
}

class AdapterFactory(noc: AdapterNocIf) {
  val wPkgSet = mutable.Set[PkgEnum.Value]()
  val nVcPkgSet = mutable.Set[PkgEnum.Value]()

  def addAxi(axi: Axi4): Unit = {

  }

  def addLite(lite: AxiLite4): Unit = {

  }

  def build(): Unit = {

  }
}

object AdapterFactory {
  def apply(noc: AdapterNocIf): AdapterFactory = new AdapterFactory(noc)
}

case class Adapter1024M() extends Component {
  import Adapter._
  import PkgEnum._
  val io = new Bundle {
    val axi = master(Axi4(axiConfig1024M))
    val noc = AdapterNocIf()
  }
  stub()
}

case class Adapter1024S() extends Component {
  import Adapter._
  val io = new Bundle {
    val axi = slave(Axi4(axiConfig1024S))
    val noc = AdapterNocIf()
  }
  stub()
}

case class Adapter32M() extends Component {
  import Adapter._
  val io = new Bundle {
    val lite = master(AxiLite4(32, 32))
    val noc = AdapterNocIf()
  }
  stub()
}

case class Adapter32S() extends Component {
  import Adapter._
  val io = new Bundle {
    val lite = master(AxiLite4(32, 32))
    val noc = AdapterNocIf()
  }
  stub()
}

case class Adapter512S() extends Component {
  import Adapter._
  val io = new Bundle {
    val axi = master(Axi4(axiConfig1024M))
    val noc = AdapterNocIf()
  }
  import AxiLite4Utils._
  stub()
}

case class AdapterCpu(axi4Config: Axi4Config) extends Component {
  import Adapter._
  val io = new Bundle {
    val axi = slave(Axi4(axi4Config))
    val noc = AdapterNocIf()
  }
  stub()
}

case class AdapterDdr() extends Component {
  import Adapter._
  val io = new Bundle {
    val axi = master(Axi4(axiConfig1024M))
    val noc = AdapterNocIf()
    val apb = master(Apb3(32, 32))
  }
  stub()
}

case class AdapterAi() extends Component {
  import Adapter._
  val io = new Bundle {
    val axi = slave(Axi4(axiConfig1024S))
    val noc = AdapterNocIf()
    val lite = master(AxiLite4(32, 32))
  }
  val a = AdapterFactory(io.noc)
  a.addAxi(io.axi)
  a.addLite(io.lite)
  a.build()
}