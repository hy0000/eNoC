package noc

import axi._
import spinal.core._
import spinal.lib._

class FlooNocBB(cfg: BaseLineConfig) extends BlackBox {
  addGeneric("AXI_ADDR_WIDTH", cfg.mstAxiConfig.addressWidth)
  addGeneric("AXI_DATA_WIDTH", cfg.mstAxiConfig.dataWidth)
  addGeneric("AXI_ID_WIDTH_SLV", cfg.mstAxiConfig.idWidth)
  addGeneric("AXI_ID_WIDTH_MST", cfg.ddrAxiConfig.idWidth)
  addGeneric("NO_MST_PORTS", cfg.nDDR)
  addGeneric("NO_SLV_PORTS", cfg.nMst)
  val slvConfig = cfg.mstAxiConfig.copy(useProt = true, useCache = true)
  val mstConfig = cfg.ddrAxiConfig.copy(useProt = true, useCache = true)
  val io = new  Bundle {
    val clk_i, rst_ni = in Bool()
    val slv = slave(BundleAxi(slvConfig, cfg.nMst))
    val mst  = master(BundleAxi(mstConfig, cfg.nDDR))
  }
  noIoPrefix()
  BundleAxiSpecRenamer(io.slv)
  BundleAxiSpecRenamer(io.mst)
  mapCurrentClockDomain(io.clk_i, io.rst_ni, resetActiveLevel = LOW)
}
