package noc

import spinal.core._
import spinal.lib._
import Router._

object Router {
  def newCh(width: Int): Stream[Fragment[Bits]] = Stream(Fragment(Bits(width bits)))

  implicit def flitPrimed(that: Stream[Fragment[Bits]]) = new FlitPrimed(that)

  def packFlit(flit: Stream[Flit]): Stream[Fragment[Bits]] = {
    val first = RegNextWhen(flit.last, flit.fire, True)
    val ret = Stream(Fragment(Bits(flit.bodyWidth bits)))
    ret.arbitrationFrom(flit)
    ret.fragment := flit.body
    ret.last := flit.last
    when(first){
      ret.fragment(0, flit.head.getPackedWidth bits) := flit.head.packed
    }
    ret
  }
}

class FlitPrimed(that: Stream[Fragment[Bits]]) {
  def getHead: FlitHead = {
    val head = FlitHead()
    head.unpack(that.fragment)
    val first = that.isFirst
    val head_buffer = RegNextWhen(head, first)
    Mux(first, head, head_buffer)
  }

  def toFlit: Stream[Flit] = {
    val flit = Stream(Flit(that.fragment.getWidth))
    flit.arbitrationFrom(that)
    flit.head := getHead
    flit.body := that.fragment
    flit.last := that.last
    flit
  }
}

case class Router(ridRange: Range, width: Int) extends Component {
  val io = new Bundle {
    val po, no, lo = master(newCh(width))
    val pi, ni, li = slave(newCh(width))
    val local_rid, root_rid = in(Flit.interCoor())
  }

  val li_flit = io.li.toFlit
  val ni_flit = io.ni.toFlit
  val pi_flit = io.pi.toFlit

  val u_demux = new LocalEjector(ridRange)
  u_demux.io.li << li_flit.translateWith(li_flit.head)
  u_demux.io.local_rid := io.local_rid
  u_demux.io.root_rid := io.root_rid

  val l2p, l2n = Stream(Flit(width))

  Seq(l2p, l2n).foreach{f =>
    f.body := li_flit.body
    f.last := li_flit.last
  }
  l2p.arbitrationFrom(u_demux.io.po)
  l2p.head := u_demux.io.po.payload
  l2n.arbitrationFrom(u_demux.io.no)
  l2n.head := u_demux.io.no.payload

  val p2n, p2l = Stream(Flit(width))
  val n2p, n2l = Stream(Flit(width))
  val u_p_ejector, u_n_ejector = Ejector()

  Ejector.connect(u_p_ejector, pi_flit, p2n, p2l)
  Ejector.connect(u_n_ejector, ni_flit, n2p, n2l)
  io.po << Router.packFlit(Arbiter.claArb(Seq(n2p, l2p)))
  io.no << Router.packFlit(Arbiter.claArb(Seq(p2n, l2n)))
  // ocm efficiency 84.5%
  val p2l_q = p2l.queue(16)
  val n2l_q = n2l.queue(16)
  io.lo << Router.packFlit(Arbiter.claArb(Seq(p2l_q, n2l_q)))

  // ocm efficiency 80.0%
  //val p2l_q = p2l.queue(8)
  //val n2l_q = n2l.queue(8)
  //io.lo << Router.packFlit(Arbiter.claArb(Seq(p2l_q, n2l_q)))

  // ocm efficiency 70.7%
  // io.lo << Router.packFlit(Arbiter.claArb(Seq(p2l, n2l))).queue(16)
}