package demo

import axi.sim._
import noc._
import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import spinal.lib.bus.misc.SizeMapping
import spinal.sim._

import scala.collection.mutable

class SingleDie1024Test extends AnyFunSuite {
  val complied = Config.sim.compile(new SingleDie1024)

  test("1024 link test"){
    complied.doSim{dut =>
      val env = SingleDieEnv(dut)
      env.linkTest(env.ddrMapping++env.ocmMapping)
    }
  }

  test("1024 one to many test"){
    complied.doSim{dut =>
      val env = SingleDieEnv(dut)
      env.oneToManyTest(env.ddrMapping++env.ocmMapping)
    }
  }

  test("1024 many to one test"){
    complied.doSim{dut =>
      val env = SingleDieEnv(dut)
      env.manyToOneTest(env.ddrMapping++env.ocmMapping)
    }
  }

  test("1024 many to many test"){
    complied.doSim{dut =>
      val env = SingleDieEnv(dut)
      env.manyToManyTest(env.ddrMapping++env.ocmMapping)
    }
  }

  test("1024 ddr interleave read"){
    complied.doSim{dut =>
      val env = SingleDieEnv(dut)
      for(rp <- Seq(0, 2, 5, 8, 10)){
        env.ddrInterleave(1, rp, 10000)
      }
    }
  }
}

class SingleDie256Test extends AnyFunSuite {
  val complied = Config.sim.compile(new SingleDie256)

  test("256 link test"){
    complied.doSim{dut =>
      val env = SingleDieEnv(dut)
      env.linkTest(env.ddrMapping)
    }
  }

  test("256 one to many test"){
    complied.doSim{dut =>
      val env = SingleDieEnv(dut)
      env.oneToManyTest(env.ddrMapping)
    }
  }

  test("256 many to one test"){
    complied.doSim{dut =>
      val env = SingleDieEnv(dut)
      env.manyToOneTest(env.ddrMapping)
    }
  }

  test("256 many to many test"){
    complied.doSim{dut =>
      val env = SingleDieEnv(dut)
      env.manyToManyTest(env.ddrMapping)
    }
  }

  test("256 ddr interleave"){
    complied.doSim{dut =>
      val env = SingleDieEnv(dut)
      for(rp <- Seq(0, 2, 5, 8, 10)){
        env.ddrInterleave(1, rp, 10000)
      }
    }
  }
}

case class SingleDieEnv(dut: SingleDieAbs){
  dut.clockDomain.forkStimulus(10)
  dut.ddrCd.forkStimulus(13)

  val ddrMapping = Seq(
    SizeMapping(0x000000000L, 4 KiB),
    SizeMapping(0x000400000L, 4 KiB),
    SizeMapping(0x000800000L, 4 KiB),
    SizeMapping(0x000C00000L, 4 KiB)
  )

  val ocmMapping = Seq(
    SizeMapping(0x100000000L, 4 KiB),
    SizeMapping(0x100400000L, 4 KiB),
    SizeMapping(0x100800000L, 4 KiB),
    SizeMapping(0x100C00000L, 4 KiB)
  )

  val ddrConfig = DDRModelConfig(
    maxOutstanding = 32,
    readDelay = 20,
    writeDelay = 20,
    bandWidth = 256, // 32GB/s DDR
    interruptProbability = 0
  )

  val ocmConfig = DDRModelConfig(
    maxOutstanding = 8 ,
    readDelay = 8,
    writeDelay = 2,
    bandWidth = 1024, // 128GB/s DDR
    interruptProbability = 0
  )

  val ddr = dut.io.ddr.map(axi => DDRModel(axi, dut.ddrCd, ddrConfig))
  val ocm = dut.io.ocm.map(axi => DDRModel(axi, dut.clockDomain, ocmConfig))
  val core = dut.io.core.map(axi => AxiMasterAgent(axi, dut.clockDomain))
  ddr.foreach(_.start())
  ocm.foreach(_.start())

  def linkTest(map: Seq[SizeMapping]): Unit = {
    val lenSeq = Seq(0, 1)
    for(len <- lenSeq){
      for((mst, i) <- core.zipWithIndex){
        for((m, j) <- map.zipWithIndex){
          println(s"len=[$len] linking mst[$i] to 0x${m.base.toString(16)}")
          mst.rawTest(m.base.toLong, (4 KiB).toInt, len)
        }
      }
    }
  }

  def oneToManyTest(map: Seq[SizeMapping]): Unit = {
    val lenSeq = Seq(0, 1)
    for(len <- lenSeq){
      for((mst, i) <- core.zipWithIndex){
        println(s"len=[$len] core[$i] to many test")
        mst.interleaveRawTest(map, 0, (256 Byte).toInt, len)
      }
    }
  }

  def manyToOneTest(map: Seq[SizeMapping]): Unit = {
    val lenSeq = Seq(0, 1)
    for(len <- lenSeq){
      for(map <- map){
        val jobQueue = mutable.Queue[SimThread]()
        for((mst, i) <- core.zipWithIndex){
          val job = fork {
            val addr = map.base.toLong + (1 KiB).toInt*i
            mst.rawTest(addr, (1 KiB).toInt, len)
          }
          jobQueue.enqueue(job)
        }
        jobQueue.foreach(_.join())
      }
    }
  }

  def manyToManyTest(map: Seq[SizeMapping]): Unit = {
    val lenSeq = Seq(0, 1)
    for(len <- lenSeq){
      val jobQueue = mutable.Queue[SimThread]()
      for((mst, i) <- core.zipWithIndex){
        val job = fork {
          mst.interleaveRawTest(map, (1 KiB).toInt*i, (1 KiB).toInt, len)
        }
        jobQueue.enqueue(job)
      }
      jobQueue.foreach(_.join())
    }
  }

  def ddrInterleave(len: Int, readRatio: Int, n: Int): Unit = {
    println(s"\nread ratio $readRatio/10")
    val startTime = simTime()
    val jobQueue = mutable.Queue[SimThread]()
    for((mst, i) <- core.zipWithIndex){
      mst.ignoreTrReturn()
      val job = fork {
        for(_ <- 0 until n){
          val ddrId = simRandom.nextInt(4)
          val addr = ddrMapping(ddrId).base.toInt
          val doRead = simRandom.nextInt(10) < readRatio
          if(doRead){
            mst.asyncRead(addr, len)
          }else{
            mst.asyncWrite(addr, Seq.fill(len)(i))
          }
        }
        mst.waitIdle()
      }
      jobQueue.enqueue(job)
    }
    jobQueue.foreach(_.join())
    for((mst, i) <- core.zipWithIndex){
      println(s"core[$i] read delay ${mst.collectReadDelay/10} write delay ${mst.collectWriteDelay/10}")
    }
    val totalTime = (simTime() - startTime) / 10
    println(s"total time $totalTime")
  }
}