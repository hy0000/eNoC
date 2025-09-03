package noc

import axi._
import noc.Adapter._
import noc.Flit
import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._
import spinal.lib.fsm._
import util.BB._

object Adapter {
  val maxGranu = (512 Byte).toLong
  val globalInterLeaveMapping = Seq.tabulate(4){ i =>
    GenericMapping(maxGranu * i, maxGranu*3)
  }
  val localFifoDepth = 4
  val inNocIdWidth = 12
  val inNocAddrWidth = 44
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

  val chBWidth = scala.math.max(
    (new FlitAxi32).getPackedWidth,
    (new FlitAxi).getPackedWidth
  )

  def chA(): Stream[Fragment[Bits]] = {
    val ret = Stream(Fragment(Bits(256 bits)))
    ret.payload.setPartialName("")
    ret
  }

  def chB(): Stream[Fragment[Bits]] = {
    val ret = Stream(Fragment(Bits(32 bits)))
    ret.payload.setPartialName("")
    ret
  }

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
    val d2d_map_reg = in Vec(Bits(32 bits), 6)
    val gid_reg = in Bits(15 bits)
    val gid = in Bits(15 bits)
    val d2d = in Bits(2 bits)
    val nid = in UInt(5 bits)
    val rid = out (Flit.interCoor())
  }

  val u_rid_table = new RidTable
  val u_gid_table = new GidTable

  u_rid_table.io.nid := io.nid
  u_gid_table.io.gid := io.gid
  u_gid_table.io.gid_reg := io.gid_reg
  u_gid_table.io.d2d_map_reg := io.d2d_map_reg

  val rid_map = Vec(Flit.interCoor(), 4)
  rid_map(0) := u_rid_table.io.rid
  rid_map(1) := (0 << 4) | 1 // ucie 1
  rid_map(2) := (0 << 4) | 2 // ucie 2
  rid_map(2) := (0 << 4) | 2 // serdes
  io.rid := rid_map(io.d2d.asUInt)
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

class RidTable extends Component {
  val io = new Bundle {
    val nid = in UInt(5 bits)
    val rid = out (Flit.interCoor())
  }
  noIoPrefix()
  val encodingR1 = Seq(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 3, 3, 3, 3)
  val encodingR0 = Seq(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 0, 1, 3, 4, 0, 0, 1, 3, 4)
  val encoding = encodingR1.zip(encodingR0).map(z => (z._1 << 4) | z._2)
  switch(io.nid){
    for((rid, i) <- encoding.zipWithIndex){
      is(i){ io.rid := rid}
    }
    default{ io.rid.setAll()}
  }
}

class GidTable extends Component {
  val io = new Bundle {
    val d2d_map_reg = in Vec(Bits(32 bits), 6)
    val gid_reg = in Bits(15 bits)
    val gid = in Bits(15 bits)
    val d2d = out Bits(2 bits)
  }
  val layer = Vec(Bits(64 bits), 3)
  val d2d = Vec(Bits(2 bits), 3)
  val local_routing = io.gid===0
  io.d2d := 0

  for(i <- 0 until 3){
    layer(i) := io.d2d_map_reg(i*2+1) ## io.d2d_map_reg(i*2)
    d2d(i) := layer(i)(io.gid(i, 5 bits).asUInt, 2 bits)
    when(io.gid_reg(i, 5 bits)=/=io.gid(i, 5 bits)){
      io.d2d := d2d(i)
    }
  }
  when(local_routing){
    io.d2d := 0
  }
}

object Ve extends App {
  Config.spinal.generateVerilog(new RidGen)
}

class AxiWPack extends Component {
  val io = new Bundle {
    val w = slave(Stream(Axi4W(axiConfig256S)))
    val wp = master(chA())
  }
  Axi4ChRenamer(io.w)

  val w_stage = (0 until 3).scanLeft(io.w)((a, _) => a.m2sAvr())

  val w_has_last = w_stage.map(w => w.valid & w.last).orR
  val w_all_valid = w_stage.map(_.valid).andR
  val w_cnt = Counter(2 bits)
  val w_buffer_ready = w_has_last | w_all_valid

  val valid_strb = w_stage.reverse.map(w => w.valid.mux(w.strb, w.strb.getZero))
  val strb = Vec(valid_strb).asBits
  val packed_fire = io.wp.fire

  io.wp.fragment.clearAll()
  w_stage.last.ready.clear()

  val fsm = new StateMachine {
    val STRB = makeInstantEntry()
    val DATA = new State

    STRB.whenIsActive{
      io.wp.valid := w_buffer_ready
      io.wp.fragment(255 downto 128) := strb
      io.wp.last.clear()
      when(packed_fire){
        goto(DATA)
      }
    }

    DATA.whenIsActive{
      io.wp.valid := w_stage.last.valid
      io.wp.fragment := w_stage.last.data
      io.wp.last := w_stage.last.last
      w_stage.last.ready := io.wp.ready
      when(packed_fire){
        w_cnt.increment()
        when(io.wp.last){
          w_cnt.clear()
          goto(STRB)
        } elsewhen w_cnt.willOverflowIfInc {
          goto(STRB)
        }
      }
    }
  }
}