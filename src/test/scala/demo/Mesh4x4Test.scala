package demo

import axi.sim._
import noc._
import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import spinal.lib.bus.misc.SizeMapping
import spinal.sim._
import scala.collection.mutable
/*
class Mesh4x4Test extends AnyFunSuite {
  val complied = Config.sim.compile(new Mesh4x4)

  test("link test"){
    complied.doSim{dut =>
      Mesh4x4Env(dut).linkTest()
    }
  }

  test("many to many test"){
    complied.doSim{dut =>
      Mesh4x4Env(dut).manyToManyTest()
    }
  }
}

case class Mesh4x4Env(dut: Mesh4x4){
  dut.clockDomain.forkStimulus(10)
  for(i <- 0 until 4){
    dut.u_die(i).ddrCd.forkStimulus(13)
  }

  val ddrMapping = Seq(
    SizeMapping(0x0000000000L, 4 KiB),
    SizeMapping(0x0000400000L, 4 KiB),
    SizeMapping(0x0000800000L, 4 KiB),
    SizeMapping(0x0000C00000L, 4 KiB),
    SizeMapping(0x4000000000L, 4 KiB),
    SizeMapping(0x4000400000L, 4 KiB),
    SizeMapping(0x4000800000L, 4 KiB),
    SizeMapping(0x4000C00000L, 4 KiB),
    SizeMapping(0x8000000000L, 4 KiB),
    SizeMapping(0x8000400000L, 4 KiB),
    SizeMapping(0x8000800000L, 4 KiB),
    SizeMapping(0x8000C00000L, 4 KiB),
    SizeMapping(0xC000000000L, 4 KiB),
    SizeMapping(0xC000400000L, 4 KiB),
    SizeMapping(0xC000800000L, 4 KiB),
    SizeMapping(0xC000C00000L, 4 KiB)
  )

  val ddrConfig = DDRModelConfig(
    maxOutstanding = 32,
    readDelay = 20,
    writeDelay = 20,
    bandWidth = 256, // 32GB/s DDR
    interruptProbability = 0
  )

  val ddr = dut.io.ddr.map(axi => DDRModel(axi, dut.u_die.head.ddrCd, ddrConfig))
  val core = dut.io.core.map(axi => AxiMasterAgent(axi, dut.clockDomain))
  ddr.foreach(_.start())

  def linkTest(map: Seq[SizeMapping] = ddrMapping): Unit = {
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

  def manyToManyTest(): Unit = {
    val lenSeq = Seq(0, 1)
    for(len <- lenSeq){
      val jobQueue = mutable.Queue[SimThread]()
      for((mst, i) <- core.zipWithIndex){
        val job = fork {
          mst.interleaveRawTest(ddrMapping, (1 KiB).toInt*i, (1 KiB).toInt, len)
        }
        jobQueue.enqueue(job)
      }
      jobQueue.foreach(_.join())
    }
  }
}
 */
