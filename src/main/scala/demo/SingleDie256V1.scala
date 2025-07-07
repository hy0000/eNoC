package demo

import demo.SingleDie._
import noc._

class SingleDie256V1 extends SingleDie {
  val encoding = Seq(
    Encoding(ddrInterleaveMapping(0), 0x01),
    Encoding(ddrInterleaveMapping(1), 0x02),
    Encoding(ddrInterleaveMapping(2), 0x03),
    Encoding(ddrInterleaveMapping(3), 0x05),
    Encoding(ocmInterleaveMapping(0)(0), 0x24),
    Encoding(ocmInterleaveMapping(0)(1), 0x25),
    Encoding(ocmInterleaveMapping(0)(2), 0x26),
    Encoding(ocmInterleaveMapping(0)(3), 0x27),
    Encoding(ocmInterleaveMapping(1)(0), 0x29),
    Encoding(ocmInterleaveMapping(1)(1), 0x2A),
    Encoding(ocmInterleaveMapping(1)(2), 0x2B),
    Encoding(ocmInterleaveMapping(1)(3), 0x2C),
    Encoding(ocmInterleaveMapping(2)(0), 0x64),
    Encoding(ocmInterleaveMapping(2)(1), 0x65),
    Encoding(ocmInterleaveMapping(2)(2), 0x66),
    Encoding(ocmInterleaveMapping(2)(3), 0x67),
    Encoding(ocmInterleaveMapping(3)(0), 0x69),
    Encoding(ocmInterleaveMapping(3)(1), 0x6A),
    Encoding(ocmInterleaveMapping(3)(2), 0x6B),
    Encoding(ocmInterleaveMapping(3)(3), 0x6C)
  )

  val u_vpe_block = Seq.fill(4)(new VpeBlockAxi)
  for(i <- 0 until 4){
    for(j <- 0 until 4){
      u_vpe_block(i).io.i(j) << io.vpe_i(i*4+j)
      u_vpe_block(i).io.d(j) << io.vpe_d(i*4+j)
    }
  }

  val u_adapter_mst = Seq.fill(16+2)(AdapterMst(encoding)) // 16vpe pcie spe
  val u_adapter_slv = Seq.fill(16+4)(new AdapterSlv) // 16ocm 4ddr

  val mstOrder = u_vpe_block.flatMap(_.io.m) ++ Seq(io.pcie, io.spe)
  val slvOrder = io.ocm ++ u_ddr_cc.map(_.io.input)

  u_adapter_mst.zip(mstOrder).foreach(z => z._1.io.s << z._2)
  u_adapter_slv.zip(slvOrder).foreach(z => z._1.io.m >> z._2)

  // TODO
  u_adapter_mst.foreach{a =>
    a.io.m32.setBlocked()
    a.io.s32.setIdle()
  }
  u_adapter_slv.foreach{a =>
    a.io.m32.setBlocked()
  }

  // drive die
  (u_adapter_mst.map(_.io.coor.die)++u_adapter_slv.map(_.io.coor.die)).foreach(_ := io.die)

  val u_topology = new Topology

  for(mstId <- u_adapter_mst.indices){
    for(ch <- 0 until 4){
      u_topology.io.alo(ch)(20+mstId) >> u_adapter_mst(mstId).io.alo(ch)
      u_topology.io.ali(ch)(20+mstId) << u_adapter_mst(mstId).io.ali(ch)
    }
    for(ch <- 0 until 2){
      u_topology.io.blo(ch)(20+mstId) >> u_adapter_mst(mstId).io.blo(ch)
      u_topology.io.bli(ch)(20+mstId) << u_adapter_mst(mstId).io.bli(ch)
    }
    u_adapter_mst(mstId).io.coor.rid := u_topology.io.rid(20+mstId)
  }

  for(slvId <- u_adapter_slv.indices){
    u_adapter_slv(slvId).io.coor.rid := u_topology.io.rid(slvId)
    for(ch <- 0 until 4){
      if(slvId % 4==ch){
        u_topology.io.alo(ch)(slvId) >> u_adapter_slv(slvId).io.alo
        u_topology.io.ali(ch)(slvId) << u_adapter_slv(slvId).io.ali
      }else{
        u_topology.io.alo(ch)(slvId).setBlocked()
        u_topology.io.ali(ch)(slvId).setIdle()
      }
    }
    for(ch <- 0 until 2){
      u_topology.io.blo(ch)(slvId) >> u_adapter_slv(slvId).io.blo(ch)
      u_topology.io.bli(ch)(slvId) << u_adapter_slv(slvId).io.bli(ch)
    }
  }
}