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
    fo.last := fi.last
    lo.arbitrationFrom(ejector.io.lo)
    lo.head := ejector.io.lo.payload
    lo.body := fi.body
    lo.last := fi.last
  }
}

class LocalEjector(val ridRange: Range) extends Component {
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
