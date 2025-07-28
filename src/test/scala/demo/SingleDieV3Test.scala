package demo

import demo.SingleDie._
import noc.Config
import org.scalatest.funsuite.AnyFunSuite
import spinal.core._

class SingleDieV3Test extends AnyFunSuite {
  val complied = Config.sim.compile(new SingleDie256V3)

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
