package demo

import noc._
import noc2.{AxiAdapter2, RouterCore256}
import axi._
import demo.SingleDie.pipe
import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._
import spinal.lib.bus.misc._

object SingleDie {
  def pipe[T<:Data](s: Stream[T], n: Int): Stream[T] = {
    val p = Seq.fill(n)(cloneOf(s))
    for(i <- 1 until n){
      p(i) << p(i-1).pipelined(StreamPipe.FULL)
    }
    p.head << s.pipelined(StreamPipe.FULL)
    p.last
  }
}

abstract class SingleDieAbs extends Component {
  def ddrAxiConfig: Axi4Config
  def ocmAxiConfig: Axi4Config
  def coreAxiConfig: Axi4Config

  val io = new Bundle {
    val ddr = Seq.fill(4)(master(Axi4(ddrAxiConfig)))
    val ocm = Seq.fill(4)(master(Axi4(ocmAxiConfig)))
    val core = Seq.fill(4)(slave(Axi4(coreAxiConfig)))
  }
  val nPipe = 8
  (io.ddr++io.ocm++io.core).foreach(Axi4SpecRenamer(_))

  val ddrCd = ClockDomain.external("ddr")
  val u_ddr_cc = Seq.fill(4)(Axi4CC(ddrAxiConfig, clockDomain, ddrCd, 8, 8, 16, 16, 8))
  for(i <- 0 until 4){
    u_ddr_cc(i).io.output >> io.ddr(i)
  }
}

class SingleDie1024 extends SingleDieAbs {
  import Adapter._

  override def ddrAxiConfig:  Axi4Config = axiConfig1024M
  override def ocmAxiConfig:  Axi4Config = axiConfig1024M
  override def coreAxiConfig: Axi4Config = axiConfig1024S


  val u_adapter = Seq.fill(12)(new AxiAdapter)

  for (i <- 0 until 4){
    u_adapter(i+0).io.m >> u_ddr_cc(i).io.input
    u_adapter(i+4).io.m >> io.ocm(i)
    u_adapter(i+8).io.s << io.core(i)
    u_adapter(i+0).io.s.setIdle()
    u_adapter(i+4).io.s.setIdle()
    u_adapter(i+8).io.m.setBlocked()
    addPrePopTask{() =>
      u_adapter(i+0).setName(s"u_adapter_ddr_$i")
      u_adapter(i+4).setName(s"u_adapter_ocm_$i")
      u_adapter(i+8).setName(s"u_adapter_core_$i")
    }
  }

  // topology
  def newR0() = RouterCore(
    wideWidth = wideWidth,
    narrowWidth = narrowWidth,
    ridRange = 3 downto 0,
    vc = 2 ,
    vcFifoDepth = nPipe*2
  )
  val u_r0 = Seq.tabulate(3, 5){(r1, r0) =>
    val u = newR0()
    u.io.local_rid := (r1<<4) | r0
    if(r1==0){
      u.io.root_rid := 3
    }else{
      u.io.root_rid := 2
    }
    u
  }
  val u_r1 = (0 until 3).map { r1 =>
    val u = newR0().copy(ridRange = 7 downto 4)
    u.io.local_rid := r1<<4
    u.io.root_rid := 0
    u
  }

