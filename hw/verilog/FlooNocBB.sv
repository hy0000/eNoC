import floo_baseline_noc_pkg::*;

module FlooNocBB
#(
  parameter AXI_ADDR_WIDTH = 32,
  parameter AXI_ID_WIDTH_MST = 8,
  parameter AXI_ID_WIDTH_SLV = 11,
  parameter AXI_DATA_WIDTH = 1024,
  parameter NO_MST_PORTS = 4,
  parameter NO_SLV_PORTS = 8,
  parameter AXI_DATA_BYTES = AXI_DATA_WIDTH/8
) (
  output logic [NO_MST_PORTS*AXI_ADDR_WIDTH-1:0]      mst_awaddr ,
  output logic [NO_MST_PORTS*AXI_ID_WIDTH_MST-1:0]    mst_awid   ,
  output logic [NO_MST_PORTS*8-1:0]                   mst_awlen  ,
  output logic [NO_MST_PORTS*3-1:0]                   mst_awsize ,
  output logic [NO_MST_PORTS*2-1:0]                   mst_awburst,
  output logic [NO_MST_PORTS-1:0]                     mst_awlock ,
  output logic [NO_MST_PORTS*4-1:0]                   mst_awcache,
  output logic [NO_MST_PORTS*4-1:0]                   mst_awqos  ,
  output logic [NO_MST_PORTS*3-1:0]                   mst_awprot ,
  output logic [NO_MST_PORTS-1:0]                     mst_awvalid,
  input  logic [NO_MST_PORTS-1:0]                     mst_awready,

  output logic [NO_MST_PORTS*AXI_ADDR_WIDTH-1:0]      mst_araddr ,
  output logic [NO_MST_PORTS*AXI_ID_WIDTH_MST-1:0]    mst_arid   ,
  output logic [NO_MST_PORTS*8-1:0]                   mst_arlen  ,
  output logic [NO_MST_PORTS*3-1:0]                   mst_arsize ,
  output logic [NO_MST_PORTS*2-1:0]                   mst_arburst,
  output logic [NO_MST_PORTS-1:0]                     mst_arlock ,
  output logic [NO_MST_PORTS*4-1:0]                   mst_arcache,
  output logic [NO_MST_PORTS*4-1:0]                   mst_arqos  ,
  output logic [NO_MST_PORTS*3-1:0]                   mst_arprot ,
  output logic [NO_MST_PORTS-1:0]                     mst_arvalid,
  input  logic [NO_MST_PORTS-1:0]                     mst_arready,

  output logic [NO_MST_PORTS*AXI_DATA_WIDTH-1:0]      mst_wdata ,
  output logic [NO_MST_PORTS*AXI_DATA_BYTES-1:0]      mst_wstrb ,
  output logic [NO_MST_PORTS-1:0]                     mst_wlast ,
  output logic [NO_MST_PORTS-1:0]                     mst_wvalid,
  input  logic [NO_MST_PORTS-1:0]                     mst_wready,

  input  logic [NO_MST_PORTS*AXI_ID_WIDTH_MST-1:0]    mst_rid   ,
  input  logic [NO_MST_PORTS*AXI_DATA_WIDTH:0]        mst_rdata ,
  input  logic [NO_MST_PORTS*2-1:0]                   mst_rresp ,
  input  logic [NO_MST_PORTS-1:0]                     mst_rlast ,
  input  logic [NO_MST_PORTS-1:0]                     mst_rvalid,
  output logic [NO_MST_PORTS-1:0]                     mst_rready,

  input  logic [NO_MST_PORTS*AXI_ID_WIDTH_MST-1:0]    mst_bid   ,
  input  logic [NO_MST_PORTS*2-1:0]                   mst_bresp ,
  input  logic [NO_MST_PORTS-1:0]                     mst_bvalid,
  output logic [NO_MST_PORTS-1:0]                     mst_bready,

  input  logic [NO_SLV_PORTS*AXI_ADDR_WIDTH-1:0]      slv_awaddr ,
  input  logic [NO_SLV_PORTS*AXI_ID_WIDTH_SLV-1:0]    slv_awid   ,
  input  logic [NO_SLV_PORTS*8-1:0]                   slv_awlen  ,
  input  logic [NO_SLV_PORTS*3-1:0]                   slv_awsize ,
  input  logic [NO_SLV_PORTS*2-1:0]                   slv_awburst,
  input  logic [NO_SLV_PORTS-1:0]                     slv_awlock ,
  input  logic [NO_SLV_PORTS*4-1:0]                   slv_awcache,
  input  logic [NO_SLV_PORTS*4-1:0]                   slv_awqos  ,
  input  logic [NO_SLV_PORTS*3-1:0]                   slv_awprot ,
  input  logic [NO_SLV_PORTS-1:0]                     slv_awvalid,
  output logic [NO_SLV_PORTS-1:0]                     slv_awready,

  input  logic [NO_SLV_PORTS*AXI_ADDR_WIDTH-1:0]      slv_araddr ,
  input  logic [NO_SLV_PORTS*AXI_ID_WIDTH_SLV-1:0]    slv_arid   ,
  input  logic [NO_SLV_PORTS*8-1:0]                   slv_arlen  ,
  input  logic [NO_SLV_PORTS*3-1:0]                   slv_arsize ,
  input  logic [NO_SLV_PORTS*2-1:0]                   slv_arburst,
  input  logic [NO_SLV_PORTS-1:0]                     slv_arlock ,
  input  logic [NO_SLV_PORTS*4-1:0]                   slv_arcache,
  input  logic [NO_SLV_PORTS*4-1:0]                   slv_arqos  ,
  input  logic [NO_SLV_PORTS*3-1:0]                   slv_arprot ,
  input  logic [NO_SLV_PORTS-1:0]                     slv_arvalid,
  output logic [NO_SLV_PORTS-1:0]                     slv_arready,

  input  logic [NO_SLV_PORTS*AXI_DATA_WIDTH-1:0]      slv_wdata ,
  input  logic [NO_SLV_PORTS*AXI_DATA_BYTES-1:0]      slv_wstrb ,
  input  logic [NO_SLV_PORTS-1:0]                     slv_wlast ,
  input  logic [NO_SLV_PORTS-1:0]                     slv_wvalid,
  output logic [NO_SLV_PORTS-1:0]                     slv_wready,

  output logic [NO_SLV_PORTS*AXI_ID_WIDTH_SLV-1:0]    slv_rid   ,
  output logic [NO_SLV_PORTS*AXI_DATA_WIDTH:0]        slv_rdata ,
  output logic [NO_SLV_PORTS*2-1:0]                   slv_rresp ,
  output logic [NO_SLV_PORTS-1:0]                     slv_rlast ,
  output logic [NO_SLV_PORTS-1:0]                     slv_rvalid,
  input  logic [NO_SLV_PORTS-1:0]                     slv_rready,

  output logic [NO_SLV_PORTS*AXI_ID_WIDTH_SLV-1:0]    slv_bid   ,
  output logic [NO_SLV_PORTS*2-1:0]                   slv_bresp ,
  output logic [NO_SLV_PORTS-1:0]                     slv_bvalid,
  input  logic [NO_SLV_PORTS-1:0]                     slv_bready,

  input clk_i,
  input rst_ni
);

