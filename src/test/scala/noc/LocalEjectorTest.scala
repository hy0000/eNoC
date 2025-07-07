package noc

import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import spinal.lib.sim._

import scala.collection.mutable

class LocalEjectorTest extends AnyFunSuite{
  val compiledR0 = Config.sim.compile(new LocalEjector(3 downto 0))
  val compiledR1 = Config.sim.compile(new LocalEjector(6 downto 4))

  test("R0 to p test"){
    compiledR0.doSim(902488799){dut =>
      val env = LocalEjectorEnv(dut)
      for(_ <- 0 until 100) {
        env.randomizeLocalRid(0, env.ridUpBound-1)
        env.randomizeRootRid()
        for(_ <- 0 until 1000){
          env.sendPFlit()
        }
        env.waitDone()
      }
    }
  }

  test("R0 to n test"){
    compiledR0.doSim{dut =>
      val env = LocalEjectorEnv(dut)
      for(_ <- 0 until 100) {
        env.randomizeLocalRid(1, env.ridUpBound)
        env.randomizeRootRid()
        for(_ <- 0 until 1000){
          env.sendNFlit()
        }
        env.waitDone()
      }
    }
  }

  test("R0 to root test"){
    compiledR0.doSim {dut =>
      val env = LocalEjectorEnv(dut)
      for(_ <- 0 until 100) {
        env.randomizeLocalRid(1, env.ridUpBound-1)
        if(simRandom.nextBoolean()){
          env.randomizeRootRid(0, env.localRidInDim)
        }else{
          env.randomizeRootRid(env.localRidInDim+1, env.ridUpBound)
        }
        for(_ <- 0 until 1000){
          env.sendRootFlit()
        }
        env.waitDone()
      }
    }
  }
}

case class LocalEjectorEnv(dut: LocalEjector){
  var ridPrefix, localRidInDim, rootRidInDim = 0

  val ridUpBound = 1<<(dut.ridRange.high+1)
  val ridMask = ridUpBound - (1<<dut.ridRange.low)
  val cd = dut.clockDomain
  cd.forkStimulus(10)

  val (liDriver, liDriverQueue) = StreamDriver.queue(dut.io.li, cd)

  val liQueue = mutable.Queue[SimData]()
  StreamMonitor(dut.io.li, cd){fh =>
    liQueue.enqueue(SimData.copy(fh))
  }

  StreamReadyRandomizer(dut.io.po, cd)
  StreamMonitor(dut.io.po, cd){fh =>
    val rightFh = liQueue.dequeue()
    updateHop(rightFh)
    assert(rightFh.check(fh))
  }

  StreamReadyRandomizer(dut.io.no, cd)
  StreamMonitor(dut.io.no, cd){fh =>
    val rightFh = liQueue.dequeue()
    updateHop(rightFh)
    assert(rightFh.check(fh))
  }

  def updateHop(fhSim: SimData): Unit = {
    val fhSimRid = fhSim("rid").asInstanceOf[BigInt].toInt
    val prefix = fhSimRid >> (dut.ridRange.high+1)
    val rid = if(prefix==ridPrefix){
      (fhSimRid & ridMask) >> dut.ridRange.low
    }else{
      rootRidInDim
    }
    val hop = (rid - localRidInDim).abs
    fhSim("hop") = hop
  }

  def randomizeLocalRid(lb: Int = 0, ub: Int = ridUpBound): Unit = {
    localRidInDim = simRandom.between(lb, ub)
    val prefixWidth = dut.io.root_rid.getWidth - dut.ridRange.high - 1
    ridPrefix = BigInt(prefixWidth, simRandom).toInt
    val tail = if (dut.ridRange.low == 0) 0 else BigInt(dut.ridRange.low, simRandom).toInt
    dut.io.local_rid #= (ridPrefix << (dut.ridRange.high+1)) | localRidInDim << dut.ridRange.low | tail
    println(s"set rid ${ridPrefix.toHexString}${localRidInDim.toHexString}")
  }

  def randomizeRootRid(lb: Int = 0, ub: Int = ridUpBound): Unit = {
    rootRidInDim = simRandom.between(lb, ub)
    val tail = if (dut.ridRange.low == 0) 0 else BigInt(dut.ridRange.low, simRandom).toInt
    dut.io.root_rid #= (ridPrefix << (dut.ridRange.high+1)) | rootRidInDim << dut.ridRange.low | tail
  }

  def send(rid: Int): Unit = {
    liDriverQueue.enqueue{ fh =>
      fh.randomize()
      fh.rid #= rid
    }
  }

  def waitDone(): Unit = {
    cd.waitSamplingWhere(liDriverQueue.isEmpty)
    cd.waitSampling(10)
    cd.waitSamplingWhere(liQueue.isEmpty)
    cd.waitSampling(10)
  }

  def randomRidTail(lb: Int, ub: Int): Int = {
    val rid0 = simRandom.nextInt() & ((1 << dut.ridRange.low) - 1)
    val rid1 = simRandom.between(lb, ub)
    (rid1 << dut.ridRange.low) | rid0
  }

  def sendPFlit(): Unit = {
    val ridTail = randomRidTail(localRidInDim+1, ridUpBound)
    val rid = (ridPrefix<<(dut.ridRange.high+1)) | ridTail
    send(rid)
  }

  def sendNFlit(): Unit = {
    val ridTail = randomRidTail(0, localRidInDim)
    val rid = (ridPrefix<<(dut.ridRange.high+1)) | ridTail
    send(rid)
  }

  def sendRootFlit(): Unit = {
    val ridTail = randomRidTail(0, ridUpBound)
    val prefix = Iterator.continually(simRandom.between(0 ,ridUpBound)).find(_ != ridPrefix).get
    val rid = prefix<<(dut.ridRange.high+1) | ridTail
    send(rid)
  }
}