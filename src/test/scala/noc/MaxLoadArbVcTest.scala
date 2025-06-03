package noc

import org.scalatest.funsuite.AnyFunSuite
import spinal.core.sim._

import scala.util.Random


class MaxLoadArbVcTest extends AnyFunSuite {
  val vc = 3
  val vcFifoDepth = 8
  val compiled = Config.sim.compile(
    new MaxLoadArbVc(vc, 8, vcFifoDepth)
  )

  val allTrue = (1<<vc) - 1

  test("credit test"){
    compiled.doSim{dut =>
      dut.clockDomain.forkStimulus(10)
      dut.io.output.grant #= 0
      dut.io.inputs.valid #= 0
      dut.clockDomain.waitSampling()
      // 1. disable grant to drain credit
      // 3. detect output valid num is correct
      // 4. enable grant to recover credit
      for(_ <- 0 until 1000){
        val selVc = Random.nextInt(vc)
        val valid = 1<<selVc
        dut.io.output.grant #= 0
        dut.io.inputs.valid #= valid
        dut.io.inputs.load.randomize()

        dut.clockDomain.waitSampling()
        for(_ <- 0 until vcFifoDepth){
          assert(dut.io.output.valid.toInt==valid)
          dut.clockDomain.waitSampling()
        }
        assert(dut.io.output.valid.toInt==0)
        dut.clockDomain.waitSampling()

        dut.io.output.grant #= valid
        dut.clockDomain.waitSampling()
        val times = Random.nextInt(3 * vcFifoDepth)
        for(_ <- 0 until times){
          assert(dut.io.output.valid.toInt==valid)
          dut.clockDomain.waitSampling()
        }

        dut.io.inputs.valid #= 0
        dut.io.inputs.load.randomize()
        dut.clockDomain.waitSampling(vcFifoDepth)
        dut.io.output.grant #= 0
      }
    }
  }
}
