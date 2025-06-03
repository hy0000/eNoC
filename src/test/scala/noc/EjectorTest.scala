package noc

import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import spinal.lib.sim._

import scala.collection.mutable
import scala.util.Random

class EjectorTest extends AnyFunSuite {
  val complied = Config.sim.compile(new Ejector)

  val hopUpBound = 1<<complied.dut.io.fi.hop.getWidth

  test("eject test"){
    complied.doSim{dut =>
      dut.clockDomain.forkStimulus(10)
      val env = EjectorEnv(dut)
      for(_ <- 0 until 1000){
        env.send(hop = 0)
      }
      env.waitDone()
    }
  }

  test("keep test"){
    complied.doSim{dut =>
      dut.clockDomain.forkStimulus(10)
      val env = EjectorEnv(dut)
      for(_ <- 0 until 1000){
        val hop = Random.between(1, hopUpBound)
        env.send(hop)
      }
      env.waitDone()
    }
  }

  test("random test"){
    complied.doSim{dut =>
      dut.clockDomain.forkStimulus(10)
      val env = EjectorEnv(dut)
      for(_ <- 0 until 10000){
        val hop0 = Random.nextInt(hopUpBound/4)
        val hop1 = Random.nextInt(4)
        env.send(hop0 * hop1)
      }
      env.waitDone()
    }
  }
}

case class EjectorEnv(dut: Ejector){
  val (fiDriver, fiQueue) = StreamDriver.queue(dut.io.fi, dut.clockDomain)

  val fiMonQueue = mutable.Queue[SimData]()

  StreamMonitor(dut.io.fi, dut.clockDomain){head =>
    fiMonQueue.enqueue(head)
  }

  StreamReadyRandomizer(dut.io.lo, dut.clockDomain)
  StreamMonitor(dut.io.lo, dut.clockDomain){head =>
    val rightHead = fiMonQueue.dequeue()
    assert(head.hop.toInt==0)
    rightHead.check(head)
  }

  StreamReadyRandomizer(dut.io.fo, dut.clockDomain)
  StreamMonitor(dut.io.fo, dut.clockDomain){head =>
    val rightHead = fiMonQueue.dequeue()
    rightHead.update("hop", rightHead.values("hop").asInstanceOf[BigInt] - 1)
    rightHead.check(head)
  }

  def send(hop: Int): Unit = {
    fiQueue.enqueue{head =>
      head.randomize()
      head.hop #= hop
    }
  }

  def waitDone(): Unit = {
    dut.clockDomain.waitSamplingWhere(fiQueue.isEmpty)
    dut.clockDomain.waitSampling(10)
  }
}