package demo

import noc.Adapter._
import noc.Router._
import noc._
import spinal.core._
import spinal.lib._

class Topology extends Component {
  /*
  topology
  0_0 pcie
  0_1 ddr0
  0_2 ddr1     1_00-03 ocm0                       3_00-03 ocm2
  0_3 ddr2     1_04-07 vpe0                       3_04-07 vpe2
  0_4 -------- 1_08 ---------- 0x20 spe ----------3_08 -------
  0_5 ddr2     1_09-12 vpe1                       3_09-12 vpe3
               1_13-16 ocm1                       3_13-16 ocm3
  */

  val nl = 38 // number of local ports: ocm0-15 ddr0-3 vpe0-15  pcie spe
  val nChA = 4 // number of channel A 256b
  val nChB = 2 // number of channel B 64B
  val io = new Bundle {
    val ali = Seq.tabulate(nChA, nl){(_, _) => slave(chA())}
    val alo = Seq.tabulate(nChA, nl){(_, _) => master(chA())}
    val bli = Seq.tabulate(nChB, nl){(_, _) => slave(chB())}
    val blo = Seq.tabulate(nChB, nl){(_, _) => master(chB())}
    val rid = Seq.fill(nl)(out(Flit.interCoor()))
  }

  def newR0(n:Int, nCh:Int, width: Int, name: String, rootRid: Int): Seq[Seq[Router]] = {
    Seq.tabulate(nCh, n){(j, i) =>
      val u = Router(4 downto 0, width)
      u.io.local_rid := (rootRid & 0xE0) | i
      u.io.root_rid := rootRid
      u.setName(s"u_${name}_${rootRid>>5}_${i}_ch$j")
    }
  }

  def newR1(n:Int, nCh:Int, width: Int, name: String): Seq[Seq[Router]] = {
    Seq.tabulate(nCh, n){(j, i) =>
      val u = Router(7 downto 5, width)
      u.io.local_rid := i<<u.ridRange.low
      u.io.root_rid := 0
      u.setName(s"u_${name}_${i}_ch$j")
    }
  }

  val aWidth = chA().fragment.getWidth
  val u_router_a = Seq(
    newR0( 6, 4, aWidth, "ar0", 0x04),
    newR0(17, 4, aWidth, "ar0", 0x28),
    newR0(17, 4, aWidth, "ar0", 0x68),
    newR1( 4, 4, aWidth, "ar1"),
  )

  val bWidth = chB().fragment.getWidth
  val u_router_b = Seq(
    newR0( 6, 2, bWidth, "br0", 0x04),
    newR0(17, 2, bWidth, "br0", 0x28),
    newR0(17, 2, bWidth, "br0", 0x68),
    newR1( 4, 2, bWidth, "br1")
  )

  def connect(r: Seq[Router]): Unit = {
    val nPipe = 8
    r.head.io.no.setBlocked()
    r.head.io.ni.setIdle()
    r.last.io.po.setBlocked()
    r.last.io.pi.setIdle()
    for(i <- r.indices.tail){
      Flit.pipe(r(i-1).io.po, nPipe) >> r(i).io.ni
      r(i-1).io.pi << Flit.pipe(r(i).io.no, nPipe)
    }
  }

  u_router_a.foreach(_.foreach(connect))
  u_router_b.foreach(_.foreach(connect))

  val ioOrderOcm = Seq(1, 2).flatMap{r1 =>
    Seq(4, 5, 6, 7, 9, 10, 11, 12).map(r0 => (r1, r0))
  }
  val ioOrderVpe = Seq(1, 2).flatMap{r1 =>
    Seq(0, 1, 2, 3, 13, 14, 15, 16).map(r0 => (r1, r0))
  }
  val ioOrderDdr = Seq(
    (0, 1), (0, 2), (0, 3), (0, 5)
  )
  val ioOrderOther = Seq(
    (0, 0), // pcie
    (3, 2)  // spe
  )

  val ioOrder = ioOrderOcm++ioOrderDdr++ioOrderVpe++ioOrderOther

  // switch router ids
  val switchIds= Seq(
    (0, 4) -> (3, 0),
    (1, 8) -> (3, 1),
    (2, 8) -> (3, 3)
  )

  def doConnect(routers: Seq[Seq[Seq[Router]]],
                li: Seq[Seq[Stream[Fragment[Bits]]]],
                lo: Seq[Seq[Stream[Fragment[Bits]]]],
                nCh: Int): Unit = {
    for(ch <- 0 until nCh) {
      // connect router and IO
      for (i <- ioOrder.indices) {
        val (ring, rid) = ioOrder(i)
        val r = routers(ring)(ch)(rid)
        lo(ch)(i) << r.io.lo
        li(ch)(i) >> r.io.li
      }
      // connect switch routers
      for ((r0Id, r1Id) <- switchIds) {
        routers(r0Id._1)(ch)(r0Id._2).io.li << routers(r1Id._1)(ch)(r1Id._2).io.lo
        routers(r0Id._1)(ch)(r0Id._2).io.lo >> routers(r1Id._1)(ch)(r1Id._2).io.li
      }
    }
  }

  doConnect(u_router_a, io.ali, io.alo, nChA)
  doConnect(u_router_b, io.bli, io.blo, nChB)

  for(i <- ioOrder.indices){
    val (ring, rid) = ioOrder(i)
    io.rid(i) := u_router_a(ring).head(rid).io.local_rid
  }
}

