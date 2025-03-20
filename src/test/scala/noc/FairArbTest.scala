package noc

import org.scalatest.funsuite.AnyFunSuite
import spinal.core.sim._
import spinal.lib.sim._

import scala.collection.mutable
import scala.util.Random

class FairArbTest extends AnyFunSuite {
  val roundRobinBaseLine = Config.sim.compile(new RoundRobinBaseLine)
  val claBaseLine = Config.sim.compile(new ClaArbBaseLine)
  val claBaseLine2D = Config.sim.compile(new ClaArbBaseLine2D)

  test("round robin balance hot spot"){
    roundRobinBaseLine.doSim{dut =>
      FairArbEnv(dut).balanceHotSpotTest()
    }
  }

  test("cla balance hot spot"){
    claBaseLine.doSim{ dut =>
      FairArbEnv(dut).balanceHotSpotTest()
    }
  }

  test("cla 2D balance hot spot"){
    claBaseLine2D.doSim{ dut =>
      FairArbEnv(dut).balanceHotSpotTest()
    }
  }

  test("round robin unbalance hot spot"){
    roundRobinBaseLine.doSim{dut =>
      FairArbEnv(dut).unBalanceHotSpotTest()
    }
  }

  test("cla unbalance hot spot"){
    claBaseLine.doSim{ dut =>
      FairArbEnv(dut).unBalanceHotSpotTest()
    }
  }

  test("cla 2D unbalance hot spot"){
    claBaseLine2D.doSim{ dut =>
      FairArbEnv(dut).unBalanceHotSpotTest()
    }
  }
}

object FairArbEnv {
  def apply(dut: FairArbBaseLine): FairArbEnv = {
    dut.clockDomain.forkStimulus(10)
    new FairArbEnv(dut)
  }
}

class FairArbEnv(dut: FairArbBaseLine){
  var inputPkgCnt, outputPkgCnt = 0L
  val outputQueue = mutable.Queue[Int]()
  val inputQueue = dut.io.inputs.map{s =>
    val (drv, q) = StreamDriver.queue(s, dut.clockDomain)
    drv.transactionDelay = () => 0
    q
  }

  StreamMonitor(dut.io.output, dut.clockDomain){p=>
    if(p.last.toBoolean){
      outputQueue.enqueue(p.fragment.toInt)
      outputPkgCnt += 1
    }
  }
  dut.io.output.ready #= true

  def sendPkg(node:Int, n: Int, len: Int, weight: Int): Unit = {
    for(i <- 0 until n){
      for(j <- 0 to len){
        inputQueue(node).enqueue{ p =>
          p.last #= j==len
          p.fragment #= weight
        }
      }
      inputPkgCnt += 1
    }
  }

  def waitDone(): Unit = {
    dut.clockDomain.waitSamplingWhere(outputPkgCnt==inputPkgCnt)
  }

  def balanceHotSpotTest(): Unit = {
    for(node <- 0 until dut.nNode){
      sendPkg(node, n = 1000, len = 1, weight = 1)
    }
    waitDone()
  }

  def unBalanceHotSpotTest(): Unit = {
    for(node <- 0 until dut.nNode){
      if(node==5){
        sendPkg(node, n = 5000, len = 1, weight = 5)
      }else{
        sendPkg(node, n = 1000, len = 1, weight = 1)
      }
    }
    waitDone()
  }
}