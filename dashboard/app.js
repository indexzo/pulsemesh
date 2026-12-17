const API_BASE = "http://localhost:8080";
const integrityHistory = [];
let demoMode = false;
let demoState = {
  uptimeSec: 1,
  validPackets: 0,
  droppedPackets: 0,
  chaosMode: false,
  nodes: {},
  events: []
};

const chaosBtn = document.getElementById("chaosBtn");
const modeBadge = document.getElementById("modeBadge");
const statusDot = document.getElementById("statusDot");

chaosBtn.addEventListener("click", async () => {
  if (!demoMode) {
    try {
      const res = await fetch(`${API_BASE}/api/chaos`, { method: "POST" });
      const data = await res.json();
      updateChaosButton(data.chaosMode);
    } catch {
      demoState.chaosMode = !demoState.chaosMode;
      updateChaosButton(demoState.chaosMode);
    }
  } else {
    demoState.chaosMode = !demoState.chaosMode;
    updateChaosButton(demoState.chaosMode);
  }
});

function updateChaosButton(enabled) {
  chaosBtn.textContent = `Chaos Mode: ${enabled ? "ON" : "OFF"}`;
  chaosBtn.classList.toggle("active", enabled);
}

function generateDemoTick() {
  demoState.uptimeSec += 1;
  const templates = [
    { nodeId: "DEMO-TEMP-01", metric: "TEMP", val: `${(23 + Math.random() * 6).toFixed(1)}C` },
    { nodeId: "DEMO-AQI-02", metric: "AQI", val: `${Math.floor(40 + Math.random() * 45)}` },
    { nodeId: "DEMO-ROUTER-03", metric: "CPU_LOAD", val: `${(18 + Math.random() * 55).toFixed(1)}%` }
  ];
  const item = templates[demoState.uptimeSec % templates.length];
  const now = new Date().toTimeString().split(" ")[0];
  const epoch = Math.floor(Date.now() / 1000);
  const dropChance = demoState.chaosMode ? 0.45 : 0.15;
  const isDropped = Math.random() < dropChance;
  const checksum = String((epoch * 17) % 10000).padStart(4, "0");
  const raw = `${item.nodeId}|${epoch}|${item.metric}|${item.val}|${isDropped ? "9999" : checksum}`;

  if (isDropped) {
    demoState.droppedPackets += 1;
  } else {
    demoState.validPackets += 1;
    demoState.nodes[item.nodeId] = {
      nodeId: item.nodeId,
      metric: item.metric,
      value: item.val,
      updatedAt: now
    };
  }

  demoState.events.unshift({
    time: now,
    nodeId: item.nodeId,
    metric: item.metric,
    value: item.val,
    status: isDropped ? "DROPPED" : "VALID",
    raw
  });
  if (demoState.events.length > 15) demoState.events.pop();

  return {
    uptimeSec: demoState.uptimeSec,
    validPackets: demoState.validPackets,
    droppedPackets: demoState.droppedPackets,
    chaosMode: demoState.chaosMode,
    nodes: Object.values(demoState.nodes),
    events: demoState.events
  };
}

function renderDashboard(data) {
  const total = data.validPackets + data.droppedPackets;
  const integrity = total === 0 ? 100 : (data.validPackets / total) * 100;

  document.getElementById("validCount").textContent = data.validPackets;
  document.getElementById("droppedCount").textContent = data.droppedPackets;
  document.getElementById("integrityRate").textContent = `${integrity.toFixed(1)}%`;
  document.getElementById("uptimeVal").textContent = `${data.uptimeSec}s`;
  updateChaosButton(data.chaosMode);

  integrityHistory.push(integrity);
  if (integrityHistory.length > 20) integrityHistory.shift();
  drawChart();

  const nodeList = document.getElementById("nodeList");
  if (data.nodes && data.nodes.length > 0) {
    nodeList.innerHTML = data.nodes
      .map(
        (n) => `
        <div class="node-item">
          <div>
            <div class="node-name">${n.nodeId}</div>
            <div class="node-meta">${n.metric} • Updated ${n.updatedAt}</div>
          </div>
          <div class="node-val">${n.value}</div>
        </div>`
      )
      .join("");
  }

  const tbody = document.getElementById("packetTableBody");
  if (data.events && data.events.length > 0) {
    tbody.innerHTML = data.events
      .map((e) => {
        const cls = e.status === "VALID" ? "valid" : "dropped";
        return `
          <tr>
            <td>${e.time}</td>
            <td>${e.nodeId}</td>
            <td>${e.metric}</td>
            <td>${e.value}</td>
            <td><span class="pill ${cls}">${e.status}</span></td>
            <td class="mono">${e.raw}</td>
          </tr>`;
      })
      .join("");
  }
}

function drawChart() {
  const canvas = document.getElementById("telemetryChart");
  const ctx = canvas.getContext("2d");
  const w = canvas.width;
  const h = canvas.height;
  ctx.clearRect(0, 0, w, h);

  ctx.strokeStyle = "#1f2937";
  ctx.lineWidth = 1;
  for (let i = 1; i <= 3; i++) {
    const y = (h / 4) * i;
    ctx.beginPath();
    ctx.moveTo(0, y);
    ctx.lineTo(w, y);
    ctx.stroke();
  }

  if (integrityHistory.length < 2) return;

  ctx.strokeStyle = "#38bdf8";
  ctx.lineWidth = 2.5;
  ctx.beginPath();

  integrityHistory.forEach((val, idx) => {
    const x = (idx / 19) * (w - 30) + 15;
    const y = h - 18 - (val / 100) * (h - 36);
    if (idx === 0) ctx.moveTo(x, y);
    else ctx.lineTo(x, y);
  });
  ctx.stroke();
}

async function pollTelemetry() {
  try {
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 700);
    const res = await fetch(`${API_BASE}/api/metrics`, { signal: controller.signal });
    clearTimeout(timeout);

    if (!res.ok) throw new Error("API offline");
    const data = await res.json();
    demoMode = false;
    modeBadge.textContent = "LIVE: JAVA GATEWAY :8080";
    statusDot.classList.remove("demo");
    renderDashboard(data);
  } catch {
    demoMode = true;
    modeBadge.textContent = "DEMO MODE: BROWSER SIMULATOR";
    statusDot.classList.add("demo");
    renderDashboard(generateDemoTick());
  }
}

pollTelemetry();
setInterval(pollTelemetry, 1000);