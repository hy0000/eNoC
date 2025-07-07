package demo

import axi.GenericMapping
import axi.sim._
import demo.SingleDie._
import noc._
import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import spinal.sim._

import scala.collection.mutable

class SingleDieAxiFcTest extends AnyFunSuite {
  val complied = Config.sim.compile(new SingleDieAxiFc)

  test("link test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).linkTest()
    }
  }

  test("one to many test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).oneToManyTest()
    }
  }

  test("ddr interleave access test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).interleaveTest(ddrInterleaveMapping)
    }
  }

  test("ocm interleave access test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).interleaveTest(ocmInterleaveMapping.flatten, Seq(128 Byte))
    }
  }

  test("mix interleave access test"){
    complied.doSim { dut =>
      SingleDieEnv(dut).interleaveTest(ocmInterleaveMapping.flatten++ddrInterleaveMapping, Seq(128 Byte))
    }
  }

  test("mix interleave in different ratio test"){
    complied.doSim { dut =>
      SingleDieEnv(dut).mixInterleaveTest()
    }
  }
}

class SingleDieAxiTest extends AnyFunSuite {
  val complied = Config.sim.compile(new SingleDieAxi)

  test("link test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).linkTest()
    }
  }

  test("one to many test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).oneToManyTest()
    }
  }

  test("ddr interleave access test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).interleaveTest(ddrInterleaveMapping)
    }
  }

  test("ocm interleave access test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).interleaveTest(ocmInterleaveMapping.flatten)
    }
  }

  test("mix interleave access test"){
    complied.doSim { dut =>
      SingleDieEnv(dut).interleaveTest(ocmInterleaveMapping.flatten++ddrInterleaveMapping)
    }
  }
}

class SingleDie256V1Test extends AnyFunSuite {
  val complied = Config.sim.compile(new SingleDie256V1)

  test("link test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).linkTest()
    }
  }

  test("one to many test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).oneToManyTest()
    }
  }

  test("ddr interleave access test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).interleaveTest(ddrInterleaveMapping)
    }
  }

  test("ocm interleave access test"){
    complied.doSim { dut =>
      SingleDieEnv(dut).interleaveTest(ocmInterleaveMapping.flatten, Seq(128 Byte))
    }
  }

  test("mix interleave access test"){
    complied.doSim { dut =>
      SingleDieEnv(dut).interleaveTest(ocmInterleaveMapping.flatten++ddrInterleaveMapping, Seq(128 Byte))
    }
  }

  test("mix interleave in different ratio test"){
    complied.doSim { dut =>
      SingleDieEnv(dut).mixInterleaveTest()
    }
  }
}

class SingleDie256V2Test extends AnyFunSuite {
  val complied = Config.sim.compile(new SingleDie256V2)

  test("link test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).linkTest()
    }
  }

  test("one to many test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).oneToManyTest()
    }
  }

  test("ddr interleave access test"){
    complied.doSim{dut =>
      SingleDieEnv(dut).interleaveTest(ddrInterleaveMapping)
    }
  }

  test("ocm interleave access test"){
    complied.doSim { dut =>
      SingleDieEnv(dut).interleaveTest(ocmInterleaveMapping.flatten, Seq(128 Byte))
    }
  }

  test("mix interleave access test"){
    complied.doSim { dut =>
      SingleDieEnv(dut).interleaveTest(ocmInterleaveMapping.flatten++ddrInterleaveMapping, Seq(128 Byte))
    }
  }

  test("mix interleave in different ratio test"){
    complied.doSim { dut =>
      SingleDieEnv(dut).mixInterleaveTest()
    }
  }
}


