"use strict";
const $ = id => document.getElementById(id);
let session = null;
let epoch = 0;
const controls = ["logout", "save", "preview", "approve", "publish", "rollback"];
function lock() {
  epoch += 1;
  session = null;
  controls.forEach(id => $(id).disabled = true);
  for (const id of ["attempts", "audit", "previewText"]) $(id).textContent = "Not loaded.";
  for (const id of ["minimum", "expiry", "hindi", "english", "draftId", "rollbackRevision"]) $(id).value = "";
  $("base").value = "0"; $("icon").value = "leaf";
}
async function api(path, body) {
  const requestEpoch = epoch;
  const headers = {};
  if (body !== undefined) { headers["Content-Type"] = "application/json"; headers["X-CSRF-Token"] = session?.csrf || ""; }
  const response = await fetch(`/admin/v1/${path}`, {method: body === undefined ? "GET" : "POST", headers,
    credentials: "same-origin", cache: "no-store", body: body === undefined ? undefined : JSON.stringify(body)});
  const result = await response.json();
  if (requestEpoch !== epoch) throw new Error("STALE_REQUEST");
  if (!response.ok) { if ([401, 403].includes(response.status)) lock(); throw new Error(result.error || "Request failed"); }
  return result;
}
function showError(error) { if (error.message === "STALE_REQUEST") return; $("status").textContent = `${error.message}. No change has been confirmed. Refresh the session or ask the staging administrator.`; }
async function refresh() {
  lock();
  try {
    session = await api("session");
    $("status").textContent = `Verified ${session.role} session · local in-memory mode · expires ${new Date(session.expiresAt * 1000).toLocaleString()}`;
    $("logout").disabled = false;
    $("save").disabled = !["owner", "editor"].includes(session.role);
    $("preview").disabled = !["owner", "editor", "reviewer"].includes(session.role);
    $("approve").disabled = session.role !== "reviewer";
    $("publish").disabled = $("rollback").disabled = session.role !== "owner";
    $("attempts").textContent = session.role === "owner" ? JSON.stringify(await api("ai/observations"), null, 2) : "Owner-only diagnostics.";
    $("audit").textContent = ["owner", "reviewer"].includes(session.role) ? JSON.stringify(await api("config/audit"), null, 2) : "Owner/reviewer audit only.";
  } catch (error) { showError(error); }
}
function num(id) { const n = Number($(id).value); if (!$(id).value || !Number.isSafeInteger(n)) throw new Error("Enter an integer"); return n; }
function expiry() { const value = Date.parse(`${$("expiry").value}Z`) / 1000; if (!Number.isSafeInteger(value)) throw new Error("Choose a UTC expiry"); return value; }
$("refresh").onclick = refresh;
$("logout").onclick = async () => { try { await api("logout", {}); lock(); $("status").textContent = "Signed out. Session revoked."; } catch (e) { showError(e); } };
$("draft").onsubmit = async event => { event.preventDefault(); try {
  const draft = await api("config/drafts", {baseRevision: num("base"), configuration: {schemaVersion: 1,
    minClientVersion: num("minimum"), expiresAt: expiry(), toolOrder: ["weather", "scan", "markets", "crops", "schemes", "expenses", "map", "help"],
    banner: {hi: $("hindi").value, en: $("english").value}, icon: $("icon").value}});
  $("draftId").value = draft.draftId; $("status").textContent = `Draft ${draft.draftId} saved locally. Not published.`;
} catch (e) { showError(e); } };
$("preview").onclick = async () => { try { const id = num("draftId"); $("previewText").textContent = JSON.stringify({hi: await api(`config/drafts/${id}/preview?locale=hi`), en: await api(`config/drafts/${id}/preview?locale=en`)}, null, 2); } catch (e) { showError(e); } };
for (const action of ["approve", "publish"]) $(action).onclick = async () => { try {
  const id = num("draftId"); if (!window.confirm(`${action} draft ${id} in local staging?`)) return;
  const result = await api(`config/drafts/${id}/${action}`, {}); $("status").textContent = JSON.stringify(result);
  if (result.configVersion) $("base").value = result.configVersion;
} catch (e) { showError(e); } };
$("rollback").onclick = async () => { try {
  if (!window.confirm("Create a rollback revision in local staging?")) return;
  const result = await api("config/rollback", {revision: num("rollbackRevision"), expectedCurrent: num("base"), expiresAt: expiry()});
  $("base").value = result.configVersion; $("status").textContent = `Rolled back as revision ${result.configVersion}.`;
} catch (e) { showError(e); } };
refresh();
