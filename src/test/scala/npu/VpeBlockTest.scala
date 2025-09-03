package npu

import axi.sim.{AxiMasterAgent, AxiMasterAgentRead}
import noc.Config
import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import spinal.lib.sim._
import spinal.sim._

import scala.collection.mutable

class VpeBlockTest extends AnyFunSuite {
  val complied = Config.sim.compile(new VpeBlock())

  test("w bypass test"){
    complied.doSim{dut =>
      val env = VpeBlockEnv(dut)
    }
  }

  test("r bypass test"){

  }

  test("ax test"){

  }

  test("b test"){

  }
}

case class VpeBlockEnv(dut: VpeBlock) {
  delayed(simRandom.nextInt(5)){
    dut.clockDomain.forkStimulus(2)
  }
  delayed(simRandom.nextInt(5)){
    dut.nextVpeCd.forkStimulus(2)
  }
  val vpeId = simRandom.nextInt(4)
  dut.io.vpe_id #= vpeId

  val wBypassQueue, rBypassQueue = Seq.fill(3)(mutable.Queue[BigInt]())
  // assert bypass w
  val wMonitorBypass = dut.io.ch_s.w.take(3).zip(wBypassQueue).map{case(s, q) =>
    StreamMonitor(s, dut.clockDomain){w =>
      q.enqueue(w.toBigInt)
    }
  }
  dut.io.ch_m.w.drop(1).zip(wBypassQueue).map{case(s, q) =>
    StreamMonitor(s, dut.nextVpeCd){w =>
      assert(w.toBigInt==q.dequeue())
    }
  }
  // assert bypass w
  val rMonitorBypass = dut.io.ch_m.r.take(3).zip(rBypassQueue).map{case(s, q) =>
    StreamMonitor(s, dut.clockDomain){r =>
      q.enqueue(r.toBigInt)
    }
  }
  dut.io.ch_s.r.drop(1).zip(rBypassQueue).map{case(s, q) =>
    StreamMonitor(s, dut.nextVpeCd){r =>
      assert(r.toBigInt==q.dequeue())
    }
  }

  val axPorts = Seq()
}
