package axi

import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._

class Axi4WriteOnlyArbiterSync(outputConfig: Axi4Config,
                               inputsCount : Int) extends Component {
  val inputConfig = Axi4ReadOnlyArbiter.getInputConfig(outputConfig,inputsCount)
  val io = new Bundle{
    val inputs = Vec(slave(Axi4WriteOnly(inputConfig)),inputsCount)
    val output = master(Axi4WriteOnly(outputConfig))
  }

  val awwSync = io.inputs.map{aww =>
    val ret = cloneOf(aww)
    val (w0, w1) = StreamFork2(aww.w)
    val first = RegNextWhen(w0.last, w0.fire, True)
    val w0First = w0.takeWhen(first)

    ret.aw << StreamJoin(Seq(aww.aw, w0First)).translateWith(aww.aw.payload)
    ret.w << w1.stage()
    ret.b >> aww.b
    ret
  }

  // Route writeCmd
  val cmdArbiter = StreamArbiterFactory().roundRobin.build(Axi4Aw(inputConfig), inputsCount)
  cmdArbiter.io.inputs.zip(awwSync).foreach(z => z._1 << z._2.aw)
  val (cmdOutputFork,cmdRouteFork) = StreamFork2(cmdArbiter.io.output)
  io.output.writeCmd << cmdOutputFork
  io.output.writeCmd.id.removeAssignments()
  io.output.writeCmd.id := (cmdArbiter.io.chosen @@ cmdArbiter.io.output.id)

  // Route writeData
  var routeBuffer = cmdRouteFork.translateWith(cmdArbiter.io.chosen).stage()
  val routeDataInput = awwSync(routeBuffer.payload).writeData
  io.output.writeData.valid := routeBuffer.valid && routeDataInput.valid
  io.output.writeData.payload  := routeDataInput.payload
  awwSync.zipWithIndex.foreach{case(input,idx) =>
    input.writeData.ready := routeBuffer.valid && io.output.writeData.ready && routeBuffer.payload === idx
  }
  routeBuffer.ready := io.output.writeData.fire && io.output.writeData.last

  // Route writeResp
  val idPathRange = outputConfig.idWidth-1 downto outputConfig.idWidth - log2Up(inputsCount)
  val writeRspIndex = io.output.writeRsp.id(idPathRange)
  val writeRspSels = (0 until inputsCount).map(writeRspIndex === _)
  for((input,sel)<- (awwSync,writeRspSels).zipped){
    input.writeRsp.valid := io.output.writeRsp.valid && sel
    input.writeRsp.payload <> io.output.writeRsp.payload
    input.writeRsp.id.removeAssignments()
    input.writeRsp.id := io.output.writeRsp.id(idPathRange.low-1 downto 0)
  }
  io.output.writeRsp.ready := awwSync(writeRspIndex).writeRsp.ready
}
