package demo

import axi._
import demo.SingleDie._
import noc.Adapter._
import spinal.core._
import spinal.lib.bus.amba4.axi._

class SingleDieAxiFc extends SingleDie {
  val u_vpe_block = Seq.fill(4)(new VpeBlockAxi)
  for(i <- 0 until 4){
    for(j <- 0 until 4){
      u_vpe_block(i).io.i(j) << io.vpe_i(i*4+j)
      u_vpe_block(i).io.d(j) << io.vpe_d(i*4+j)
    }
  }
  val nPipe = 32
  val mst = u_vpe_block.flatMap(_.io.m) ++ Seq(io.pcie, io.spe)
  val slv = u_ddr_cc.map(_.io.input) ++ io.ocm

  // ddr0-3 ocm ch0-3
  val ocmChMapping = globalInterLeaveMapping.map(m =>
    GenericMapping(m.base | 0xE000000000L, m.mask | 0xF000000000L)
  )
  val u_demux = Seq.fill(mst.size)(new Axi4Demux(axiConfig256S, interleaveMapping))

  val u_ch_arb = Seq.fill(slv.size)(Axi4Arbiter(axiConfig256S, mst.size))

  val ddrSeg = Seq(
    35 downto log2Up(maxGranu*4),
    log2Up(maxGranu)-1 downto 0
  )
  val ocmSeg = Seq(
    20 downto log2Up(maxGranu*4),
    log2Up(maxGranu)-1 downto 0
  )

  for(j <- slv.indices){
    for(i <- mst.indices){
      pipeConnect(u_demux(i).io.outputs(j), u_ch_arb(j).io.inputs(i))
    }
  }
  for(j <- 0 until 4){
    addressTrans(u_ch_arb(j).io.output, ddrSeg) >> slv(j)
  }
  for(j <- 4 until 20){
    addressTrans(u_ch_arb(j).io.output, ocmSeg) >> slv(j)
  }
  mst.zip(u_demux).foreach(z => z._1 >> z._2.io.input)

  def pipeConnect(src: Axi4, sink: Axi4): Unit = {
    src.aw.queue(nPipe)  >> sink.aw
    src.ar.queue(nPipe)  >> sink.ar
    src.w.queue(nPipe)   >> sink.w
    src.r                << sink.r.queue(nPipe)
    src.b                << sink.b.queue(nPipe)
  }

  def addressTrans(src: Axi4, segRange: Seq[Range]): Axi4 = {
    val ar_addr = segRange.map(src.ar.addr(_).asBits).reduce(_ ## _).asUInt
    val aw_addr = segRange.map(src.aw.addr(_).asBits).reduce(_ ## _).asUInt
    val ret = cloneOf(src)
    ret << src
    ret.aw.addr.removeDataAssignments()
    ret.ar.addr.removeDataAssignments()
    ret.aw.addr := aw_addr.resized
    ret.ar.addr := ar_addr.resized
    ret
  }
}

