package demo

import noc.Adapter._
import noc._
import spinal.core._
import spinal.lib._

class TopologyV3 extends Component {
  /*
  topology

  0_0 pcie
  0_1 ddr0
  0_2 ddr1     1_0    ocm0                        3_0   ocm2
  0_3 ddr2     1_1-4  vpe0                        3_1-4 vpe2
  0_4 -------- 1_5 ---------- 0x20 spe ---------- 3_5 ------
  0_5 ddr2     1_6-9  vpe1                        3_6-9 vpe3
               1_A    ocm1                        3_A   ocm3
  */

  val nl = 26 // number of local ports: ocm0-3 ddr0-3 vpe0-15 pcie spe
  val nCh = 8 // number of channel A 256b, ch0-3 R/B, ch4-7 AR/AWW
  val io = new Bundle {
    val li = Seq.tabulate(nCh, nl){(_, _) => slave(chA())}
    val lo = Seq.tabulate(nCh, nl){(_, _) => master(chA())}
    val rid = Seq.fill(nl)(out(Flit.interCoor()))
  }

  def newR0(n:Int, nCh:Int, width: Int, name: String, rootRid: Int): Seq[Seq[Router]] = {
    Seq.tabulate(nCh, n){(j, i) =>
      val u = Router(3 downto 0, width)
      u.io.local_rid := (rootRid & 0xF0) | i
      u.io.root_rid := rootRid
      u.setName(s"u_${name}_${rootRid>>4}_${i}_ch$j")
    }
  }

  def newR1(n:Int, nCh:Int, width: Int, name: String): Seq[Seq[Router]] = {
    Seq.tabulate(nCh, n){(j, i) =>
      val u = Router(7 downto 4, width)
      u.io.local_rid := i<<u.ridRange.low
      u.io.root_rid := 0
      u.setName(s"u_${name}_${i}_ch$j")
    }
  }

  val aWidth = chA().fragment.getWidth
  val u_router = Seq(
    newR0( 6, nCh, aWidth, "ar0", 0x04),
    newR0(11, nCh, aWidth, "ar0", 0x15),
    newR0(11, nCh, aWidth, "ar0", 0x35),
    newR1( 4, nCh, aWidth, "ar1"),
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

  u_router.foreach(_.foreach(connect))

  val ioOrderOcm = Seq(
    (1, 0),
    (1, 10),
    (2, 0),
    (2, 10)
  )
  val ioOrderVpe = Seq(1, 2).flatMap{r1 =>
    Seq(1, 2, 3, 4, 6, 7, 8, 9).map(r0 => (r1, r0))
  }
  val ioOrderDdr = Seq(
    (0, 1), (0, 2), (0, 3), (0, 5)
  )
  val ioOrderOther = Seq(
    (0, 0),  // pcie
    (3, 2)   // spe
  )
  val ioOrder = ioOrderOcm++ioOrderDdr++ioOrderVpe++ioOrderOther

  // switch router ids
  val switchIds= Seq(
    (0, 4) -> (3, 0),
    (1, 5) -> (3, 1),
    (2, 5) -> (3, 3)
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

  doConnect(u_router, io.li, io.lo, nCh)

  for(i <- ioOrder.indices){
    val (ring, rid) = ioOrder(i)
    io.rid(i) := u_router(ring).head(rid).io.local_rid
  }
}
