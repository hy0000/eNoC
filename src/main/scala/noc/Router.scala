package noc

import spinal.core._
import spinal.lib._

class Ejector extends Component {
  val io = new Bundle {
    val fi = slave(Stream(new FlitHead))
    val fo, lo = master(Stream(new FlitHead))
  }
  val arrived = io.fi.arrived
  val keep = !arrived
  val de = StreamDemuxOh(io.fi, Seq(keep, arrived))
  io.fo << de(0).setPartialName("f_keep")
  io.fo.hop.removeDataAssignments()
  io.fo.hop := de(0).hop - 1
  io.lo << de(1).setPartialName("f_arrive")
}

object Ejector {
  def apply(): Ejector = new Ejector

  def connect(ejector: Ejector, fi: Stream[Flit], fo: Stream[Flit], lo: Stream[Flit]): Unit = {
    ejector.io.fi << fi.translateWith(fi.head)
    fo.arbitrationFrom(ejector.io.fo)
    fo.head := ejector.io.fo.payload
    fo.body := fi.body
    lo.arbitrationFrom(ejector.io.lo)
    lo.head := ejector.io.lo.payload
    lo.body := fi.body
  }
}

case class LocalDeMux(ridRange: Range) extends Component {
  val io = new Bundle {
    val li = slave(Stream(new FlitHead))
    val local_rid, root_rid = in(Flit.interCoor())
    val po, no = master(Stream(new FlitHead))
  }

  val prefixShift = ridRange.high+1
  val li_rid_prefix = io.li.rid >> prefixShift
  val local_rid_prefix = io.local_rid >> prefixShift
  val prefix_match = if(prefixShift<io.local_rid.getWidth){
    li_rid_prefix===local_rid_prefix
  }else{
    True
  }

  val li_rid_seg = io.li.rid(ridRange).asUInt
  val coor_rid_seg = io.local_rid(ridRange).asUInt
  val root_rid_seg = io.root_rid(ridRange).asUInt

  val dest_rid = Mux(prefix_match, li_rid_seg, root_rid_seg)
  val to_p = dest_rid > coor_rid_seg
  val to_n = dest_rid < coor_rid_seg

  val de = StreamDemuxOh(io.li, Seq(to_p, to_n))
  io.po << de(0)
  io.no << de(1)
  io.po.hop.removeDataAssignments()
  io.no.hop.removeDataAssignments()
  io.po.hop := (dest_rid - coor_rid_seg - 1).resized
  io.no.hop := (coor_rid_seg - dest_rid - 1).resized
}

case class RouterCoreArea(width: Int, ridRange: Range) extends Area {
  val po, no, lo = Stream(Flit(width))
  val pi, ni, li = Stream(Flit(width))
  val local_rid, root_rid = Flit.interCoor()

  val u_demux = LocalDeMux(ridRange)
  u_demux.io.li << li.translateWith(li.head)
  u_demux.io.local_rid := local_rid
  u_demux.io.root_rid := root_rid

  val l2p, l2n = cloneOf(li)
  l2p.arbitrationFrom(u_demux.io.po)
  l2p.head := u_demux.io.po.payload
  l2p.body := li.body
  l2n.arbitrationFrom(u_demux.io.no)
  l2n.head := u_demux.io.no.payload
  l2n.body := li.body

  val p2n, p2l = cloneOf(pi)
  val n2p, n2l = cloneOf(ni)
  val u_p_ejector, u_n_ejector = Ejector()

  Ejector.connect(u_p_ejector, pi, p2n, p2l)
  Ejector.connect(u_n_ejector, ni, n2p, n2l)
  po << Arbiter.claArb(Seq(n2p, l2p))
  no << Arbiter.claArb(Seq(p2n, l2n))
  lo << Arbiter.claArb(Seq(p2l, n2l))
}

