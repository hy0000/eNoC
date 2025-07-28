package axi

import spinal.core._
import spinal.lib._
import spinal.lib.bus.amba4.axi._
import spinal.lib.fsm._

class ArRestrict(c: Axi4Config) extends Component {
  val io = new Bundle {
    val src = slave(Stream(Axi4Ar(c)))
    val sink = master(Stream(Axi4Ar(c)))
  }
  noIoPrefix()
  io.src.payload.setPartialName("")
  io.sink.payload.setPartialName("")

  val len_buf = Reg(cloneOf(io.src.len))

  val fsm = new StateMachine {
    val AR = makeInstantEntry()
    val HALT = new StateDelay(len_buf)

    io.src.setBlocked()
    io.sink.setIdle()

    AR.whenIsActive{
      io.sink << io.src
      len_buf := io.src.len
      when(io.src.fire & io.src.len=/=0){
        goto(HALT)
      }
    }

    HALT.whenCompleted{
      goto(AR)
    }
  }
}