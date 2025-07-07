package noc

import axi._
import spinal.core._
import spinal.lib.{bus, _}
import spinal.lib.bus.amba4.axi._
import spinal.lib.bus.amba4.axilite._
import spinal.lib.bus.amba3.apb._
import spinal.lib.bus.misc.SizeMapping
import spinal.lib.fsm._

import java.lang
import scala.Byte
import scala.collection.mutable
import scala.util.matching.Regex

object Adapter {
  val maxGranu = (512 Byte).toLong
  val globalInterLeaveMapping = Seq.tabulate(4){ i =>
    GenericMapping(maxGranu * i, maxGranu*3)
  }
  val localFifoDepth = 4
  val inNocIdWidth = 12
  val inNocAddrWidth = 40
  val mstAddrWidth = inNocAddrWidth
  val userWidth = 8
  val axiConfig1024 = Axi4Config(
    addressWidth = inNocAddrWidth, dataWidth = 1024, idWidth = inNocIdWidth,
    useCache = false, useRegion = false, useProt = false, useBurst = false
  )
  val axiConfig32 = axiConfig1024.copy(dataWidth = 32, addressWidth = 32)
  val axiConfig512 = axiConfig1024.copy(dataWidth = 512)

  val axiConfig1024M = getMstAxiConfig(axiConfig1024)
  val axiConfig1024S = getSlvAxiConfig(axiConfig1024)
  val axiConfig32M = getMstAxiConfig(axiConfig32)
  val axiConfig32S = getSlvAxiConfig(axiConfig32)

  val axiConfig256 = Axi4Config(
    addressWidth = inNocAddrWidth,
    dataWidth = 256,
    idWidth = inNocIdWidth,
    awUserWidth = userWidth,
    arUserWidth = userWidth
  )

  val axiConfig256S = getSlvAxiConfig(axiConfig256)
  val axiConfig256M = getMstAxiConfig(axiConfig256)
  val axiConfigVpe = axiConfig256S.copy(idWidth = axiConfig256S.idWidth-3)


//  val ddrMapping = SizeMapping(0x0000000000L, 512 GiB)
//  val ocmMapping = Seq.tabulate(4)(i => SizeMapping(0xE000000000L + i*0x200000L, 2 MiB))

//  val granu = 256 Bytes
//  val ddrInterleaveMapping = InterLeaveMapping.split(ddrMapping, granu, 4)
//  val ocmInterleaveMapping = ocmMapping.map(m => InterLeaveMapping.split(m, granu, 4))
//  val interLeaveMapping = ddrInterleaveMapping++ocmInterleaveMapping.flatten

  val chBWidth = scala.math.max(
    (new FlitAxi32).getPackedWidth,
    (new FlitAxi).getPackedWidth
  )

  def chA(): Stream[Fragment[Bits]] = Stream(Fragment(Bits(256 bits)))

  def chB(): Stream[Fragment[Bits]] = Stream(Fragment(Bits(chBWidth bits)))

  def getSlvAxiConfig(axi4Config: Axi4Config): Axi4Config = {
    axi4Config.copy(addressWidth = mstAddrWidth)
  }

  def getMstAxiConfig(axi4Config: Axi4Config): Axi4Config = {
    val idExtendWidth = FlitHead().src.getBitsWidth
    axi4Config.copy(idWidth = axi4Config.idWidth + idExtendWidth)
  }

  def axiIdExtend(src: IntraCoor, id: UInt): UInt = {
    assert(id.getWidth==inNocIdWidth)
    (src.asBits ## id.asBits).asUInt
  }

  def axiIdSplit(id: UInt): (IntraCoor, UInt) = {
    val src = IntraCoor()
    src.assignFromBits(id(id.high downto inNocIdWidth).asBits)
    (src, id.takeLow(inNocIdWidth).asUInt)
  }
}

object PkgEnum extends Enumeration {
  val AWW = Value(0, "AWW")
  val R   = Value(1, "R")
  val AR  = Value(2, "AR")
  val B   = Value(3, "B")
  val AWW32 = Value(4, "AWW32")
  val R32   = Value(5, "R32")
  val AR32  = Value(6, "AR32")
  val B32   = Value(7, "B32")
}

class RidGen extends Component {
  val io = new Bundle {
    val dest_coor = in(IntraCoor())
    val die = in Bits(2 bits)
    val rid = out(Flit.interCoor())
  }

