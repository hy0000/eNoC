package demo

import axi.ArRestrict
import demo.SingleDie._
import noc._

class SingleDie256V3 extends SingleDie {
  val encoding = Seq(
    Encoding(ddrInterleaveMapping(0), 0x01),
    Encoding(ddrInterleaveMapping(1), 0x02),
    Encoding(ddrInterleaveMapping(2), 0x03),
    Encoding(ddrInterleaveMapping(3), 0x05),
    Encoding(ocmMapping(0), 0x10),
    Encoding(ocmMapping(1), 0x1A),
    Encoding(ocmMapping(2), 0x30),
    Encoding(ocmMapping(3), 0x3A)
  )

  val u_ar_restrict = mstPorts.map{p =>
    val u = new ArRestrict(mstPorts.head.config)
    p.ar.ready.removeDataAssignments()
    p.ar >> u.io.src
    u
  }
  u_ar_restrict.zip(u_mst_cc).foreach{z =>
    z._2.io.input.ar.valid.removeDataAssignments()
    z._2.io.input.ar.payload.removeDataAssignments()
    z._1.io.sink >> z._2.io.input.ar
  }

  val u_adapter_mst = Seq.fill(16+2)(nocCd(new AdapterMstV3(encoding))) // 16vpe pcie spe
  val u_adapter_slv = Seq.fill(16+4)(nocCd(new AdapterSlvV3)) // 16ocm + 4ddr

  u_adapter_mst.zip(mstOrder).foreach(z => z._1.io.s << z._2)
  u_adapter_slv.zip(slvOrder).foreach(z => z._1.io.m >> z._2)

  // drive die
  (u_adapter_mst.map(_.io.coor.die)++u_adapter_slv.map(_.io.coor.die)).foreach(_ := io.die)

  val u_topology = nocCd(new TopologyV3)

  for(mstId <- u_adapter_mst.indices){
    for(ch <- 0 until 4){
      u_topology.io.lo(ch)(8+mstId) >> u_adapter_mst(mstId).io.lo(ch)
      u_topology.io.li(ch)(8+mstId).setIdle()
      u_topology.io.lo(ch+4)(8+mstId).setBlocked()
      u_topology.io.li(ch+4)(8+mstId) << u_adapter_mst(mstId).io.li(ch)
    }
    u_adapter_mst(mstId).io.coor.rid := u_topology.io.rid(8+mstId)
  }

  for(ch <- 0 until 4){
    // ocm
    for(slvId <- 0 until 4){
      u_topology.io.lo(ch)(slvId).setBlocked()
      u_topology.io.li(ch)(slvId) << u_adapter_slv(slvId*4+ch).io.li
      u_topology.io.lo(ch+4)(slvId) >> u_adapter_slv(slvId*4+ch).io.lo
      u_topology.io.li(ch+4)(slvId).setIdle()
      u_adapter_slv(slvId*4+ch).io.coor.rid := u_topology.io.rid(slvId)
    }
    // ddr
    for(slvId <- 0 until 4){
      if(slvId % 4==ch){
        u_topology.io.lo(ch)(4+slvId).setBlocked()
        u_topology.io.li(ch)(4+slvId) << u_adapter_slv(16+slvId).io.li
        u_topology.io.lo(ch+4)(4+slvId) >> u_adapter_slv(16+slvId).io.lo
        u_topology.io.li(ch+4)(4+slvId).setIdle()
        u_adapter_slv(16+slvId).io.coor.rid := u_topology.io.rid(4+slvId)
      }else{
        u_topology.io.lo(ch)(4+slvId).setBlocked()
        u_topology.io.li(ch)(4+slvId).setIdle()
        u_topology.io.lo(ch+4)(4+slvId).setBlocked()
        u_topology.io.li(ch+4)(4+slvId).setIdle()
      }
    }
  }
}