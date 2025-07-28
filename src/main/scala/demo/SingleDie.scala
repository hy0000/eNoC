package demo

import axi._
import noc.Adapter._
import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._

object SingleDie {
  val ddrMapping = GenericMapping(0x0000000000L, 0xF000000000L)
  val ocmMapping = Seq(
    GenericMapping(0xE000800000L,  0xFFFFE00000L),
    GenericMapping(0xE000A00000L,  0xFFFFE00000L),
    GenericMapping(0xE000C00000L,  0xFFFFE00000L),
    GenericMapping(0xE000E00000L,  0xFFFFE00000L),
  )
  val ddrInterleaveMapping = globalInterLeaveMapping.map{ m =>
    GenericMapping(m.base, ddrMapping.mask | m.mask)
  }
  val ocmInterleaveMapping = ocmMapping.map { m0 =>
    globalInterLeaveMapping.map { m1 =>
      GenericMapping(m0.base | m1.base, m0.mask | m1.mask)
    }
  }
  val interleaveMapping = ddrInterleaveMapping++ocmInterleaveMapping.flatten
}

abstract class SingleDie extends Component {
  val io = new Bundle {
    val ddr = Seq.fill(4)(master(Axi4(axiConfig256M)))
    val ocm = Seq.fill(16)(master(Axi4(axiConfig256M)))
    val vpe = Seq.fill(16)(slave(Axi4(axiConfig256S)))
    val pcie = slave(Axi4(axiConfig256S))
    val spe = slave(Axi4(axiConfig256S))
    val die = in Bits(2 bits)
  }

  val ddrCd = ClockDomain.external("ddr")
  val nocCd = ClockDomain.external("noc")

  (io.ddr++io.ocm++io.vpe++Seq(io.pcie, io.spe)).foreach(Axi4SpecRenamer(_))
  val u_ddr_cc = Seq.fill(4)(Axi4CC(axiConfig256M, nocCd, ddrCd, 8, 8, 16, 16, 8))
  val u_ocm_cc = Seq.fill(16)(Axi4CC(axiConfig256M, nocCd, clockDomain, 8, 8, 16, 16, 8))
  val u_mst_cc = Seq.fill(18)(Axi4CC(axiConfig256S, clockDomain, nocCd, 8, 8, 128, 16, 8))

  val slvCc = u_ocm_cc ++ u_ddr_cc
  val mstOrder = u_mst_cc.map(_.io.output)
  val slvOrder = slvCc.map(_.io.input)

  val mstPorts = io.vpe ++ Seq(io.spe, io.pcie)
  val slvPorts = io.ocm ++ io.ddr

  slvCc.zip(slvPorts).foreach(z => z._1.io.output >> z._2)
  u_mst_cc.zip(mstPorts).foreach(z => z._1.io.input << z._2)
}

abstract class VpeBlock extends Component {
  val io = new Bundle {
    val i = Seq.fill(4)(slave(Axi4(axiConfigVpe)))
    val d = Seq.fill(4)(slave(Axi4(axiConfigVpe)))
    val m = Seq.fill(4)(master(Axi4(axiConfig256S)))
  }
}

class VpeBlockAxi extends VpeBlock {
  val u_r_arb = Seq.fill(4)(new Axi4ReadOnlyArbiter(axiConfig256S, 2))
  val u_w_arb = Seq.fill(4)(new Axi4WriteOnlyArbiter(axiConfig256S, 2, 8))

  for(i <- 0 until 4){
    u_r_arb(i).io.inputs(0) << io.i(i)
    u_w_arb(i).io.inputs(0) << io.i(i)
    u_r_arb(i).io.inputs(1) << io.d(i)
    u_w_arb(i).io.inputs(1) << io.d(i)
    u_r_arb(i).io.output >> io.m(i)
    u_w_arb(i).io.output >> io.m(i)
  }
}