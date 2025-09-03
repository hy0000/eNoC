package axi.sim

import axi.GenericMapping
import spinal.core._
import spinal.core.sim._
import spinal.lib._
import spinal.lib.bus.amba4.axi._
import spinal.lib.sim._

import scala.collection.mutable

case class DataBeat(data: BigInt, last: Boolean)
case class Resp(id: Int, resp: Int)

case class BPayload(resp: Int, completeTime: Long = 0)
case class RPayload(resp: Int, data: BigInt, last: Boolean, completeTime: Long = 0)
case class AxiTransaction(id: Int,
                          addr: Long,
                          len: Int,
                          size: Int,
                          data: Seq[BigInt] = Seq.empty,
                          resp: Int = 0,
                          startTime: Long = 0,
                          completeTime: Long = 0) {
  def driveAx(ax: Axi4Ax): Unit = {
    ax.id #= id
    ax.addr #= addr
    ax.len #= len
    ax.size #= size
    ax.lock #= 0
    if(ax.config.useBurst){
      ax.burst #= 1
    }
  }
}

object AxiMasterAgentRead {
  def apply(axi: Axi4, clockDomain: ClockDomain): AxiMasterAgentRead = new AxiMasterAgentRead(axi.ar, axi.r, clockDomain)
  def apply(axi: Axi4ReadOnly, clockDomain: ClockDomain): AxiMasterAgentRead = new AxiMasterAgentRead(axi.ar, axi.r, clockDomain)
}

class AxiMasterAgentRead(ar: Stream[Axi4Ar], r: Stream[Axi4R], clockDomain: ClockDomain) {
  var idIssue = 0
  val idUpBound = 1<<ar.config.idWidth
  val maxSize = log2Up(ar.config.bytePerWord)
  val readCmdQueue = mutable.Queue[AxiTransaction]()
  val readRob = Seq.fill(idUpBound)(mutable.Queue[RPayload]())
  val readTrQueue0, readTrQueue = mutable.Queue[AxiTransaction]()

  var totalReadDelay = 0L
  var totalReadTr = 0
  var arN, rN = 0L
  var returnEn = true

  r.ready #= true

  def readIssueAllow = readTrQueue0.size < idUpBound

  val arDriver = StreamDriver(ar, clockDomain){ ar =>
    if(readCmdQueue.nonEmpty && readIssueAllow){
      val tr = readCmdQueue.head
      tr.driveAx(ar)
      arN += 1
      readCmdQueue.dequeue()
      true
    }else{
      false
    }
  }
  arDriver.transactionDelay = () =>0

  StreamMonitor(ar, clockDomain){ar =>
    val tr = AxiTransaction(
      id   = ar.id.toInt,
      addr = ar.addr.toLong,
      len  = ar.len.toInt,
      size = ar.size.toInt,
      data = Seq.empty,
      startTime = simTime()
    )
    readTrQueue0.enqueue(tr)
  }

  StreamMonitor(r, clockDomain){r =>
    val id = r.id.toInt
    val d = RPayload(r.resp.toInt, r.data.toBigInt, r.last.toBoolean, completeTime = simTime())
    readRob(id).enqueue(d)
  }

  fork {
    while (true){
      if(readTrQueue0.nonEmpty){
        val id = readTrQueue0.head.id
        if(readRob(id).nonEmpty && readRob(id).last.last){
          val completeTime = readRob(id).last.completeTime
          val data = readRob(id).dequeueAll(_ => true).map(_.data)
          val tr = readTrQueue0.head.copy(data = data, completeTime = completeTime)
          totalReadDelay += completeTime - tr.startTime
          totalReadTr += 1
          if(returnEn){
            readTrQueue.enqueue(tr)
          }
          readTrQueue0.dequeue()
          rN += 1
        }else{
          clockDomain.waitSampling()
        }
      }else{
        clockDomain.waitSampling()
      }
    }
  }

  def asyncRead(addr: Long, len: Int): Unit = {
    val tr = AxiTransaction(id = idIssue, addr = addr, len = len, size = maxSize)
    readCmdQueue.enqueue(tr)
    idIssue = (idIssue + 1) % idUpBound
  }

  def waitReadIdle(): Unit = {
    clockDomain.waitSamplingWhere(readCmdQueue.isEmpty)
    clockDomain.waitSamplingWhere(arN==rN)
  }

