-- Read-only thin-world witness entry. Replace these test coordinates/case only.
-- Run in a disposable, explicitly approved creative superflat world; no build calls here.
local x,y,z,side,case = 100,65,200,"east","linked"
local r=workshop.layout.ae2_link(x,y,z,side)
assert(r.can_add_device=="unknown" and r.actions==nil and r.devices==nil and r.nodes==nil)
if case=="linked" then
  assert(r.status=="observed" and r.connection=="connected")
  assert(r.node_channel_hint=="node_headroom" and r.edge_channels>=1 and r.tick>=0)
elseif case=="other_color" then
  assert(r.status=="observed" and r.connection=="no_native_edge" and r.edge_channels==-1)
elseif case=="ad_hoc" then
  assert(r.status=="observed" and r.connection=="connected" and r.node_channel_hint=="unknown")
  assert(r.reason=="ad_hoc_budget_shared" and r.edge_channels==-1)
elseif case=="protected" or case=="occluded" or case=="unapproved" then
  assert(r.status=="unknown" and r.connection=="unknown" and r.reason=="facing_cell_unobserved" and r.edge_channels==-1)
elseif case=="revoked" then
  assert(r.status=="unavailable" and r.connection=="unknown" and r.edge_channels==-1)
else
  error("Unsupported witness case")
end
return r
