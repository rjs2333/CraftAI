-- Isolated witness: replace only these case/example coordinates with the actual approved case.
local case, x, y, z = "empty", 12, 65, -8
local r = workshop.ars.source_storage(x,y,z)
assert(r.connection == "unknown" and r.action == nil and r.throughput == nil and r.neighbors == nil)
if case == "empty" or case == "partial" then
  local amount = case == "empty" and 0 or 3000
  assert(r.status == "observed" and r.reason == "local_storage_only" and r.block == "ars_nouveau:source_jar")
  assert(r.role == "finite_source_jar" and r.port_model == "shared_native_source_storage")
  assert(r.stored_source == amount and r.capacity_source == 10000 and r.tick >= 0)
  assert(r.receive == "supported" and r.provide == "supported")
else
  assert(r.tick == -1 and r.stored_source == -1 and r.capacity_source == -1 and r.port_model == "unknown")
  assert(r.receive == "unknown" and r.provide == "unknown")
  if case == "obscured" then
    assert(r.status == "unknown" and r.reason == "station_sight_unverified" and r.block == "")
  elseif case == "unsupported" then
    assert(r.status == "unsupported_container" and r.reason == "native_shape_not_supported")
    assert(r.block == "ars_nouveau:creative_source_jar" and r.role == "unknown")
  elseif case == "revoked" then
    assert(r.status == "unavailable" and r.reason == "scope_unavailable" and r.block == "" and r.role == "unknown")
  else
    error("unknown_source_witness_case")
  end
end
return "ARS_SOURCE_QA|"..case.."|"..r.status.."|"..r.stored_source.."|"..r.capacity_source.."|"..r.tick.."|END"
