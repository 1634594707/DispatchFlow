#!/usr/bin/env python3
"""P0-01：把"当前路网 + 围栏 + 受理参数"固化成一份可复跑的基线记录。

为什么要有这个脚本：路线图 P0-01 的验收条件是「用相同输入复现测算结果，报告明确围栏面积、
几何覆盖面积和已核验取送组合各自的统计口径」。手工贴一遍命令跑出来的数字没法证明
"同一份输入"，也没法回答半年后"这份报告算的是哪版种子"。所以把**输入摘要 → 参数 →
产物**三件套一次写进同一个 JSON：换任何一份种子，sha256 就变，复跑结果对不上时先查输入。

口径纪律（三个面积不是一回事，报告里不许混用）：
  · **围栏面积**（polygon_km2）= 发布的多边形环按鞋带公式算的面积。环是简化过的外沿，
    内部空洞**不描**，所以它大于车辆真能去的地方。
  · **几何覆盖面积**（measured_area_km2）= 围栏内 + R 米内吸得到最大强连通分量节点的
    栅格格数 × 格面积。这是脚本量的那一个，也是报告对外引用的那一个。
  · **已核验取送组合**（door_pairs）= 逐对门点按有向图查可达。**本脚本不算这个**：
    它需要现场核验过的门点，P0-02 的台账给输入。三者分母不同，不可相加、不可互相替代。

复跑（仓库根目录，任选其一）：
    python -B scripts/geo/service_area_from_snapping.py --radii 250 --converge-check
    python -B scripts/geo/service_area_baseline.py            # 顺带写 reports/service-area-baseline-<date>.json

本脚本不重写测算逻辑，直接 import 上面那支脚本的函数 —— 两处各写一套迟早会各说一套。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import re
import sys
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import numpy as np  # noqa: E402

import service_area_from_snapping as S  # noqa: E402

REPO = Path(__file__).resolve().parents[2]

# 输入的四个角色：前两个定义"车能走哪儿"，第三个定义"可派单围栏"，第四个是发布产物本身
INPUTS = [
    ("back/sql/seed/park_road_network.sql", "road-network-seed"),
    ("back/sql/seed/park_amap_terminal_links.sql", "amap-terminal-link-seed"),
    ("back/sql/seed/park_geo.sql", "park-geo-seed（基地登记坐标、旧手描围栏）"),
    ("back/sql/seed/park_service_area.sql", "published-fence-seed（发布的可派单围栏）"),
    ("deploy/data-packs/park-default/manifest.json", "deploy-data-pack-manifest"),
    ("deploy/data-packs/park-default/park-default.sql", "deploy-data-pack-sql"),
]

YML = REPO / "back/fsd-bootstrap/src/main/resources/application.yml"
PARK_PROPS = REPO / "back/fsd-dispatch/src/main/java/com/fsd/dispatch/config/ParkPilotProperties.java"
MANIFEST = REPO / "deploy/data-packs/park-default/manifest.json"

# 数据包抬头（park_service_area.sql 第 3 行）与 2026-09-25 围栏扩界记录里的历史值。
# 只用于"追溯差异"，**不是**当前口径；报告里必须成对出现"记载值 / 本次复算值"。
RECORDED = {
    "measured_area_km2": 50.08,
    "polygon_km2": 57.71,
    "source": "back/sql/seed/park_service_area.sql 抬头 + docs/DispatchFlow_演示与配置优化任务路线图_2026-09-25.md §15.1",
}


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def yml_value(text: str, key: str) -> str | None:
    """取 `key: ${ENV:default}` 里的默认值。只读我们真要写进清单的那几个键，
    不为了这件事引入 YAML 依赖（脚本要在没装 pyyaml 的机器上也能跑）。"""
    m = re.search(rf"^\s*{re.escape(key)}:\s*(?P<v>.+)$", text, re.MULTILINE)
    if not m:
        return None
    raw = m.group("v").split("#")[0].strip()
    env = re.fullmatch(r"\$\{[A-Z0-9_]+:(?P<d>[^}]*)\}", raw)
    return (env.group("d") if env else raw).strip()


def published_ring() -> tuple[list[list[float]], float]:
    """发布围栏环 + 它自己的鞋带面积（km²）。环取自 seed，不是本脚本重算的那个 ——
    重算环只能证明"今天重新生成会得到什么"，证明不了"线上那份是多少"。"""
    text = S.read(S.SERVICE_AREA_SEED)
    m = re.search(r"'PARK-ZONE-SVC-01'.*?'(\[\[.*?\]\])'", text, re.DOTALL)
    if not m:
        raise SystemExit("park_service_area.sql 里找不到 PARK-ZONE-SVC-01 的环")
    ring = json.loads(m.group(1))
    x = np.array([p[0] for p in ring])
    y = np.array([p[1] for p in ring])
    m_lng = S.M_PER_DEG_LAT * math.cos(math.radians(float(y.mean())))
    a = 0.5 * abs(float(np.dot(x, np.roll(y, -1)) - np.dot(y, np.roll(x, -1))))
    return ring, a * m_lng * S.M_PER_DEG_LAT / 1e6


def graph_version(nodes: int, edges: int) -> str:
    """与 `ParkRoutePlannerServiceImpl.versionOf()` 同格式。
    ⚠ 那个版本的 edges 是**邻接表元素总数**（有向边数），不是路段行数；
      拿路段行数去对会差一倍，看起来像"线上图和我们算的不是一张"。"""
    return f"nodes={nodes},edges={edges}"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--radius", type=float, default=250.0)
    ap.add_argument("--step", type=float, default=50.0)
    ap.add_argument("--out", type=Path,
                    default=REPO / f"reports/service-area-baseline-{datetime.now().strftime('%Y-%m-%d')}.json")
    args = ap.parse_args()

    texts = [S.read(S.NETWORK_SEED), S.read(S.LINKS_SEED)]
    nodes = S.load_nodes(texts)
    edges = S.load_edges(texts)
    scc = S.largest_scc(nodes, edges)
    fences = S.active_fences()
    if not nodes or not scc or not fences:
        print("[ERROR] 节点/强连通分量/围栏解析为空 —— 先怀疑解析，不要接受 0 km² 这个结论")
        return 1

    polys = [p for _, p in fences]
    origin = nodes[scc[0]]
    lat0 = float(np.mean([p[:, 1].mean() for p in polys]))
    m_lng = S.M_PER_DEG_LAT * math.cos(math.radians(lat0))
    m_lat = S.M_PER_DEG_LAT
    node_xy = np.array([[(lng - origin[0]) * m_lng, (lat - origin[1]) * m_lat]
                        for lng, lat in (nodes[n] for n in scc)])
    from scipy.spatial import cKDTree
    tree = cKDTree(node_xy)

    area, ratio, mask, affine = S.coverage(polys, tree, origin, m_lng, m_lat, args.radius, args.step)
    area_half, _, _, _ = S.coverage(polys, tree, origin, m_lng, m_lat, args.radius, args.step / 2.0)
    # 重算环：只用来回答"今天重新生成会不会和发布的一致"，不参与对外面积
    lng_min, lat_min, dlng, dlat = affine
    rings = S.boundary_rings(S.boundary_edges(mask))
    regen = None
    for ring in rings:
        geo = [[lng_min + c * dlng, lat_min + r * dlat] for c, r in ring]
        simple = S.simplify(geo, 120.0 / m_lng)
        cx = float(np.mean([p[0] for p in simple]))
        cy = float(np.mean([p[1] for p in simple]))
        row_i, col_j = round((cy - lat_min) / dlat), round((cx - lng_min) / dlng)
        covered = (0 <= row_i < mask.shape[0] and 0 <= col_j < mask.shape[1]
                   and bool(mask[row_i, col_j]))
        if covered and len(simple) >= 4:
            x = np.array([p[0] for p in simple])
            y = np.array([p[1] for p in simple])
            a = 0.5 * abs(float(np.dot(x, np.roll(y, -1)) - np.dot(y, np.roll(x, -1))))
            regen = {"vertices": len(simple), "polygon_km2": round(a * m_lng * m_lat / 1e6, 2)}
            break

    ring, ring_km2 = published_ring()
    manifest = json.loads(MANIFEST.read_text(encoding="utf-8")) if MANIFEST.exists() else {}
    pack_file = REPO / "deploy/data-packs/park-default" / manifest.get("file", "park-default.sql")
    pack_ok = pack_file.exists() and sha256(pack_file) == manifest.get("sha256")

    yml = YML.read_text(encoding="utf-8") if YML.exists() else ""
    props = PARK_PROPS.read_text(encoding="utf-8") if PARK_PROPS.exists() else ""
    snap_default = re.search(r"orderSnapMeters\s*=\s*([\d.]+)D", props)
    config = {
        "order_snap_meters": {
            "value": float(snap_default.group(1)) if snap_default else None,
            "source": "ParkPilotProperties.GeoConfig.orderSnapMeters 默认值；application.yml 未覆盖",
        },
        "fence_scope": {
            "value": "status=ACTIVE 且 fence_code LIKE 'PARK-ZONE-%'",
            "source": "ParkGeofenceServiceImpl.isDispatchable()",
        },
        "route_plan_a_star_enabled": yml_value(yml, "a-star-enabled"),
        "route_plan_a_star_weight": yml_value(yml, "a-star-weight"),
        "route_plan_graph_cache_ttl_ms": yml_value(yml, "graph-cache-ttl-ms"),
        "geo_anchor": [yml_value(yml, "anchor-lng"), yml_value(yml, "anchor-lat")],
        "geo_canvas_m": [yml_value(yml, "park-width-meters"), yml_value(yml, "park-height-meters")],
    }

    payload = {
        "task": "P0-01",
        "generated_at": datetime.now(timezone.utc).astimezone().isoformat(timespec="seconds"),
        "generator": {
            "script": "scripts/geo/service_area_baseline.py",
            "script_sha256": sha256(Path(__file__)),
            "measure_script": "scripts/geo/service_area_from_snapping.py",
            "measure_script_sha256": sha256(REPO / "scripts/geo/service_area_from_snapping.py"),
            "python": sys.version.split()[0],
            "numpy": np.__version__,
        },
        "inputs": [
            {"role": role, "path": rel,
             "bytes": (REPO / rel).stat().st_size if (REPO / rel).exists() else None,
             "sha256": sha256(REPO / rel) if (REPO / rel).exists() else None}
            for rel, role in INPUTS
        ],
        "graph": {
            "nodes": len(nodes),
            "directed_edges": len(edges),
            "scc_nodes": len(scc),
            "version_string": graph_version(len(nodes), len(edges)),
            "version_source": "ParkRoutePlannerServiceImpl.versionOf()（nodes=节点数,edges=有向边数）",
        },
        "fences": [
            {"code": code,
             "vertices": int(len(p)),
             "polygon_km2": round(_shoelace(p, m_lng, m_lat), 2)}
            for code, p in fences
        ],
        "measurement": {
            "radius_m": args.radius,
            "step_m": args.step,
            "scope": "fence",
            "measured_area_km2": round(area, 2),
            "share_of_fence_pct": round(ratio * 100, 1),
            "area_at_half_step_km2": round(area_half, 2),
            "step_sensitivity_pct": round(100 * (area_half - area) / area, 2) if area else None,
        },
        "published_fence": {
            "code": "PARK-ZONE-SVC-01",
            "vertices": len(ring),
            "polygon_km2": round(ring_km2, 2),
            "regenerated_today": regen,
            "matches_regenerated": regen is not None and regen["vertices"] == len(ring),
        },
        "data_pack": {
            "pack": manifest.get("pack"),
            "version": manifest.get("version"),
            "schema_version": manifest.get("schemaVersion"),
            "generated_at": manifest.get("generatedAt"),
            "sha256_matches_manifest": pack_ok,
        },
        "config": config,
        "recorded_claim": RECORDED,
        "delta_vs_recorded": {
            "measured_area_km2": round(area - RECORDED["measured_area_km2"], 2),
            "polygon_km2": round(ring_km2 - RECORDED["polygon_km2"], 2),
        },
    }

    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    print(f"图 {payload['graph']['version_string']}（强连通分量 {len(scc)} 节点）")
    print(f"围栏 {len(fences)} 片；发布环 {len(ring)} 顶点 / {ring_km2:.2f} km²")
    print(f"覆盖 R={args.radius:g} m → {area:.2f} km²（占围栏 {ratio * 100:.1f}%，"
          f"半步长 {area_half:.2f} km²，敏感性 {payload['measurement']['step_sensitivity_pct']}%）")
    print(f"数据包 {manifest.get('pack')} v{manifest.get('version')} 摘要一致={pack_ok}")
    print(f"写出 {_rel(args.out)}")
    return 0


def _rel(path: Path) -> str:
    """打印用相对路径。传进来的可能是相对路径（`--out tmp/x.json`），
    直接 `relative_to(REPO)` 会抛 ValueError —— 写完盘再崩，最容易被误读成"没写成"。"""
    try:
        return str(Path(path).resolve().relative_to(REPO))
    except ValueError:
        return str(path)


def _shoelace(ring: np.ndarray, m_lng: float, m_lat: float) -> float:
    x, y = ring[:, 0], ring[:, 1]
    a = 0.5 * abs(float(np.dot(x, np.roll(y, -1)) - np.dot(y, np.roll(x, -1))))
    return a * m_lng * m_lat / 1e6


if __name__ == "__main__":
    sys.exit(main())