  def ignoreTrReturn(): Unit = {
    returnEn = false
  }

  def collectReadDelay: Long = {
    val d = if(totalReadTr>0){
      totalReadDelay / totalReadTr
    }else{
      0
    }
    totalReadDelay = 0
    totalReadTr = 0
    d
  }
}

class AxiMasterAgentWrite(aw: Stream[Axi4Aw], w: Stream[Axi4W], b: Stream[Axi4B], clockDomain: ClockDomain) {
  var idIssue = 0
  val idUpBound = 1 << aw.config.idWidth
  val allStrb = (BigInt(1) << aw.config.bytePerWord) - 1
  val maxSize = log2Up(aw.config.bytePerWord)
  val writeCmdQueue = mutable.Queue[AxiTransaction]()
  val writeDataQueue, writeDateQueue0 = mutable.Queue[DataBeat]()
  val writeRob: Array[Option[BPayload]] = Array.fill(idUpBound)(None)
  val writeTrQueue0, writeTrQueue = mutable.Queue[AxiTransaction]()

  var totalWriteDelay = 0L
  var totalWriteTr = 0
  var awN, bN = 0L
  var returnEn = true

  b.ready #= true

  def writeIssueAllow = writeTrQueue0.size < idUpBound

  val awDriver = StreamDriver(aw, clockDomain) { aw =>
    if (writeCmdQueue.nonEmpty && writeIssueAllow) {
      val tr = writeCmdQueue.head
      tr.driveAx(aw)
      awN += 1
      writeCmdQueue.dequeue()
      true
    } else {
      false
    }
  }

  val wDriver = StreamDriver(w, clockDomain) { w =>
    if (writeDataQueue.nonEmpty) {
      val tr = writeDataQueue.dequeue()
      w.data #= tr.data
      w.last #= tr.last
      w.strb #= allStrb
      true
    } else {
      false
    }
  }

  Seq(awDriver, wDriver).foreach { d =>
    d.transactionDelay = () => 0
  }

  StreamMonitor(aw, clockDomain) { aw =>
    val tr = AxiTransaction(
      id = aw.id.toInt,
      addr = aw.addr.toLong,
      len = aw.len.toInt,
      size = aw.size.toInt,
      data = Seq.empty,
      startTime = simTime()
    )
    writeTrQueue0.enqueue(tr)
  }

  StreamMonitor(w, clockDomain) { w =>
    val d = DataBeat(w.data.toBigInt, w.last.toBoolean)
    writeDateQueue0.enqueue(d)
  }

  StreamMonitor(b, clockDomain) { b =>
    val id = b.id.toInt
    writeRob(id) = Some(BPayload(b.resp.toInt, completeTime = simTime()))
  }

  fork {
    while (true){
      if(writeTrQueue0.nonEmpty){
        val awTr = writeTrQueue0.head
        val id = awTr.id
        if(writeRob(id).nonEmpty){
          val data = (0 to awTr.len).map(_ => writeDateQueue0.dequeue().data)
          val tr = awTr.copy(data = data, completeTime = writeRob(id).get.completeTime)
          if(returnEn){
            writeTrQueue.enqueue(tr)
          }
          writeRob(id) = None
          totalWriteDelay += tr.completeTime - tr.startTime
          totalWriteTr += 1
          writeTrQueue0.dequeue()
          bN += 1
        }else{
          clockDomain.waitSampling()
        }
      }else{
        clockDomain.waitSampling()
      }
    }
  }

  def asyncWrite(addr: Long, data: Seq[BigInt]): Unit = {
    val tr = AxiTransaction(id = idIssue, addr = addr, len = data.size-1, size = maxSize, data = data)
    writeCmdQueue.enqueue(tr)
    for(i <- data.indices){
      writeDataQueue.enqueue(DataBeat(data(i), i==data.size-1))
    }
    idIssue = (idIssue + 1) % idUpBound
  }

  def waitWriteIdle(): Unit = {
    clockDomain.waitSamplingWhere(writeCmdQueue.isEmpty)
    clockDomain.waitSamplingWhere(awN==bN)
  }

  def ignoreTrReturn(): Unit = {
    returnEn = false
  }

  def collectWriteDelay: Long = {
    val d = if(totalWriteTr>0){
      totalWriteDelay / totalWriteTr
    }else{
      0
    }
    totalWriteDelay = 0
    totalWriteTr = 0
    d
  }
}