case class SingleDieEnv(dut: SingleDie){
  dut.clockDomain.forkStimulus(10)
  dut.ddrCd.forkStimulus(13)
  dut.io.die #= 0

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
    bandWidth = 256, // 128GB/s DDR
    interruptProbability = 0
  )

  val mstPorts = dut.io.vpe_i++dut.io.vpe_d++Seq(dut.io.spe, dut.io.pcie)

  val ddr = dut.io.ddr.map(axi => DDRModel(axi, dut.ddrCd, ddrConfig))
  val ocm = dut.io.ocm.map(axi => DDRModel(axi, dut.clockDomain, ocmConfig))
  val mst = mstPorts.map(axi => AxiMasterAgent(axi, dut.clockDomain))
  ddr.foreach(_.start())
  ocm.foreach(_.start())

  val granuSeq = Seq(64 Byte, 128 Byte, 256 Byte, 512 Byte)

  def linkTest(): Unit = {
    for(granu <- granuSeq){
      for((mst, i) <- mst.zipWithIndex){
        for((m, _) <- interleaveMapping.zipWithIndex){
          println(s"granu=${granu}B linking mst[$i] to 0x${m.base.toHexString}")
          mst.rawTest(m.base, granu, granu)
        }
      }
    }
  }

  def oneToManyTest(): Unit = {
    for(granu <- granuSeq){
      for((mst, i) <- mst.zipWithIndex){
        println(s"granu=${granu}B core[$i] to many test")
        mst.oneToManyTest(interleaveMapping, granuSeq.last, granu)
      }
    }
  }

  def manyToOneTest(): Unit = {
    for(granu <- granuSeq){
      for(m <- interleaveMapping){
        val jobQueue = mutable.Queue[SimThread]()
        for((mst, i) <- mst.zipWithIndex){
          val job = fork {
            val addr = m.base + (1 KiB).toInt*i
            mst.rawTest(addr, (1 KiB).toInt, granu)
          }
          jobQueue.enqueue(job)
        }
        jobQueue.foreach(_.join())
      }
    }
  }

  def interleaveTest(targetMapping: Seq[GenericMapping], granus: Seq[BigInt] = granuSeq): Unit = {
    val totalSize = 256 KiB
    val vpeMst = mst.slice(16, 32)
    val totalTimeQueue = mutable.Queue[Long]()
    for(readRatio <- Seq(0, 2, 5, 8, 10)){
      for(granu <- granus) {
        val n = (totalSize / granu).toInt
        println(s"\nread ratio $readRatio/10 granu ${granu}B")
        val len =  granu.toInt / (256 / 8) - 1
        val startTime = simTime()
        val jobQueue = mutable.Queue[SimThread]()
        for((mst, i) <- vpeMst.zipWithIndex){
          mst.ignoreTrReturn()
          val job = fork {
            for(_ <- 0 until n){
              val targetId = simRandom.nextInt(targetMapping.size)
              val addr = targetMapping(targetId).base
              val doRead = simRandom.nextInt(10) < readRatio
              if(doRead){
                mst.asyncRead(addr, len)
              }else{
                mst.asyncWrite(addr, Seq.fill(len+1)(i))
              }
            }
            mst.waitIdle()
          }
          jobQueue.enqueue(job)
        }
        jobQueue.foreach(_.join())
        //for((m, i) <- vpeMst.zipWithIndex){
        //  println(s"core[$i] read delay ${m.collectReadDelay/10} write delay ${m.collectWriteDelay/10}")
        //}
        val totalTime = (simTime() - startTime) / 10
        println(s"total time $totalTime")
        totalTimeQueue.enqueue(totalTime)
      }
      println(totalTimeQueue.dequeueAll(_ => true).mkString(" "))
    }
  }

  def mixInterleaveTest(): Unit = {
    val totalSize = 256 KiB
    val vpeMst = mst.slice(16, 32)
    val granu = 128
    val n = (totalSize / granu).toInt
    val totalTimeQueue = mutable.Queue[Long]()
    val testRatio = Seq(
      // local ocm : ddr : other ocm
      Seq(4, 1, 0),
      Seq(3, 1, 1),
      Seq(2, 1, 2),
      Seq(1, 1, 3),
      Seq(2, 2, 0),
      Seq(1, 2, 1)
    )
    for(tr <- testRatio){
      val totalWeight = tr.sum
      val trScan = tr.scan(0)((a, b) => a + b).tail
      for(readRatio <- Seq(0, 2, 5, 8, 10)){
        println(s"\nread ratio $readRatio/10 mem ratio ${tr.mkString(":")}")
        val len =  granu / (256 / 8) - 1
        val jobQueue = mutable.Queue[SimThread]()
        val startTime = simTime()
        for(group <- 0 until 4){
          val localOcmMapping = ocmInterleaveMapping(group)
          val otherOcmMapping = ocmInterleaveMapping.patch(group, Nil, 1).flatten
          for(i <- 0 until 4){
            val job = fork {
              for(_ <- 0 until n){
                val a = simRandom.nextInt(totalWeight)
                val targetMapping = if(a < trScan(0)){ // access local ocm
                  localOcmMapping
                }else if(a < trScan(1)){ // access ddr
                  ddrInterleaveMapping
                }else { // other ocm
                  otherOcmMapping
                }
                val targetId = simRandom.nextInt(targetMapping.size)
                val addr = targetMapping(targetId).base
                val doRead = simRandom.nextInt(10) < readRatio
                if(doRead){
                  vpeMst(group*4+i).asyncRead(addr, len)
                }else{
                  vpeMst(group*4+i).asyncWrite(addr, Seq.fill(len+1)(i))
                }
              }
              vpeMst(group*4+i).waitIdle()
            }
            jobQueue.enqueue(job)
          }
        }
        jobQueue.foreach(_.join())
        val totalTime = (simTime() - startTime) / 10
        println(s"total time $totalTime")
        totalTimeQueue.enqueue(totalTime)
      }
      println(totalTimeQueue.dequeueAll(_ => true).mkString(" "))
    }
  }
}