  for(r1 <- 0 until 3){
    for(r0 <- 0 until 5){
      if(r0>0){
        u_r0(r1)(r0-1).io.w.pi                << pipe(u_r0(r1)(r0).io.w.no, nPipe)
        pipe(u_r0(r1)(r0-1).io.w.po, nPipe)   >> u_r0(r1)(r0).io.w.ni
        u_r0(r1)(r0-1).io.n.pi                << u_r0(r1)(r0).io.n.no.s2mPipe(nPipe)
        u_r0(r1)(r0-1).io.n.po.s2mPipe(nPipe) >> u_r0(r1)(r0).io.n.ni
      }
      if(r0==0){
        u_r0(r1)(r0).io.w.no.setBlocked()
        u_r0(r1)(r0).io.w.ni.setIdle()
        u_r0(r1)(r0).io.n.no.setBlocked()
        u_r0(r1)(r0).io.n.ni.setIdle()
      }
      if(r0==4){
        u_r0(r1)(r0).io.w.po.setBlocked()
        u_r0(r1)(r0).io.w.pi.setIdle()
        u_r0(r1)(r0).io.n.po.setBlocked()
        u_r0(r1)(r0).io.n.pi.setIdle()
      }
    }
    if(r1>0){
      u_r1(r1-1).io.w.pi                << pipe(u_r1(r1).io.w.no, nPipe)
      pipe(u_r1(r1-1).io.w.po, nPipe)   >> u_r1(r1).io.w.ni
      u_r1(r1-1).io.n.pi                << u_r1(r1).io.n.no.s2mPipe(nPipe)
      u_r1(r1-1).io.n.po.s2mPipe(nPipe) >> u_r1(r1).io.n.ni
    }
    if(r1==0){
      u_r1(r1).io.w.no.setBlocked()
      u_r1(r1).io.w.ni.setIdle()
      u_r1(r1).io.n.no.setBlocked()
      u_r1(r1).io.n.ni.setIdle()
    }
    if(r1==2){
      u_r1(r1).io.w.po.setBlocked()
      u_r1(r1).io.w.pi.setIdle()
      u_r1(r1).io.n.po.setBlocked()
      u_r1(r1).io.n.pi.setIdle()
    }
  }
  val m1 = Seq(
    // ddr
    (0, 0) -> u_adapter(0),
    (0, 1) -> u_adapter(1),
    (0, 2) -> u_adapter(2),
    (0, 4) -> u_adapter(3),
    // ocm
    (1, 1) -> u_adapter(4),
    (1, 3) -> u_adapter(5),
    (2, 1) -> u_adapter(6),
    (2, 3) -> u_adapter(7),
    // core
    (1, 0) -> u_adapter(8),
    (1, 4) -> u_adapter(9),
    (2, 0) -> u_adapter(10),
    (2, 4) -> u_adapter(11),
  )
  for((rid, ad) <- m1){
    u_r0(rid._1)(rid._2).io.w.lo >> ad.io.wo
    u_r0(rid._1)(rid._2).io.w.li << ad.io.wi
    u_r0(rid._1)(rid._2).io.n.lo >> ad.io.no
    u_r0(rid._1)(rid._2).io.n.li << ad.io.ni
    ad.io.coor.rid := (rid._1 << 4) | rid._2
    ad.io.coor.die := 0
  }
  val m2 = Seq(
    (0, 3) -> u_r1(0),
    (1, 2) -> u_r1(1),
    (2, 2) -> u_r1(2)
  )
  for((rid, r1) <- m2){
    u_r0(rid._1)(rid._2).io.w.lo >> r1.io.w.li
    u_r0(rid._1)(rid._2).io.w.li << r1.io.w.lo
    u_r0(rid._1)(rid._2).io.n.lo >> r1.io.n.li
    u_r0(rid._1)(rid._2).io.n.li << r1.io.n.lo
  }
}

class SingleDie256 extends SingleDieAbs {
  import Adapter._

  override def ddrAxiConfig:  Axi4Config = axiConfig1024M.copy(dataWidth = 256)
  override def ocmAxiConfig:  Axi4Config = axiConfig1024S
  override def coreAxiConfig: Axi4Config = axiConfig1024S

  val mapping = Seq(
    SizeMapping(0x000000000L, 4 GiB), // ddr
    SizeMapping(0x100000000L, 4 GiB)  // ocm
  )
  val u_demux = Seq.fill(4)(new Axi4Demux(coreAxiConfig, mapping))
  val u_adapter = Seq.fill(8)(new AxiAdapter2)