case class RouterNarrowArea(width: Int, ridRange: Range, vc: Int, vcFifoDepth: Int, localFifoDepth: Int) extends Area {
  val po, no, lo = master(CStream(Flit(width), vc))
  val pi, ni, li = slave(CStream(Flit(width), vc))
  val local_rid, root_rid = Flit.interCoor()

  val pi_vc = pi.toStreams(vcFifoDepth)
  val ni_vc = ni.toStreams(vcFifoDepth)
  val li_vc = li.toStreams(localFifoDepth)

  val l2p, l2n = li_vc.map(cloneOf(_))
  for(i <- li_vc.indices){
    val u_demux = LocalDeMux(ridRange)
    u_demux.io.li << li_vc(i).translateWith(li_vc(i).head)
    u_demux.io.local_rid := local_rid
    u_demux.io.root_rid := root_rid
    l2p(i).arbitrationFrom(u_demux.io.po)
    l2p(i).head := u_demux.io.po.payload
    l2p(i).body := li_vc(i).body
    l2n(i).arbitrationFrom(u_demux.io.no)
    l2n(i).head := u_demux.io.no.payload
    l2n(i).body := li_vc(i).body
  }

  val p2n, p2l, po_vc = pi_vc.map(cloneOf(_))
  val n2p, n2l, no_vc = ni_vc.map(cloneOf(_))
  val u_p_ejector, u_n_ejector = Seq.fill(vc)(Ejector())

  for(i <- 0 until vc){
    Ejector.connect(u_p_ejector(i), pi_vc(i), p2n(i), p2l(i))
    Ejector.connect(u_n_ejector(i), ni_vc(i), n2p(i), n2l(i))
    po_vc(i) << Arbiter.claArb(Seq(n2p(i), l2p(i)))
    no_vc(i) << Arbiter.claArb(Seq(p2n(i), l2n(i)))
  }

  po << Arbiter.maxLoadArbVc(po_vc, vcFifoDepth)
  no << Arbiter.maxLoadArbVc(po_vc, vcFifoDepth)

  val p2lq = p2l.map(_.queue(localFifoDepth, 1))
  val n2lq = n2l.map(_.queue(localFifoDepth, 1))
  val lo_vc = p2lq.zip(n2lq).map(z => Arbiter.claArb(Seq(z._1, z._2)))
  lo << Arbiter.maxLoadArbVc(lo_vc, localFifoDepth)
}

case class RouterCore(wideWidth: Int,
                      narrowWidth: Int,
                      ridRange: Range,
                      vc: Int,
                      vcFifoDepth: Int) extends Component {
  val localFifoDepth = 4

  val io = new Bundle {
    val w = new Bundle {
      val po, no, lo = master(Stream(Flit(wideWidth)))
      val pi, ni, li = slave(Stream(Flit(wideWidth)))
    }
    val n = new Bundle {
      val po, no, lo = master(CStream(Flit(narrowWidth), vc))
      val pi, ni, li = slave(CStream(Flit(narrowWidth), vc))
    }
    val local_rid, root_rid = in(Flit.interCoor())
  }

  val w = RouterCoreArea(wideWidth, ridRange)
  w.po >> io.w.po
  w.no >> io.w.no
  w.lo >> io.w.lo
  w.pi << io.w.pi
  w.ni << io.w.ni
  w.li << io.w.li
  w.local_rid := io.local_rid
  w.root_rid := io.root_rid

  val pi_vc = io.n.pi.toStreams(vcFifoDepth)
  val ni_vc = io.n.ni.toStreams(vcFifoDepth)
  val li_vc = io.n.li.toStreams(localFifoDepth)

  val n_vc = Seq.fill(2)(RouterCoreArea(narrowWidth, ridRange))
  for(i <- 0 until vc){
    n_vc(i).pi << pi_vc(i)
    n_vc(i).ni << ni_vc(i)
    n_vc(i).li << li_vc(i)
    n_vc(i).local_rid := io.local_rid
    n_vc(i).root_rid := io.root_rid
  }

  io.n.po << Arbiter.maxLoadArbVc(n_vc.map(_.po), vcFifoDepth)
  io.n.no << Arbiter.maxLoadArbVc(n_vc.map(_.no), vcFifoDepth)
  io.n.lo << Arbiter.maxLoadArbVc(n_vc.map(_.lo), localFifoDepth)
}