class TopologyV2 extends Component {
  /*
  topology
  0_0 pcie
  0_1 ddr0
  0_2 ddr1     1_00-03 ocm0                       3_00-03 ocm2
  0_3 ddr2     1_04-07 vpe0                       3_04-07 vpe2
  0_4 -------- 1_08 ---------- 0x20 spe ----------3_08 -------
  0_5 ddr2     1_09-12 vpe1                       3_09-12 vpe3
               1_13-16 ocm1                       3_13-16 ocm3
  */

  val nl = 38 // number of local ports: ocm0-15 ddr0-3 vpe0-15  pcie spe
  val nChA = 4 // number of channel A 256b
  val nChB = 2 // number of channel B 64B
  val io = new Bundle {
    val ali = Seq.tabulate(nChA, nl){(_, _) => slave(chA())}
    val alo = Seq.tabulate(nChA, nl){(_, _) => master(chA())}
    val bli = Seq.tabulate(nChB, nl){(_, _) => slave(chB())}
    val blo = Seq.tabulate(nChB, nl){(_, _) => master(chB())}
    val rid = Seq.fill(nl)(out(Flit.interCoor()))
  }

  def newR0(n:Int, nCh:Int, width: Int, name: String, rootRid: Int): Seq[Seq[Router]] = {
    Seq.tabulate(nCh, n){(j, i) =>
      val u = Router(4 downto 0, width)
      u.io.local_rid := (rootRid & 0xE0) | i
      u.io.root_rid := rootRid
      u.setName(s"u_${name}_${rootRid>>5}_${i}_ch$j")
    }
  }

  def newR1(n:Int, nCh:Int, width: Int, name: String): Seq[Seq[Router]] = {
    Seq.tabulate(nCh, n){(j, i) =>
      val u = Router(7 downto 5, width)
      u.io.local_rid := i<<u.ridRange.low
      u.io.root_rid := 0
      u.setName(s"u_${name}_${i}_ch$j")
    }
  }

  val aWidth = chA().fragment.getWidth
  val u_router_a = Seq(
    newR0( 6, 4, aWidth, "ar0", 0x04),
    newR0(17, 4, aWidth, "ar0", 0x28),
    newR0(17, 4, aWidth, "ar0", 0x68),
    newR1( 4, 4, aWidth, "ar1"),
  )

  val bWidth = chB().fragment.getWidth
  val u_router_b = Seq(
    newR0( 6, 2, bWidth, "br0", 0x04),
    newR0(17, 2, bWidth, "br0", 0x28),
    newR0(17, 2, bWidth, "br0", 0x68),
    newR1( 4, 2, bWidth, "br1")
  )

  def connect(r: Seq[Router]): Unit = {
    val nPipe = 8
    r.head.io.no.setBlocked()
    r.head.io.ni.setIdle()
    r.last.io.po.setBlocked()
    r.last.io.pi.setIdle()
    for(i <- r.indices.tail){
      Flit.pipe(r(i-1).io.po, nPipe) >> r(i).io.ni
      r(i-1).io.pi << Flit.pipe(r(i).io.no, nPipe)
    }
  }

  u_router_a.foreach(_.foreach(connect))
  u_router_b.foreach(_.foreach(connect))

  val ioOrderOcm = Seq(1, 2).flatMap{r1 =>
    Seq(0, 1, 2, 3, 13, 14, 15, 16).map(r0 => (r1, r0))
  }
  val ioOrderVpe = Seq(1, 2).flatMap{r1 =>
    Seq(4, 5, 6, 7, 9, 10, 11, 12).map(r0 => (r1, r0))
  }
  val ioOrderDdr = Seq(
    (0, 1), (0, 2), (0, 3), (0, 5)
  )
  val ioOrderOther = Seq(
    (0, 0), // pcie
    (3, 2)  // spe
  )

  val ioOrder = ioOrderOcm++ioOrderDdr++ioOrderVpe++ioOrderOther

  // switch router ids
  val switchIds= Seq(
    (0, 4) -> (3, 0),
    (1, 8) -> (3, 1),
    (2, 8) -> (3, 3)
  )

  def doConnect(routers: Seq[Seq[Seq[Router]]],
                li: Seq[Seq[Stream[Fragment[Bits]]]],
                lo: Seq[Seq[Stream[Fragment[Bits]]]],
                nCh: Int): Unit = {
    for(ch <- 0 until nCh) {
      // connect router and IO
      for (i <- ioOrder.indices) {
        val (ring, rid) = ioOrder(i)
        val r = routers(ring)(ch)(rid)
        lo(ch)(i) << r.io.lo
        li(ch)(i) >> r.io.li
      }
      // connect switch routers
      for ((r0Id, r1Id) <- switchIds) {
        routers(r0Id._1)(ch)(r0Id._2).io.li << routers(r1Id._1)(ch)(r1Id._2).io.lo
        routers(r0Id._1)(ch)(r0Id._2).io.lo >> routers(r1Id._1)(ch)(r1Id._2).io.li
      }
    }
  }

  doConnect(u_router_a, io.ali, io.alo, nChA)
  doConnect(u_router_b, io.bli, io.blo, nChB)

  for(i <- ioOrder.indices){
    val (ring, rid) = ioOrder(i)
    io.rid(i) := u_router_a(ring).head(rid).io.local_rid
  }
}