m_axi_req_t      [3:0] mst_req;
m_axi_rsp_t      [3:0] mst_resp;
s_axi_req_t [1:0][3:0] slv_req;
s_axi_rsp_t [1:0][3:0] slv_resp;

floo_baseline_noc noc (
  .clk_i(clk_i),
  .rst_ni(rst_ni),
  .test_enable_i(1'b0),
  .mst_m_axi_req_i(slv_req),
  .mst_m_axi_rsp_o(slv_resp),
  .ddr_s_axi_req_o(mst_req),
  .ddr_s_axi_rsp_i(mst_resp)
);

for (genvar i = 0; i < NO_MST_PORTS; i++) begin : gen_assign_mst_ports
    assign mst_awaddr [i*AXI_ADDR_WIDTH+:AXI_ADDR_WIDTH]      = mst_req[i%4].aw.addr  ;
    assign mst_awid   [i*AXI_ID_WIDTH_MST+:AXI_ID_WIDTH_MST]  = mst_req[i%4].aw.id    ;
    assign mst_awlen  [i*8+:8]                                = mst_req[i%4].aw.len   ;
    assign mst_awsize [i*3+:3]                                = mst_req[i%4].aw.size  ;
    assign mst_awburst[i*2+:2]                                = mst_req[i%4].aw.burst ;
    assign mst_awlock [i*1+:1]                                = mst_req[i%4].aw.lock  ;
    assign mst_awcache[i*4+:4]                                = mst_req[i%4].aw.cache ;
    assign mst_awqos  [i*4+:4]                                = mst_req[i%4].aw.qos   ;
    assign mst_awprot [i*3+:3]                                = mst_req[i%4].aw.prot  ;
    assign mst_awvalid[i*1+:1]                                = mst_req[i%4].aw_valid ;
    assign mst_resp[i%4].aw_ready                             = mst_awready[i*1+:1] ;

    assign mst_araddr [i*AXI_ADDR_WIDTH+:AXI_ADDR_WIDTH]      = mst_req[i%4].ar.addr ;
    assign mst_arid   [i*AXI_ID_WIDTH_MST+:AXI_ID_WIDTH_MST]  = mst_req[i%4].ar.id   ;
    assign mst_arlen  [i*8+:8]                                = mst_req[i%4].ar.len  ;
    assign mst_arsize [i*3+:3]                                = mst_req[i%4].ar.size ;
    assign mst_arburst[i*2+:2]                                = mst_req[i%4].ar.burst;
    assign mst_arlock [i*1+:1]                                = mst_req[i%4].ar.lock ;
    assign mst_arcache[i*4+:4]                                = mst_req[i%4].ar.cache;
    assign mst_arqos  [i*4+:4]                                = mst_req[i%4].ar.qos  ;
    assign mst_arprot [i*3+:3]                                = mst_req[i%4].ar.prot ;
    assign mst_arvalid[i*1+:1]                                = mst_req[i%4].ar_valid;
    assign mst_resp[i%4].ar_ready                             = mst_arready[i*1+:1];

    assign mst_wdata  [i*AXI_DATA_WIDTH+:AXI_DATA_WIDTH]     = mst_req[i%4].w.data ;
    assign mst_wstrb  [i*AXI_DATA_BYTES+:AXI_DATA_BYTES]     = mst_req[i%4].w.strb ;
    assign mst_wlast  [i*1+:1]                               = mst_req[i%4].w.last ;
    assign mst_wvalid [i*1+:1]                               = mst_req[i%4].w_valid;
    assign mst_resp[i%4].w_ready                             = mst_wready[i*1+:1];

    assign mst_resp[i%4].r.id                                = mst_rid    [i*AXI_ID_WIDTH_MST+:AXI_ID_WIDTH_MST]  ;
    assign mst_resp[i%4].r.data                              = mst_rdata  [i*AXI_DATA_WIDTH+:AXI_DATA_WIDTH]      ;
    assign mst_resp[i%4].r.resp                              = mst_rresp  [i*2+:2]                                ;
    assign mst_resp[i%4].r.last                              = mst_rlast  [i*1+:1]                                ;
    assign mst_resp[i%4].r_valid                             = mst_rvalid [i*1+:1]                                ;
    assign mst_rready[i*1+:1]                                = mst_req[i%4].r_ready                          ;

    assign mst_resp[i%4].b.id                                = mst_bid    [i*AXI_ID_WIDTH_MST+:AXI_ID_WIDTH_MST]  ;
    assign mst_resp[i%4].b.resp                              = mst_bresp  [i*2+:2]                                ;
    assign mst_resp[i%4].b_valid                             = mst_bvalid [i*1+:1]                                ;
    assign mst_bready[i*1+:1]                                = mst_req[i%4].b_ready                          ;

    assign mst_resp[i%4].b.user = 0;
    assign mst_resp[i%4].r.user = 0;
end

for (genvar i = 0; i < NO_SLV_PORTS; i++) begin : gen_assign_slv_ports
    assign slv_req[i/4][i%4].aw.addr  = slv_awaddr [i*AXI_ADDR_WIDTH+:AXI_ADDR_WIDTH]     ;
    assign slv_req[i/4][i%4].aw.id    = slv_awid   [i*AXI_ID_WIDTH_SLV+:AXI_ID_WIDTH_SLV] ;
    assign slv_req[i/4][i%4].aw.len   = slv_awlen  [i*8+:8]                               ;
    assign slv_req[i/4][i%4].aw.size  = slv_awsize [i*3+:3]                               ;
    assign slv_req[i/4][i%4].aw.burst = slv_awburst[i*2+:2]                               ;
    assign slv_req[i/4][i%4].aw.lock  = slv_awlock [i*1+:1]                               ;
    assign slv_req[i/4][i%4].aw.cache = slv_awcache[i*4+:4]                               ;
    assign slv_req[i/4][i%4].aw.qos   = slv_awqos  [i*4+:4]                               ;
    assign slv_req[i/4][i%4].aw.prot  = slv_awprot [i*3+:3]                               ;
    assign slv_req[i/4][i%4].aw_valid = slv_awvalid[i*1+:1]                               ;
    assign slv_awready[i*1+:1]        = slv_resp[i/4][i%4].aw_ready                       ;

    assign slv_req[i/4][i%4].ar.addr  = slv_araddr [i*AXI_ADDR_WIDTH+:AXI_ADDR_WIDTH]     ;
    assign slv_req[i/4][i%4].ar.id    = slv_arid   [i*AXI_ID_WIDTH_SLV+:AXI_ID_WIDTH_SLV] ;
    assign slv_req[i/4][i%4].ar.len   = slv_arlen  [i*8+:8]                               ;
    assign slv_req[i/4][i%4].ar.size  = slv_arsize [i*3+:3]                               ;
    assign slv_req[i/4][i%4].ar.burst = slv_arburst[i*2+:2]                               ;
    assign slv_req[i/4][i%4].ar.lock  = slv_arlock [i*1+:1]                               ;
    assign slv_req[i/4][i%4].ar.cache = 0                                                 ;
    assign slv_req[i/4][i%4].ar.qos   = slv_arqos  [i*4+:4]                               ;
    assign slv_req[i/4][i%4].ar.prot  = 0                                                 ;
    assign slv_req[i/4][i%4].ar_valid = slv_arvalid[i*1+:1]                               ;
    assign slv_arready[i*1+:1]        = slv_resp[i/4][i%4].ar_ready                       ;

    assign slv_req[i/4][i%4].w.data  = slv_wdata  [i*AXI_DATA_WIDTH+:AXI_DATA_WIDTH] ;
    assign slv_req[i/4][i%4].w.strb  = slv_wstrb  [i*AXI_DATA_BYTES+:AXI_DATA_BYTES] ;
    assign slv_req[i/4][i%4].w.last  = slv_wlast  [i*1+:1]                           ;
    assign slv_req[i/4][i%4].w_valid = slv_wvalid [i*1+:1]                           ;
    assign slv_wready[i*1+:1]        = slv_resp[i/4][i%4].w_ready                    ;

    assign slv_rid    [i*AXI_ID_WIDTH_SLV+:AXI_ID_WIDTH_SLV]   = slv_resp[i/4][i%4].r.id   ;
    assign slv_rdata  [i*AXI_DATA_WIDTH+:AXI_DATA_WIDTH]       = slv_resp[i/4][i%4].r.data ;
    assign slv_rresp  [i*2+:2]                                 = slv_resp[i/4][i%4].r.resp ;
    assign slv_rlast  [i*1+:1]                                 = slv_resp[i/4][i%4].r.last ;
    assign slv_rvalid [i*1+:1]                                 = slv_resp[i/4][i%4].r_valid;
    assign slv_req[i/4][i%4].r_ready                           = slv_rready[i*1+:1]        ;

    assign slv_bid    [i*AXI_ID_WIDTH_SLV+:AXI_ID_WIDTH_SLV]   = slv_resp[i/4][i%4].b.id   ;
    assign slv_bresp  [i*2+:2]                                 = slv_resp[i/4][i%4].b.resp ;
    assign slv_bvalid [i*1+:1]                                 = slv_resp[i/4][i%4].b_valid;
    assign slv_req[i/4][i%4].b_ready                           = slv_bready[i*1+:1]        ;
end

endmodule