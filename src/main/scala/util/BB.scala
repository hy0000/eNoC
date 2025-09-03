package util

import spinal.core._
import spinal.lib._

object BB {
  implicit def toAvrStream[T<:Data](s: Stream[T]) = new AvrStreamPrimed(s)
}

abstract class AvrBase(DW: Int) extends BlackBox {
  addGeneric("DW", DW)
  val io = new Bundle {
    val m_data = in Bits(DW bits)
    val m_valid = in Bool()
    val m_ready = out Bool()
    val s_data = out Bits(DW bits)
    val s_valid = out Bool()
    val s_ready = in Bool()
    val clk, rst_n = in Bool()
  }
  noIoPrefix()
  mapCurrentClockDomain(io.clk, io.rst_n, resetActiveLevel = LOW)

  def <<[T<:Data](that: Stream[T]): Unit = {
    io.m_data := that.payload.asBits
    io.m_valid := that.valid
    that.ready := io.m_ready
  }

  def >>[T<:Data](that: Stream[T]): Unit = {
    that.payload.assignFromBits(io.s_data)
    that.valid := io.s_valid
    io.s_ready := that.ready
  }
}

class AvrBrs(DW: Int) extends AvrBase(DW){
  setBlackBoxName("avr_brs")
}

class AvrFrs(DW: Int) extends AvrBase(DW){
  setBlackBoxName("avr_frs")
}

class AvrRs(DW: Int) extends AvrBase(DW){
  setBlackBoxName("avr_frs")
}

class AvrStreamPrimed[T <: Data](s: Stream[T]){
  def m2sAvr(): Stream[T] = {
    //val ret = cloneOf(s)
    //val u_avr_frs = new AvrFrs(s.payload.getBitsWidth)
    //u_avr_frs << s
    //u_avr_frs >> ret
    //ret
    s.stage()
  }

  def s2mAvr(): Stream[T] = {
    s.s2mPipe()
  }

  def avrPipe(n: Int): Stream[T] = {
    s.stage() // TODO: replace by avr_rs_cas
  }
}

class RegFifo(WIDTH: Int, DEPTH: Int) extends BlackBox {
  addGeneric("WIDTH", WIDTH)
  addGeneric("DEPTH", DEPTH)
  addGeneric("FIFO_AW", log2Up(DEPTH))
  val io = new Bundle {
    val rdata = out Bits(WIDTH bits)
    val rvalid = out Bool()
    val rready = in Bool()
    val wdata = in Bits(WIDTH bits)
    val wvalid = in Bool()
    val wready = out Bool()
    val almost_full = out Bool()
    val clk, rst_n = in Bool()
  }
  noIoPrefix()
  mapCurrentClockDomain(io.clk, io.rst_n, resetActiveLevel = LOW)
}

object AdbFifo {
  def apply[T <: Data](dataType: HardType[T], depth: Int, pushClk: ClockDomain, popClk: ClockDomain): StreamFifoCC[T] = {
    StreamFifoCC(dataType, depth, pushClock = pushClk, popClock = popClk)
  }
}