  val d2d_n_rid, d2d_p_rid = Flit.interCoor()
  //d2d_n_rid := Adapter.d2dN
  //d2d_p_rid := Adapter.d2dP
  val x_not_match = io.dest_coor.die(0)=/=io.die(0)
  val y_not_match = io.dest_coor.die(1)=/=io.die(1)
  val rev = io.die(0) ^ io.die(1)

  io.rid := io.dest_coor.rid
  val d2d_x_rid = rev.mux(d2d_n_rid, d2d_p_rid)
  val d2d_y_rid = rev.mux(d2d_p_rid, d2d_n_rid)
  when(x_not_match){
    io.rid := d2d_x_rid
  }elsewhen y_not_match {
    io.rid := d2d_y_rid
  }
}

case class Encoding(addrMap: GenericMapping, rid: Int)

class AddrMapping(encodings: Seq[Encoding]) extends Component {
  import Adapter._
  val io = new Bundle {
    val addr_i = in(UInt(mstAddrWidth bits))
    val addr_o = out(UInt(inNocAddrWidth bits))
    val dest = out(new IntraCoor)
    val ch = out UInt(2 bits)
  }
  noIoPrefix()
  io.addr_o := 0
  io.dest.die := 0 // TODO
  io.dest.rid := 0

  for(i <- encodings.indices){
    when(encodings(i).addrMap.hit(io.addr_i)){
      io.dest.rid := encodings(i).rid
      io.addr_o := (~U(encodings(i).addrMap.mask, mstAddrWidth bits) & io.addr_i).resized
    }
  }
  io.ch := 0
  for(i <- globalInterLeaveMapping.indices){
    when(globalInterLeaveMapping(i).hit(io.addr_i)){
      io.ch := i
    }
  }
}

/*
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
 */
/*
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

case class NocLocal() extends Bundle with IMasterSlave {
  import Adapter._
  val wi = Stream(Flit(wideWidth))
  val ni = CStream(Flit(narrowWidth), 2)
  val wo = Stream(Flit(wideWidth))
  val no = CStream(Flit(narrowWidth), 2)

  override def asMaster(): Unit = {
    master(wi)
    master(ni)
    slave(wo)
    slave(no)
  }

  def setIdle(): Unit = {
    wi.setIdle()
    ni.setIdle()
    wo.setBlocked()
    no.setBlocked()
  }

  def setBlock(): Unit = {
    wi.setBlocked()
    ni.setBlocked()
    wo.setIdle()
    no.setIdle()
  }
}

class AxiAdapter extends Component {
  import Adapter._
  import PkgEnum._
  val mAxiConfig = getMstAxiConfig(axiConfig1024)
  val sAxiConfig = getSlvAxiConfig(axiConfig1024)
  val io = new Bundle {
    val noc = master(NocLocal())
    val m = master(Axi4(mAxiConfig))
    val s = slave(Axi4(sAxiConfig))
    val coor = in(IntraCoor())
  }

  Axi4SpecRenamer(io.m)
  Axi4SpecRenamer(io.s)

  val encoding = Seq(
    0x02, 0x03, 0x04, 0x06,
    0x10, 0x20, 0x30, 0x40, 0x50, 0x60, 0x70, 0x80,
    0x12, 0x22, 0x32, 0x42, 0x52, 0x62, 0x72, 0x72
  )
  val u_ar_mapping, u_aw_mapping = new AddrMapping(ddrInterleaveMapping++ocmInterleaveMapping, encoding)

  val no_vc = Vec(io.noc.no.toStreams(localFifoDepth))
  val ni_vc = cloneOf(no_vc)

  val wPkgSet = Seq(W_AWW1024, W_R1024)
  val nVc0pkgSet = Seq(N_B, N_AR)

  val wo_unpack = new Area {
    val flit = io.noc.wo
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

  val u_rid_gen = Seq.fill(2)(new RidGen)
  u_rid_gen.foreach(_.io.die := io.coor.die)

  ni_vc(0) << StreamArbiterFactory().roundRobin.on(Seq(m_b_pack.noc, s_ar_pack.noc))
  u_rid_gen(0).io.dest_coor := ni_vc(0).head.dest
  ni_vc(0).head.rid.removeDataAssignments()
  ni_vc(0).head.rid := u_rid_gen(0).io.rid

  io.noc.ni << CStream(ni_vc, localFifoDepth)
  io.noc.wi << StreamArbiterFactory().roundRobin.on(Seq(s_aww_pack.noc, m_r_pack.noc))
  u_rid_gen(1).io.dest_coor := io.noc.wi.head.dest
  io.noc.wi.head.rid.removeDataAssignments()
  io.noc.wi.head.rid := u_rid_gen(1).io.rid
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
 */