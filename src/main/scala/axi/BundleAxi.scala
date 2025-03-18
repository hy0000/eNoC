package axi

import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._

class BundleAx(p: Axi4Config, m: Int) extends Bundle with IMasterSlave {
  val id    = Bits (p.idWidth * m bits)
  val addr  = Bits (p.addressWidth * m bits)
  val len   = Bits (8 * m bits)
  val size  = Bits (3 * m bits)
  val burst = Bits (2 * m bits)
  val lock  = Bits (m bits)
  val qos   = ifGen(p.useQos)  (Bits (4 * m bits))
  val valid = Bits (m bits)
  val ready = Bits (m bits)

  override def asMaster(): Unit = {
    out(id, addr, len, size, burst, lock, qos, valid)
    in(ready)
  }

  def <<|[AX <: Axi4Ax](ax: Stream[AX], offset: Int): Unit = {
    id(offset*p.idWidth, p.idWidth bits)              := ax.id.asBits
    addr(offset*p.addressWidth, p.addressWidth bits)  := ax.addr.asBits
    len(offset*8, 8 bits)                             := ax.len.asBits
    size(offset*3, 3 bits)                            := ax.size.asBits
    burst(offset*2, 2 bits)                           := ax.burst
    lock(offset, 1 bits)                              := ax.lock
    qos(offset*4, 4 bits)                             := ax.qos
    valid(offset)                                     := ax.valid
    ax.ready                                          := ready(offset)
  }

  def |>>[AX <: Axi4Ax](ax: Stream[AX], offset: Int): Unit = {
    ax.id         := id(offset*p.idWidth, p.idWidth bits).asUInt
    ax.addr       := addr(offset*p.addressWidth, p.addressWidth bits).asUInt
    ax.len        := len(offset*8, 8 bits).asUInt
    ax.size       := size(offset*3, 3 bits).asUInt
    ax.burst      := burst(offset*2, 2 bits)
    ax.lock       := lock(offset, 1 bits)
    ax.qos        := qos(offset*4, 4 bits)
    ax.valid      := valid(offset)
    ready(offset) := ax.ready
  }
}

class BundleW(p: Axi4Config, m: Int) extends Bundle with IMasterSlave {
  val data  = Bits (p.dataWidth * m bits)
  val strb  = Bits (p.bytePerWord * m bits)
  val last  = Bits (m bits)
  val valid = Bits (m bits)
  val ready = Bits (m bits)

  override def asMaster(): Unit = {
    out(data, strb, last, valid)
    in(ready)
  }

  def <<|(w: Stream[Axi4W], offset: Int): Unit = {
    data(offset*p.dataWidth, p.dataWidth bits)     := w.data
    strb(offset*p.bytePerWord, p.bytePerWord bits) := w.strb
    last(offset)                                   := w.last
    valid(offset)                                  := w.valid
    w.ready                                        := ready(offset)
  }

  def |>>(w: Stream[Axi4W], offset: Int): Unit = {
    w.data        := data(offset*p.dataWidth, p.dataWidth bits)
    w.strb        := strb(offset*p.bytePerWord, p.bytePerWord bits)
    w.last        := last(offset)
    w.valid       := valid(offset)
    ready(offset) := w.ready
  }
}

class BundleB(p: Axi4Config, m: Int) extends Bundle with IMasterSlave {
  val id    = Bits (p.idWidth * m bits)
  val resp  = Bits (2 * m bits)
  val valid = Bits (m bits)
  val ready = Bits (m bits)

  override def asMaster(): Unit = {
    out(id, resp, valid)
    in(ready)
  }

  def <<|(b: Stream[Axi4B], offset: Int): Unit = {
    id(offset*p.idWidth, p.idWidth bits)        := b.id.asBits
    resp(offset*2, 2 bits)                        := b.resp
    valid(offset)                                 := b.valid
    b.ready                                       := ready(offset)
  }

  def |>>(b: Stream[Axi4B], offset: Int): Unit = {
    b.id          := id(offset*p.idWidth, p.idWidth bits).asUInt
    b.resp        := resp(offset*2, 2 bits)
    b.valid       := valid(offset)
    ready(offset) := b.ready
  }
}

class BundleR(p: Axi4Config, m: Int) extends Bundle with IMasterSlave {
  val id    = Bits (p.idWidth * m bits)
  val resp  = Bits (2 * m bits)
  val data  = Bits (p.dataWidth * m bits)
  val last  = Bits (m bits)
  val valid = Bits (m bits)
  val ready = Bits (m bits)

  override def asMaster(): Unit = {
    out(id, resp, data, last, valid)
    in(ready)
  }

  def <<|(r: Stream[Axi4R], offset: Int): Unit = {
    id(offset*p.idWidth, p.idWidth bits)          := r.id.asBits
    resp(offset*2, 2 bits)                        := r.resp
    data(offset*p.dataWidth, p.dataWidth bits)    := r.data
    last(offset)                                  := r.last
    valid(offset)                                 := r.valid
    r.ready                                       := ready(offset)
  }

  def |>>(r: Stream[Axi4R], offset: Int): Unit = {
    r.id          := id(offset*p.idWidth, p.idWidth bits).asUInt
    r.resp        := resp(offset*2, 2 bits)
    r.data        := data(offset*p.dataWidth, p.dataWidth bits)
    r.last        := last(offset)
    r.valid       := valid(offset)
    ready(offset) := r.ready
  }
}

case class BundleAxi(p: Axi4Config, m: Int) extends Bundle with IMasterSlave {
  val aw = new BundleAx(p, m)
  val ar = new BundleAx(p, m)
  val w  = new BundleW(p, m)
  val b  = new BundleB(p, m)
  val r  = new BundleR(p, m)

  override def asMaster(): Unit = {
    master(aw, ar, w)
    slave(b, r)
  }

  def <<(axi: Seq[Axi4]): Unit = {
    for(i <- 0 until m){
      ar<<|(axi(i).ar, i)
      aw<<|(axi(i).aw, i)
      w<<|(axi(i).w, i)
      r|>>(axi(i).r, i)
      b|>>(axi(i).b, i)
    }
  }

  def >>(axi: Seq[Axi4]): Unit = {
    for(i <- 0 until m){
      ar|>>(axi(i).ar, i)
      aw|>>(axi(i).aw, i)
      w|>>(axi(i).w, i)
      r<<|(axi(i).r, i)
      b<<|(axi(i).b, i)
    }
  }
}

object  BundleAxiSpecRenamer{
  def apply[T <: Bundle with BundleAxi](that : T): T ={
    def doIt = {
      that.flatten.foreach((bt) => {
        val n0 = bt.getName().split("_")
        val n1 = n0.dropRight(1).mkString("", "_", n0.last)
        bt.setName(n1)
      })
    }
    if(Component.current == that.component)
      that.component.addPrePopTask(() => {doIt})
    else
      doIt
    that
  }
}