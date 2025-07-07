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
    val vpe_d = Seq.fill(16)(slave(Axi4(axiConfigVpe)))
    val vpe_i = Seq.fill(16)(slave(Axi4(axiConfigVpe)))
    val pcie = slave(Axi4(axiConfig256S))
    val spe = slave(Axi4(axiConfig256S))
    val die = in Bits(2 bits)
  }

  val ddrCd = ClockDomain.external("ddr")

  (io.ddr++io.ocm++io.vpe_d++io.vpe_i++Seq(io.pcie, io.spe)).foreach(Axi4SpecRenamer(_))
  val u_ddr_cc = Seq.fill(4)(Axi4CC(axiConfig256M, clockDomain, ddrCd, 8, 8, 16, 16, 8))
  for(i <- 0 until 4){
    u_ddr_cc(i).io.output >> io.ddr(i)
  }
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