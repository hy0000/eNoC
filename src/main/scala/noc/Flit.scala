package noc

import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi.Axi4Config

object Flit {
  //implicit def FlitPimped(that: Stream[Flit]) : FlitPimped = new FlitPimped(that)

  def nodeId() = UInt(4 bits)

  def loadField() = UInt(8 bits)

  def interCoor() = Bits(6 bits) // r1[5:4] r0[3:0]

  //def raw(bodyWidth: Int) = Bits(Flit(bodyWidth).getPackedWidth bits)

  def pipe[T<:Data](s: Stream[T], n: Int): Stream[T] = {
    val p = Seq.fill(n)(cloneOf(s))
    for(i <- 1 until n){
      p(i) << p(i-1).pipelined(StreamPipe.FULL)
    }
    p.head << s.pipelined(StreamPipe.FULL)
    p.last
  }
}

case class IntraCoor() extends Bundle {
  val die = Bits(15 bits)
  val rid = Flit.interCoor()
}

case class FlitHead() extends PackedBundle {
  val hop = Flit.nodeId()
  val dest = IntraCoor()
  val src  = IntraCoor()
  val rid = Flit.interCoor()
  val load = Flit.loadField()
  val pkg = Bits(3 bits)

  def arrived: Bool = hop===0
}

trait FairArb {
  def getLoad: UInt
  def getLast: Bool
  def setLoad(that: UInt): Unit
}

case class Flit(bodyWidth: Int) extends PackedBundle with FairArb {
  val head = FlitHead()
  val body = Bits(bodyWidth bits)
  val last = Bool()

  override def getLoad: UInt = head.load

  override def getLast: Bool = last

  override def setLoad(that: UInt): Unit = head.load := that
}

case class CStream[T <: Data](flitType: HardType[T], vc: Int) extends Bundle with IMasterSlave {
  val valid = Bits(vc bits)
  val flit = flitType()
  val grant = Bits(vc bits)

  override def asMaster(): Unit = {
    out(valid, flit)
    in(grant)
  }

  def translateWith[T2 <: Data](that: T2): CStream[T2] = {
    val next = new CStream(that, vc).setCompositeName(this, "translated", weak = true)
    next.valid := valid
    grant := next.grant
    next.flit := that
    next
  }

  def toStreams(vcFifoDepth: Int): Seq[Stream[T]] = {
    val s = Seq.fill(vc)(Stream(flitType()))
    for(i <- 0 until vc){
      val u_vc_fifo = StreamFifo(flitType(), vcFifoDepth, 1)
      u_vc_fifo.io.push.valid := valid(i)
      u_vc_fifo.io.push.payload := flit
      s(i) << u_vc_fifo.io.pop
      grant(i) := s(i).fire
    }
    s
  }

  def >>(that: CStream[T]): Unit = {
    that<<this
  }

  def <<(that: CStream[T]): Unit = {
    arbitrationFrom(that)
    flit := that.flit
  }

  def arbitrationFrom(that: CStream[T]): Unit = {
    valid := that.valid
    that.grant := grant
  }

  def getPackedWidth: Int = flit.getBitsWidth + vc

  def s2mPipe(n: Int): CStream[T] = {
    val s = Seq.fill(n)(cloneOf(this))
    s.fold(this){(a, b) =>
      b.valid := RegNext(a.valid) init 0
      b.flit := RegNext(a.flit)
      a.grant := RegNext(b.grant) init 0
      b
    }
  }

  def setBlocked(): Unit = {
    grant.clearAll()
  }

  def setIdle(): Unit = {
    valid.clearAll()
    flit.assignDontCare()
  }
}

object CStream {
  def apply[T <: Data](s: Iterable[Stream[T]], vcFifoDepth: Int): CStream[T] = {
    val cs = CStream(s.head.payload, s.size)
    val u_vc_mst = new CStreamMst(vcFifoDepth, s.size)
    for((si, i) <- s.zipWithIndex){
      u_vc_mst.io.valid(i) := si.valid
      si.ready := u_vc_mst.io.ready(i)
    }
    cs.valid := u_vc_mst.io.cs.valid
    u_vc_mst.io.cs.grant := cs.grant
    cs.flit := MuxOH(cs.valid, s.map(_.payload).toSeq)
    cs
  }
}
/*
class FlitPimped(pimped: Stream[Flit]) {
  def first: Bool = signalCache(pimped, "first")(RegNextWhen(pimped.head.last, pimped.fire, True).setCompositeName(pimped, "first", weak = true))
  def isFirst: Bool = pimped.valid && first
  def routeUpdate(): Stream[Flit] = {
    val hop = pimped.head.hop - 1
    pimped.translateWith{
      val ret = cloneOf(pimped.payload)
      ret.head.hop := hop
      ret.assignUnassignedByName(pimped.payload)
      ret
    }
  }
}*/

class CStreamMst(vcFifoDepth: Int, vc: Int) extends Component {
  val io = new Bundle {
    val valid = in Bits(vc bits)
    val ready = out Bits(vc bits)
    val cs = master(CStream(NoData(), vc))
  }
  val credit_cnt = Seq.fill(vc)(CounterUpDown(vcFifoDepth))
  val vc_avail = Bits(vc bits)
  for(i <- 0 until vc){
    when(io.cs.valid(i)){
      credit_cnt(i).increment()
    }
    when(io.cs.grant(i)){
      credit_cnt(i).decrement()
    }
    vc_avail(i) := !credit_cnt(i).willOverflowIfInc | io.cs.grant(i)
  }

  val rr_priority = Reg(Bits(vc bits)) init 1
  rr_priority := rr_priority.rotateLeft(1)
  val mask_valid = vc_avail & io.valid
  val vc_valid = OHMasking.roundRobin(mask_valid, rr_priority)
  io.cs.valid := vc_valid
  io.ready := vc_valid
}