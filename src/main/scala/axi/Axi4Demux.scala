package axi

import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._
import spinal.lib.bus.misc._

case class GenericMapping(base: Long,  mask: Long) extends AddressMapping {
  override def hit(address: UInt): Bool = {
    (address & mask) === base
  }
}

// Axi4 Demux depends on unique id attribute which can achieve infinite outstanding
class Axi4Demux(axiConfig: Axi4Config, decodings: Seq[GenericMapping], awPending: Int = 8) extends Component {
  val io = new Bundle {
    val input = slave(Axi4(axiConfig))
    val outputs = Vec(master(Axi4(axiConfig)), decodings.size)
  }

  val awSel = decodings.map(_.hit(io.input.aw.addr))
  val awFork = StreamFork2(io.input.aw)
  val awDe = StreamDemuxOh(awFork._1, awSel)
  val wSel = awFork._2.translateWith(awSel.asBits()).queue(awPending)
  val wHalt = io.input.w.haltWhen(!wSel.valid)
  val wDe = StreamDemuxOh(wHalt, wSel.payload.asBools)
  wSel.ready := wHalt.last && wHalt.fire

  val arSel = decodings.map(_.hit(io.input.ar.addr))
  val arDe = StreamDemuxOh(io.input.ar, arSel)

  for(i <- io.outputs.indices){
    awDe(i) >> io.outputs(i).aw
    wDe(i) >> io.outputs(i).w
    arDe(i) >> io.outputs(i).ar
  }

  io.input.r << StreamArbiterFactory().transactionLock.roundRobin.on(io.outputs.map(_.r))
  io.input.b << StreamArbiterFactory().transactionLock.roundRobin.on(io.outputs.map(_.b))
}

class Axi4Interleave(axiConfig: Axi4Config, granu: BigInt, n: Int, awPending: Int = 8) extends Component {
  val io = new Bundle {
    val input = slave(Axi4(axiConfig))
    val outputs = Vec(master(Axi4(axiConfig)), n)
  }
  val rangeSel = log2Up(granu*n)-1 downto log2Up(granu)

  val awSel = io.input.aw.addr(rangeSel)
  val awFork = StreamFork2(io.input.aw)
  val awDe = StreamDemux(awFork._1, awSel, n)
  val wSel = awFork._2.translateWith(awSel).queue(awPending)
  val wHalt = io.input.w.haltWhen(!wSel.valid)
  val wDe = StreamDemux(wHalt, wSel.payload, n)
  wSel.ready := wHalt.last && wHalt.fire

  val arSel = io.input.ar.addr(rangeSel)
  val arDe = StreamDemux(io.input.ar, arSel, n)

  for(i <- io.outputs.indices){
    awDe(i) >> io.outputs(i).aw
    wDe(i) >> io.outputs(i).w
    arDe(i) >> io.outputs(i).ar
  }

  io.input.r << StreamArbiterFactory().transactionLock.roundRobin.on(io.outputs.map(_.r))
  io.input.b << StreamArbiterFactory().transactionLock.roundRobin.on(io.outputs.map(_.b))
}