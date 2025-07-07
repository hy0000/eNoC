package axi.sim

import spinal.core._
import spinal.core.sim._
import spinal.lib._
import spinal.lib.bus.amba4.axi._
import spinal.lib.bus.amba4.axi.sim.SparseMemory
import spinal.sim.SimThread

import scala.collection.mutable
import scala.util.Random

case class DDRModelConfig(maxOutstanding  : Int,
                          readDelay: Int,
                          writeDelay: Int,
                          bandWidth: Int,
                          interruptProbability: Int = 1,
                          interruptMaxDelay: Int = 100
                         )

case class DDRModel(axi: Axi4, clockDomain: ClockDomain, config: DDRModelConfig){
  val memory = SparseMemory()
  val pendingCmd = new mutable.Queue[AxiJob]
  val writeData, readData = new mutable.Queue[DataBeat]
  val writeResp, readResp = new mutable.Queue[Resp]

  val busWordWidth = axi.config.dataWidth / 8
  val bandWidthRatio = axi.config.dataWidth / config.bandWidth
  val maxBurstSize = log2Up(busWordWidth)
  val dataBufferDepth = config.maxOutstanding * 16 / bandWidthRatio

  val threads = mutable.ArrayBuffer[SimThread]()

  def newAxiJob(ax : Axi4Ax, write: Boolean) : AxiJob = {
    AxiJob(
      address = ax.addr.toLong,
      burstLength = getLen(ax),
      burstSize = getSizeAndCheck(ax),
      burstType = getBurst(ax),
      id = getId(ax),
      write = write
    )
  }

  def getLen(ax : Axi4Ax):Int = {
    if(ax.config.useLen) ax.len.toInt else 0
  }

  def getSize(ax : Axi4Ax):Int = {
    if(ax.config.useSize) ax.size.toInt else maxBurstSize
  }

  def getSizeAndCheck(ax : Axi4Ax):Int = {
    val burstSize = getSize(ax)
    assert(burstSize <= maxBurstSize)
    burstSize
  }

  def getId(ax : Axi4Ax) : Long = {
    if(ax.config.useId) ax.id.toLong else 0L
  }

  def getBurst(ax : Axi4Ax) : Int = {
    if(ax.config.useBurst) ax.burst.toInt else 1
  }

  def getStrb(w : Axi4W) : BigInt = {
    if(w.config.useStrb) w.strb.toBigInt else null
  }

  def setLast(r : Axi4R, last : Boolean) : Unit = {
    if(r.config.useLast){
      r.last #= last
    }
  }

  def handleAr(ar : Stream[Axi4Ar]) : Unit = {
    ar.ready #= false
    while(true) {
      ar.ready #= true
      clockDomain.waitSamplingWhere(ar.valid.toBoolean)
      ar.ready #= false

      pendingCmd += newAxiJob(ar.payload, write = false)
      if(pendingCmd.length >= config.maxOutstanding) {
        clockDomain.waitSamplingWhere(pendingCmd.length < config.maxOutstanding)
      }
    }
  }

  def handleAw(aw : Stream[Axi4Aw]) : Unit = {
    aw.ready #= false
    while(true) {
      aw.ready #= true
      clockDomain.waitSamplingWhere(aw.valid.toBoolean)
      aw.ready #= false

      pendingCmd += newAxiJob(aw.payload, write = true)
      if(pendingCmd.length >= config.maxOutstanding) {
        clockDomain.waitSamplingWhere(pendingCmd.length < config.maxOutstanding)
      }
    }
  }

  def handleW(w: Stream[Axi4W]): Unit = {
    w.ready #= false
    while(true) {
      w.ready #= true
      clockDomain.waitSamplingWhere(w.valid.toBoolean)
      w.ready #= false

      writeData += DataBeat(w.data.toBigInt, w.last.toBoolean)
      if(writeData.length >= dataBufferDepth) {
        clockDomain.waitSamplingWhere(writeData.length < dataBufferDepth)
      }
    }
  }

  def handleR(r: Stream[Axi4R]): Unit = {
    r.valid #= false
    r.resp #= 0
    while (true){
      if(readData.nonEmpty){
        val dataBeat = readData.dequeue()
        r.valid #= true
        r.data #= dataBeat.data
        r.last #= dataBeat.last
        r.id #= readResp.front.id
        clockDomain.waitSamplingWhere(r.ready.toBoolean)
        r.valid #= false
        if(dataBeat.last){
          readResp.dequeue()
        }
      }else{
        clockDomain.waitSampling()
      }
    }
  }

  def handleB(b: Stream[Axi4B]): Unit = {
    b.valid #= false
    b.resp #= 0
    while (true){
      if(writeResp.nonEmpty){
        b.valid #= true
        b.id #= writeResp.front.id
        b.resp #= writeResp.front.resp
        clockDomain.waitSamplingWhere(b.ready.toBoolean)
        b.valid #= false
        writeResp.dequeue()
      }else{
        clockDomain.waitSampling()
      }
    }
  }

  def cmdCtrl(): Unit = {
    var firstCmd = false
    var preWrite = false
    axi.b.valid #= false
    axi.b.resp #= 0
    axi.r.valid #= false
    axi.r.resp #= 0
    while (true){
      if(pendingCmd.nonEmpty){
        val job = pendingCmd.dequeue()
        //firstCmd = preWrite ^ job.write
        preWrite = job.write
        if(job.write){
          if(firstCmd){
            clockDomain.waitSampling(config.writeDelay)
          }
          for(i <- 0 to job.burstLength) {
            if(config.interruptProbability > Random.nextInt(100)) {
              clockDomain.waitSampling(Random.nextInt(config.interruptMaxDelay + 1))
            }
            if(writeData.isEmpty){
              clockDomain.waitSamplingWhere(writeData.nonEmpty)
            }
            memory.writeBigInt(
              job.alignedBurstAddress(i, maxBurstSize),
              writeData.dequeue().data,
              busWordWidth
            )
            clockDomain.waitSampling(bandWidthRatio)
          }
          writeResp += Resp(job.id.toInt, 0)
          if(writeResp.length >= dataBufferDepth){
            clockDomain.waitSamplingWhere(writeResp.length < dataBufferDepth)
          }
        }else{
          if(firstCmd){
            clockDomain.waitSampling(config.readDelay)
          }
          readResp += Resp(job.id.toInt, 0)
          for(i <- 0 to job.burstLength) {
            if(config.interruptProbability > Random.nextInt(100)) {
              clockDomain.waitSampling(Random.nextInt(config.interruptMaxDelay + 1))
            }
            val data = memory.readBigInt(
              job.alignedBurstAddress(i, maxBurstSize),
              busWordWidth
            )
            readData += DataBeat(data, i==job.burstLength)
            clockDomain.waitSampling(bandWidthRatio)
            if(readData.length >= dataBufferDepth){
              clockDomain.waitSamplingWhere(readData.length < dataBufferDepth)
            }
          }
        }
      }else{
        clockDomain.waitSampling()
      }
    }
  }

  def start(): Unit = {
    threads += fork { handleAr(axi.ar) }
    threads += fork { handleAw(axi.aw) }
    threads += fork { handleW(axi.w) }
    threads += fork { handleR(axi.r) }
    threads += fork { handleB(axi.b) }
    threads += fork { cmdCtrl() }
    println(s"DDR start")
  }

  def stop(): Unit = {
    threads.foreach(_.terminate())
    axi.ar.ready #= false
    axi.aw.ready #= false
    axi.w.ready #= false
    axi.r.valid #= false
    axi.b.valid #= false
    threads.clear()
    println(s"DDR stop")
  }
}

