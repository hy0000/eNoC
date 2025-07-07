package noc

import axi.Axi4Interleave
import demo.SingleDie._
import noc.Adapter._
import noc.Router._
import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._
/*
class VpeAdapter(encodings: Seq[Encoding]) extends Component {
  val io = new Bundle {
    val i = slave(Axi4(axiConfigVpe))
    val d = slave(Axi4(axiConfigVpe))
    val po, no = Seq.fill(4)(master(chA()))
    val pi, ni = Seq.fill(4)(slave(chA()))
    val id = in(UInt(2 bits))
    val coor = in(IntraCoor())
  }
  Axi4SpecRenamer(io.i)
  Axi4SpecRenamer(io.d)

  val nPipe = 4

  val ni_pipe = io.ni.tail.map(Flit.pipe(_, nPipe))
  val pi_pipe = io.pi.take(3).map(Flit.pipe(_, nPipe))

  io.no.head.setIdle()
  io.no.tail.zip(pi_pipe).foreach(z => z._1 << z._2)
  io.po.take(3).zip(ni_pipe).foreach(z => z._1 << z._2)

  val u_ar_pack_i, u_ar_pack_d = ArPack256(encodings)
  val u_aww_pack_i, u_aww_pack_d = AwwPack256(encodings)
  u_ar_pack_i.io.coor := io.coor
  u_ar_pack_d.io.coor := io.coor
  u_aww_pack_i.io.coor := io.coor
  u_aww_pack_d.io.coor := io.coor
  val u_unpack = UnpackAlpha()
  u_unpack.io.m.ar.setBlocked()
  u_unpack.io.m.aw.setBlocked()
  u_unpack.io.m.w.setBlocked()

  u_ar_pack_i.io.ar << io.i.ar
  u_ar_pack_i.io.ar.id.removeDataAssignments()
  u_ar_pack_i.io.ar.id := U"1" @@ io.id @@ io.i.ar.id
  u_ar_pack_d.io.ar << io.d.ar
  u_ar_pack_d.io.ar.id.removeDataAssignments()
  u_ar_pack_d.io.ar.id := U"0" @@ io.id @@ io.d.ar.id
  u_aww_pack_i.io.aw << io.i.aw
  u_aww_pack_i.io.aw.id.removeDataAssignments()
  u_aww_pack_i.io.aw.id := U"1" @@ io.id @@ io.i.aw.id
  u_aww_pack_i.io.w << io.i.w
  u_aww_pack_d.io.aw << io.d.aw
  u_aww_pack_d.io.aw.id.removeDataAssignments()
  u_aww_pack_d.io.aw.id := U"0" @@ io.id @@ io.d.aw.id
  u_aww_pack_d.io.w << io.d.w
  val liSeq = Seq(
    u_ar_pack_i.io.li,
    u_ar_pack_d.io.li,
    u_aww_pack_i.io.li,
    u_aww_pack_d.io.li,
  )
  io.po.last << StreamArbiterFactory().fragmentLock.on(liSeq)
  u_unpack.io.lo << io.pi.last

  val idBit = axiConfigVpe.idWidth
  val b_de = StreamDemux(u_unpack.io.s.b, u_unpack.io.s.b.id(idBit).asUInt, 2)
  b_de(0) >> io.i.b
  b_de(1) >> io.d.b
  io.i.b.id.removeDataAssignments()
  io.d.b.id.removeDataAssignments()
  io.i.b.id := b_de(0).id.resized
  io.d.b.id := b_de(1).id.resized

  val r_de = StreamDemux(u_unpack.io.s.r, u_unpack.io.s.r.id(idBit).asUInt, 2)
  r_de(0) >> io.i.r
  r_de(1) >> io.d.r
  io.i.r.id.removeDataAssignments()
  io.d.r.id.removeDataAssignments()
  io.i.r.id := r_de(0).id.resized
  io.d.r.id := r_de(1).id.resized
}

class OcmNode extends Component {
  val io = new Bundle {
    val m = master(Axi4(axiConfig256M))
    val po, no = Seq.fill(4)(master(chA()))
    val pi, ni = Seq.fill(4)(slave(chA()))
    val coor = in(IntraCoor())
  }
  Axi4SpecRenamer(io.m)

  val nPipe = 4
  val ni_pipe = io.ni.tail.map(Flit.pipe(_, nPipe))
  val pi_pipe = io.pi.take(3).map(Flit.pipe(_, nPipe))

  io.no.tail.zip(pi_pipe).foreach(z => z._1 << z._2)
  io.po.take(3).zip(ni_pipe).foreach(z => z._1 << z._2)

  val u_adapter = new AdapterSlv
  u_adapter.io.m >> io.m
  u_adapter.io.coor := io.coor
  io.pi.last >> u_adapter.io.lo
  io.po.last << u_adapter.io.li
}

class OcmBlock extends Component {
  val io = new Bundle {
    val m = Seq.fill(4)(master(Axi4(axiConfig256M)))
    val lo = Seq.fill(4)(master(chA()))
    val li = Seq.fill(4)(slave(chA()))
    val coor = in(IntraCoor())
  }
  io.m.foreach(Axi4SpecRenamer(_))

  val u_node = Seq.fill(4)(new OcmNode)
  for(ch <- 0 until 4){
    u_node.head.io.ni(ch).setIdle()
    u_node.head.io.no(ch).setBlocked()
    u_node(ch).io.coor := io.coor
    for(j <- 1 until 4){
      u_node(j).io.ni(ch) << u_node(j-1).io.po(ch)
      u_node(j).io.no(ch) >> u_node(j-1).io.pi(ch)
    }
    u_node.last.io.pi(ch) << io.lo(ch)
    u_node.last.io.po(ch) >> io.li(ch)
  }
}

class DdrNode(ridRange: Range) extends Component {
  val io = new Bundle {
    val m = master(Axi4(axiConfig256M))
    val po, no = Seq.fill(4)(master(chA()))
    val pi, ni = Seq.fill(4)(slave(chA()))
    val coor = in(IntraCoor())
    val root_rid = in(Flit.interCoor())
  }
  Axi4SpecRenamer(io.m)

  val nPipe = 8
  val ni_pipe = io.ni.tail.map(Flit.pipe(_, nPipe))
  val pi_pipe = io.pi.take(3).map(Flit.pipe(_, nPipe))

  io.no.tail.zip(pi_pipe).foreach(z => z._1 << z._2)
  io.po.take(3).zip(ni_pipe).foreach(z => z._1 << z._2)

  val u_adapter = new AdapterSlv
  u_adapter.io.m >> io.m
  u_adapter.io.coor := io.coor
}

class MstNode(ridRange: Range, encodings: Seq[Encoding]) extends Component {
  val io = new Bundle {
    val s = slave(Axi4(axiConfig256S))
    val po, no = Seq.fill(4)(master(ch256()))
    val pi, ni = Seq.fill(4)(slave(ch256()))
    val coor = in(IntraCoor())
    val root_rid = in(Flit.interCoor())
  }
  Axi4SpecRenamer(io.s)

  val u_demux = new Axi4Interleave(axiConfig256S, vpeInterLeaveMapping)
  u_demux.io.input << io.s

  val u_adapter = Seq.fill(4)(AdapterMst(encodings))
  for(i <- 0 until 4){
    u_adapter(i).io.coor := io.coor
    u_adapter(i).io.s << u_demux.io.outputs(i)
  }


  val u_router = new Router256(ridRange)
  u_router.io.local_rid := io.coor.rid
  u_router.io.root_rid := io.root_rid
}
 */