object AxiMasterAgent {
  def apply(axi: Axi4, clockDomain: ClockDomain) = new AxiMasterAgent(axi.ar, axi.r, axi.aw, axi.w, axi.b, clockDomain)

  def assertTrEqual(a: AxiTransaction, b: AxiTransaction): Unit = {
    assert(a.id  ==b.id  )
    assert(a.addr==b.addr)
    assert(a.len ==b.len )
    assert(a.size==b.size)
    assert(a.data==b.data)
    assert(a.resp==b.resp)
  }
}

class AxiMasterAgent(ar: Stream[Axi4Ar],
                     r: Stream[Axi4R],
                     aw: Stream[Axi4Aw],
                     w: Stream[Axi4W],
                     b: Stream[Axi4B],
                     clockDomain: ClockDomain) {
  val config = ar.config
  val axiMasterAgentRead = new AxiMasterAgentRead(ar, r, clockDomain)
  val axiMasterAgentWrite = new AxiMasterAgentWrite(aw, w, b, clockDomain)

  def asyncRead(addr: Long, len: Int): Unit = {
    axiMasterAgentRead.asyncRead(addr, len)
  }

  def asyncWrite(addr: Long, data: Seq[BigInt]): Unit = {
    axiMasterAgentWrite.asyncWrite(addr, data)
  }

  def waitWriteIdle(): Unit = {
    axiMasterAgentWrite.waitWriteIdle()
  }

  def waitReadIdle(): Unit = {
    axiMasterAgentRead.waitReadIdle()
  }

  def waitIdle(): Unit = {
    waitReadIdle()
    waitWriteIdle()
  }

  def ignoreTrReturn(): Unit = {
    axiMasterAgentRead.ignoreTrReturn()
    axiMasterAgentWrite.ignoreTrReturn()
  }

  def collectReadDelay: Long = {
    axiMasterAgentRead.collectReadDelay
  }

  def collectWriteDelay: Long = {
    axiMasterAgentWrite.collectWriteDelay
  }

  def rawTest(addr: Long, totalSize: BigInt, sizePerTran: BigInt): Unit = {
    rawTest(addr, totalSize.toInt, sizePerTran.toInt)
  }

  // read after write test
  def rawTest(addr: Long, totalSize: Int, sizePerTran: Int): Unit = {
    val len = sizePerTran / config.bytePerWord - 1

    for(offset <- 0 until totalSize by sizePerTran){
      val data = (0 to len).map(i => BigInt(i*config.bytePerWord + offset))
      asyncWrite(addr+offset, data)
    }
    waitWriteIdle()

    for(offset <- 0 until totalSize by sizePerTran){
      asyncRead(addr+offset, len)
    }
    waitReadIdle()

    for(_ <- 0 until totalSize by sizePerTran){
      val wTr = axiMasterAgentWrite.writeTrQueue.dequeue()
      val rTr = axiMasterAgentRead.readTrQueue.dequeue()
      AxiMasterAgent.assertTrEqual(rTr, wTr)
    }
  }

  def oneToManyTest(mappings: Seq[GenericMapping], size: BigInt, sizePerTran: BigInt): Unit = {
    oneToManyTest(mappings, size.toInt, sizePerTran.toInt)
  }

  def oneToManyTest(mappings: Seq[GenericMapping], size: Int, sizePerTran: Int): Unit = {
    val len = sizePerTran / config.bytePerWord - 1

    for(offset <- 0 until size by sizePerTran){
      for(m <- mappings){
        val addr = m.base + offset
        val data = (0 to len).map(i => i*config.bytePerWord + BigInt(addr))
        asyncWrite(addr, data)
      }
    }
    waitWriteIdle()

    for(offset <- 0 until size by sizePerTran){
      for(m <- mappings){
        val addr = m.base + offset
        asyncRead(addr, len)
      }
    }
    waitReadIdle()

    for(_ <- 0 until size by sizePerTran){
      for(_ <- mappings){
        val wTr = axiMasterAgentWrite.writeTrQueue.dequeue()
        val rTr = axiMasterAgentRead.readTrQueue.dequeue()
        AxiMasterAgent.assertTrEqual(rTr, wTr)
      }
    }
  }
}