case class AxiJob (
                    address     : Long,
                    burstLength : Int,
                    burstSize   : Int,
                    burstType   : Int,
                    id          : Long,
                    write       : Boolean
                  ) {
  val dataTransactionSize : Int  = (1 + burstLength) << burstSize
  val lowerWrapBoundary   : Long = (address / dataTransactionSize) * dataTransactionSize
  val upperWrapBoundary   : Long = lowerWrapBoundary + dataTransactionSize
  def incrAddress(i : Int): Long = ((address >> burstSize) + i) << burstSize
  def wrapAddress(i : Int): Long = {
    val ret = incrAddress(i)
    if(ret >= upperWrapBoundary){
      ret - dataTransactionSize
    }
    else ret
  }
  // check for read/write over 4k boundary
  if(burstType == 1){
    assert(
      assertion = ((burstLength << burstSize) + (address & 4095)) <= 4095,
      message   = s"Read/write request crossing 4k boundary (addr=${address.toHexString}, len=${burstLength.toLong.toHexString}"
    )
  }
  def burstAddress(i : Int):Long = {
    val ret = burstType match {
      case 0 => address        // FIXED
      case 1 => incrAddress(i) // INCR
      case 2 => wrapAddress(i) // WRAP
    }
    ret
  }
  def alignedBurstAddress(i : Int, maxBurstSize : Int):Long = {
    (burstAddress(i) >> maxBurstSize) << maxBurstSize
  }
}