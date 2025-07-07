package demo

import axi._
import demo.SingleDie._
import noc.Adapter._
import spinal.core._
import spinal.lib.bus.amba4.axi._

class SingleDieAxi extends SingleDie {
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
  val l1Mapping = ddrInterleaveMapping ++ ocmChMapping
  val u_demux = Seq.fill(mst.size)(new Axi4Demux(axiConfig256S, l1Mapping))

  val u_ddr_arb = Seq.fill(4)(Axi4Arbiter(axiConfig256S, mst.size))
  val u_ocm_ch_arb = Seq.fill(4)(Axi4Arbiter(axiConfig256S, mst.size))

  val ddrSeg = Seq(
    35 downto log2Up(maxGranu*4),
    log2Up(maxGranu)-1 downto 0
  )
  for(j <- 0 until 4){
    for(i <- mst.indices){
      pipeConnect(u_demux(i).io.outputs(j), u_ddr_arb(j).io.inputs(i))
      pipeConnect(u_demux(i).io.outputs(j+4), u_ocm_ch_arb(j).io.inputs(i))
    }
    addressTrans(u_ddr_arb(j).io.output, ddrSeg) >> slv(j)
  }
  mst.zip(u_demux).foreach(z => z._1 >> z._2.io.input)

  val u_ocm_demux = Seq.fill(4)(new Axi4Demux(u_ocm_ch_arb.head.outputConfig, ocmMapping))

  val ocmSeg = Seq(
    20 downto log2Up(maxGranu*4),
    log2Up(maxGranu)-1 downto 0
  )
  for(ch <- 0 until 4){
    u_ocm_ch_arb(ch).io.output >> u_ocm_demux(ch).io.input
    for(cu <- 0 until 4){
      addressTrans(u_ocm_demux(ch).io.outputs(cu), ocmSeg) >> slv(4+cu*4+ch)
    }
  }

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