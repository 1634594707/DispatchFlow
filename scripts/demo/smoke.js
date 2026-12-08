"use strict";

// 一键演示的端到端冒烟：登录 → 看园区/车辆 → 坐标下单 → 派车 → 追踪。
//   node scripts/demo/smoke.js --base http://127.0.0.1:18080
// 不依赖浏览器，可在演示机或 CI 里直接跑；失败时打印响应体，避免只看到一个状态码。

const args = process.argv.slice(2);
function arg(name, fallback) {
  const index = args.indexOf(name);
  return index >= 0 && args[index + 1] ? args[index + 1] : fallback;
}

const BASE = arg("--base", "http://127.0.0.1:18080").replace(/\/$/, "");
const ADMIN_USER = arg("--user", "admin");
const ADMIN_PASSWORD = arg("--password", "admin123");
const WAIT_MS = Number(arg("--wait-ms", "90000"));

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function request(path, options = {}) {
  const response = await fetch(`${BASE}${path}`, options);
  const text = await response.text();
  let body;
  try {
    body = text ? JSON.parse(text) : null;
  } catch {
    body = text;
  }
  if (!response.ok || (body && body.success === false)) {
    throw new Error(`${options.method || "GET"} ${path} -> ${response.status}\n${text.slice(0, 800)}`);
  }
  return body;
}

async function main() {
  console.log(`[1/5] 登录 ${BASE}`);
  const login = await request("/api/admin/auth/login", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ username: ADMIN_USER, password: ADMIN_PASSWORD }),
  });
  const token = login.data.token;
  const headers = { "X-Admin-Token": token, "Content-Type": "application/json" };
  console.log("    登录成功");

  console.log("[2/5] 园区与车辆");
  const parks = await request("/api/admin/parks", { headers });
  const park = (parks.data || []).find((item) => item.parkCode === "DEFAULT") || (parks.data || [])[0];
  if (!park) throw new Error("没有可用园区");
  let vehicles = [];
  const vehicleDeadline = Date.now() + 60000;
  while (Date.now() < vehicleDeadline) {
    const response = await request(`/api/admin/park/vehicles?parkId=${park.parkId}`, { headers });
    vehicles = response.data || [];
    if (vehicles.length >= 20) break;
    await sleep(2000);
  }
  if (vehicles.length < 1) throw new Error(`园区 ${park.parkCode} 没有车辆（仿真未就绪）`);
  console.log(`    园区=${park.parkName}（${park.parkCode}） 车辆=${vehicles.length}`);

  console.log("[3/5] 取送点");
  // 空库数据包只保留 FSD-* 设施站，PARK-* 示意图站点已停用；演示按 V64 的坐标下单，
  // 不依赖某个站点编号是否存在。
  const stations = await request(`/api/admin/park/stations?parkId=${park.parkId}`, { headers });
  const pickupStation = (stations.data || []).find((item) => item.stationCode === "PARK-PICK-01");
  const dropoffStation = (stations.data || []).find((item) => item.stationCode === "PARK-DROP-01");
  const pickupPoint = pickupStation
    ? { pickupStationId: pickupStation.stationId }
    : { pickupLng: 121.074453, pickupLat: 31.960396 };
  const dropoffPoint = dropoffStation
    ? { dropoffStationId: dropoffStation.stationId }
    : { dropoffLng: 121.079762, dropoffLat: 31.963627 };
  console.log(`    模式=${pickupStation && dropoffStation ? "站点" : "坐标"}（空库默认坐标下单）`);

  console.log("[4/5] 下单");
  const idempotencyKey = `demo-smoke-${Date.now()}-${process.pid}`;
  const created = await request("/api/admin/park/orders", {
    method: "POST",
    headers,
    body: JSON.stringify({
      idempotencyKey,
      clientId: "demo-smoke-client",
      parkId: park.parkId,
      ...pickupPoint,
      ...dropoffPoint,
      priority: "NORMAL",
    }),
  });
  const orderId = created.data.orderId;
  console.log(`    订单 #${orderId} ${created.data.orderNo} 初始=${created.data.orderStatus} 车辆=${created.data.vehicleId ?? "-"}`);

  console.log("[5/5] 追踪");
  const deadline = Date.now() + WAIT_MS;
  let track;
  let lastLine = "";
  while (Date.now() < deadline) {
    track = await request(
      `/api/admin/park/track?parkId=${park.parkId}&orderId=${orderId}&recentLimit=3`,
      { headers }
    );
    const order = track.data.order;
    const line = `订单=${order.orderStatus} 任务=${order.taskStatus} 阶段=${order.runtimeStage} 车=${order.vehicleCode || "-"}`;
    if (line !== lastLine) {
      console.log(`    ${line}`);
      lastLine = line;
    }
    if (["DISPATCHED", "IN_PROGRESS", "COMPLETED"].includes(order.orderStatus)) break;
    await sleep(1500);
  }
  if (!track || !["DISPATCHED", "IN_PROGRESS", "COMPLETED"].includes(track.data.order.orderStatus)) {
    throw new Error("下单后 90 s 内没有派车/执行，追踪链路未就绪");
  }
  console.log(`PASS：登录、园区、车辆、下单、派车与追踪均可用（订单 #${orderId}）`);
}

main().catch((error) => {
  console.error(`FAIL：${error.message}`);
  process.exit(1);
});
