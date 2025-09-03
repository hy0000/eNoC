
//For instance :
// request = 8 bits
// priority = 7 bits
// By default lsb first, but :
// if priority(0) => request(0 downto 0) have less priority than others
// if priority(1) => request(1 downto 0) have less priority than others
// ..
// Ex of priority sequence for round robin for 7 bits priority:
// 0000000 -> 1111111 -> 1111110 -> .. -> 1000000 -> 0000000
// Ex of priority shift
//   priority := priority |<< 1
//   when(priority === 0){
//     priority := (default -> true)
//   }

module oh_masking_roundrobin #(
  parameter N = -1
) (
  input  wire [N-1:0] req,
  input  wire [N-1:0] oh_prior,
  output wire [N-1:0] grant
);

  wire [2*N-1:0] double_req = {req, req};
  wire [2*N-1:0] double_prior = {{N{1'b0}}, oh_prior};
  wire [2*N-1:0] double_grant = double_req & (~(double_req - double_prior));
  assign grant = double_grant[2*N-1:N] | double_grant[N-1:0];

endmodule : oh_masking_roundrobin