  for (i <- 0 until 4){
    u_demux(i).io.input << io.core(i)
    u_demux(i).io.outputs(0) >> u_adapter(i+4).io.s
    u_demux(i).io.outputs(1) >> io.ocm(i)
    for(j <- 0 until 4){
      if(i==j){
        u_adapter(i+0).io.m(j) >> u_ddr_cc(i).io.input
      }else{
        u_adapter(i+0).io.m(j).setBlocked()
      }
      u_adapter(i+4).io.m(j).setBlocked()
    }
    u_adapter(i+0).io.s.setIdle()
    addPrePopTask{() =>
      u_adapter(i+0).setName(s"u_adapter_ddr_$i")
      u_adapter(i+4).setName(s"u_adapter_core_$i")
    }
  }

  // topology
  def newR0() = RouterCore256(ridRange = 3 downto 0)

  val u_r0 = Seq.tabulate(3, 5){(r1, r0) =>
    val u = newR0()
    u.io.local_rid := (r1<<4) | r0
    if(r1==0){
      u.io.root_rid := 3
    }else{
      u.io.root_rid := 2
    }
    u
  }
  val u_r1 = (0 until 3).map { r1 =>
    val u = newR0().copy(ridRange = 7 downto 4)
    u.io.local_rid := r1<<4
    u.io.root_rid := 0
    u
  }

  for(i <- 0 until 4){
    for(r1 <- 0 until 3){
      for(r0 <- 0 until 5){
        if(r0>0){
          u_r0(r1)(r0-1).io.pi(i)              << pipe(u_r0(r1)(r0).io.no(i), nPipe)
          pipe(u_r0(r1)(r0-1).io.po(i), nPipe) >> u_r0(r1)(r0).io.ni(i)
        }
        if(r0==0){
          u_r0(r1)(r0).io.no(i).setBlocked()
          u_r0(r1)(r0).io.ni(i).setIdle()
        }
        if(r0==4){
          u_r0(r1)(r0).io.po(i).setBlocked()
          u_r0(r1)(r0).io.pi(i).setIdle()
        }
      }
      if(r1>0){
        u_r1(r1-1).io.pi(i)              << pipe(u_r1(r1).io.no(i), nPipe)
        pipe(u_r1(r1-1).io.po(i), nPipe) >> u_r1(r1).io.ni(i)
      }
      if(r1==0){
        u_r1(r1).io.no(i).setBlocked()
        u_r1(r1).io.ni(i).setIdle()
      }
      if(r1==2){
        u_r1(r1).io.po(i).setBlocked()
        u_r1(r1).io.pi(i).setIdle()
      }
    }
  }

  val m1 = Seq(
    // ddr
    (0, 0) -> u_adapter(0),
    (0, 1) -> u_adapter(1),
    (0, 2) -> u_adapter(2),
    (0, 4) -> u_adapter(3),
    // core
    (1, 0) -> u_adapter(4),
    (1, 4) -> u_adapter(5),
    (2, 0) -> u_adapter(6),
    (2, 4) -> u_adapter(7),
  )
  val m2 = Seq(
    (0, 3) -> u_r1(0),
    (1, 2) -> u_r1(1),
    (2, 2) -> u_r1(2)
  )
  val m3 = Seq(
    (1, 1),
    (1, 3),
    (2, 1),
    (2, 3),
  )
  for(i <- 0 until 4){
    for((rid, ad) <- m1){
      u_r0(rid._1)(rid._2).io.lo(i) >> ad.io.lo(i)
      u_r0(rid._1)(rid._2).io.li(i) << ad.io.li(i)
    }
    for((rid, r1) <- m2){
      u_r0(rid._1)(rid._2).io.lo(i) >> r1.io.li(i)
      u_r0(rid._1)(rid._2).io.li(i) << r1.io.lo(i)
    }
    for(rid <- m3){
      u_r0(rid._1)(rid._2).io.lo(i).setBlocked()
      u_r0(rid._1)(rid._2).io.li(i).setIdle()
    }
  }
  for((rid, ad) <- m1){
    ad.io.coor.rid := (rid._1 << 4) | rid._2
    ad.io.coor.die := 0
  }
}