package noc2

import spinal.core._
import spinal.lib._
import noc._

case class AxBody() extends Bundle {
  val strb = Bits(32 bits)
  val id   = UInt(12 bits)
  val lock = Bits(1 bits)
  val size = UInt(3 bits)
  val addr = UInt(32 bits)
  val len  = UInt(8 bits)
  val resp = Bits(2 bits)
}

case class Flit256() extends PackedBundle {
  val head = FlitHead()
  val ax = AxBody().packFrom(64)
}

case class Router256Area(ridRange: Range) extends Area {
  val po, no, lo = Stream(Fragment(Bits(256 bits)))
  val pi, ni, li = Stream(Fragment(Bits(256 bits)))
  val local_rid, root_rid = Flit.interCoor()

  def getHeadFlit(s: Stream[Fragment[Bits]]): (Flit256, Bool) = {
    val flit = Flit256()
    flit.unpack(s.payload)
    val first= s.isFirst
    val flit_buffered = RegNextWhen(flit, s.isFirst)
    val flit_mux = Mux(first, flit, flit_buffered)
    flit_mux.head.last.removeDataAssignments()
    flit_mux.head.last := s.last
    (flit_mux, first)
  }

  val (li_head_flit, li_first) = getHeadFlit(li)

  val u_demux = LocalDeMux(ridRange)
  u_demux.io.li << li.translateWith(li_head_flit.head)
  u_demux.io.local_rid := local_rid
  u_demux.io.root_rid := root_rid

  val l2p, l2n = cloneOf(li)
  val l2p_head_flit, l2n_head_flit = Flit256()

  l2p.arbitrationFrom(u_demux.io.po)
  l2p_head_flit.head := u_demux.io.po.payload
  l2p_head_flit.ax := li_head_flit.ax
  l2p.fragment := li_first.mux(l2p_head_flit.packed.resize(256), li.fragment)
  l2p.last := l2p_head_flit.head.last
  l2n.arbitrationFrom(u_demux.io.no)
  l2n_head_flit.head := u_demux.io.no.payload
  l2n_head_flit.ax := li_head_flit.ax
  l2n.fragment := li_first.mux(l2n_head_flit.packed.resize(256), li.fragment)
  l2n.last := l2p_head_flit.head.last

  val p2n, p2l = cloneOf(pi)
  val n2p, n2l = cloneOf(ni)
  val u_p_ejector, u_n_ejector = Ejector()

  def ejectorConnect(ejector: Ejector, fi: Stream[Fragment[Bits]], fo: Stream[Fragment[Bits]], lo: Stream[Fragment[Bits]]): Unit = {
    val (fi_head_flit, fi_first) = getHeadFlit(fi)
    val fo_head_flit, lo_head_flit = Flit256()
    ejector.io.fi << fi.translateWith(fi_head_flit.head)
    fo.arbitrationFrom(ejector.io.fo)
    fo_head_flit.head := ejector.io.fo.payload
    fo_head_flit.ax := fi_head_flit.ax
    fo.fragment := fi_first.mux(fo_head_flit.packed.resize(256), fi.fragment)
    fo.last := fo_head_flit.head.last
    lo.arbitrationFrom(ejector.io.lo)
    lo_head_flit.head := ejector.io.lo.payload
    lo_head_flit.ax := fi_head_flit.ax
    lo.fragment := fi_first.mux(lo_head_flit.packed.resize(256), fi.fragment)
    lo.last := fi_head_flit.head.last
  }

  def claArbConnect(inputs: Seq[Stream[Fragment[Bits]]]): Stream[Fragment[Bits]] = {
    val ret = cloneOf(inputs.head)
    val ret_head = Flit256()
    val fiz = inputs.map(getHeadFlit)
    val u_arb = new ClaArb(inputs.size, FlitHead().load.getWidth)
    for(i <- inputs.indices){
      u_arb.io.inputs.valid(i) := inputs(i).valid
      u_arb.io.inputs.load(i) := fiz(i)._1.head.load
      u_arb.io.inputs.last(i) := fiz(i)._1.head.last
      inputs(i).ready := u_arb.io.inputs.ready(i)
    }

    val mux_payload = MuxOH(u_arb.io.chosen_oh, inputs.map(_.fragment))
    val mux_head = MuxOH(u_arb.io.chosen_oh, fiz.map(_._1))
    val first = MuxOH(u_arb.io.chosen_oh, fiz.map(_._2))
    ret_head.head.load := u_arb.io.output.load
    ret_head.assignUnassignedByName(mux_head)

    ret.valid := u_arb.io.output.valid
    ret.fragment := first.mux(ret_head.packed.resize(256), mux_payload)
    ret.last := u_arb.io.output.last
    u_arb.io.output.ready := ret.ready
    ret
  }

  ejectorConnect(u_p_ejector, pi, p2n, p2l)
  ejectorConnect(u_n_ejector, ni, n2p, n2l)
  po << claArbConnect(Seq(n2p, l2p))
  no << claArbConnect(Seq(p2n, l2n))
  lo << claArbConnect(Seq(p2l, n2l))
}

case class RouterCore256(ridRange: Range) extends Component {
  val localFifoDepth = 4

  val io = new Bundle {
    val po, no, lo = Seq.fill(4)(master(Stream(Fragment(Bits(256 bits)))))
    val pi, ni, li = Seq.fill(4)(slave(Stream(Fragment(Bits(256 bits)))))
    val local_rid, root_rid = in(Flit.interCoor())
  }

  val a = Seq.fill(4)(Router256Area(ridRange))
  for(i <- 0 until 4){
    a(i).po >> io.po(i)
    a(i).no >> io.no(i)
    a(i).lo >> io.lo(i)
    a(i).pi << io.pi(i)
    a(i).ni << io.ni(i)
    a(i).li << io.li(i)
    a(i).local_rid := io.local_rid
    a(i).root_rid := io.root_rid
  }
}
