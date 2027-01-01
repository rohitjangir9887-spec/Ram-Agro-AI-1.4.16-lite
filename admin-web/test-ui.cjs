// Node-only DOM/transport fixtures. No real session, account or browser login.
const assert = require("node:assert/strict");
const fs = require("node:fs");
const vm = require("node:vm");
const nodes = new Map();
const pending = [];
const context = vm.createContext({
  document: {getElementById(id) { if (!nodes.has(id)) nodes.set(id, {value: "old", textContent: "old", disabled: false}); return nodes.get(id); }},
  fetch: () => new Promise(resolve => pending.push(resolve)),
  window: {confirm: () => true},
});
const code = fs.readFileSync(__dirname + "/app.js", "utf8");
const tick = () => new Promise(resolve => setImmediate(resolve));
function respond(value) { pending.shift()({ok: true, status: 200, json: async () => value}); }
(async () => {
  vm.runInContext(code, context); // Starts refresh; first session response is pending.
  for (const id of ["attempts", "audit", "previewText"]) assert.equal(nodes.get(id).textContent, "Not loaded.");
  for (const id of ["minimum", "expiry", "hindi", "english", "draftId", "rollbackRevision"]) assert.equal(nodes.get(id).value, "");
  vm.runInContext("lock()", context); // Sign-out/new identity while old session lookup is pending.
  respond({role: "owner", csrf: "fixture-only", expiresAt: 2000});
  await tick();
  assert.equal(vm.runInContext("session", context), null);
  assert.equal(nodes.get("publish").disabled, true);
  assert.equal(pending.length, 0); // Old session cannot start loading diagnostics.
  vm.runInContext("refresh()", context);
  respond({role: "owner", csrf: "fixture-only", expiresAt: 2000});
  await tick();
  assert.equal(pending.length, 1); // Diagnostics pending.
  vm.runInContext("lock()", context);
  respond({models: [{modelId: "old-owner-private-metadata"}]});
  await tick();
  assert.equal(nodes.get("attempts").textContent, "Not loaded.");
  assert.equal(nodes.get("audit").textContent, "Not loaded.");
  assert.equal(nodes.get("publish").disabled, true);
  assert.equal(pending.length, 0);
  console.log("PASS admin lock clears old fields; stale session and diagnostics cannot repopulate UI");
})().catch(error => { console.error(error); process.exitCode = 1; });
