# 仿真实验台报告

档位 **M** —— 本节任何数字都不得与其他档混用（§1.3）。

## 场景配置

```
Config[tier=M, roadGraphVersion=osm-expanded-2026-09-21/91n-113e-24354m, vehicles=20, ordersPerHour=56, horizonMinutes=120, repeats=12, seed=20260921, minAssignableSoc=30, returnToChargeSoc=20, chargeCompleteSoc=90, chargeTiming=OPPORTUNISTIC, matchStrategy=SEQUENTIAL_GREEDY, matchWindowTicks=1, pressureWindowTicks=20, pressureDeferOrders=3, fullSoc=100, busyDrainMetersPerPercent=1800.0, detourFactor=1.481, avgSpeedKmh=17.84, serviceSeconds=474, chargeSeconds=7200, chargeSlots=6, parkWidthM=1613.0, parkHeightM=500.0, demand=Demand[pickups=[], dropoffs=[], skew=0.0], arrival=ArrivalProfile[peakStartHour=0, peakEndHour=0, multiplier=1.0], idleRepositionMinutes=0, repositionSocFloor=40.0, chargeLayout=[], pileChoice=NEAREST_FREE, chargeCurve=ChargeCurve[kneeSoc=1.7976931348623157E308, taperDivisor=1.0]]
```

## 指标（12 次重复，95% 置信区间）

| 指标 | 均值 | 95% CI | 标准差 | n |
| --- | --- | --- | --- | --- |
| completed_orders | 99.67 | 96.29 .. 103.04 | 5.31 | 12 |
| completion_rate | 0.89 | 0.86 .. 0.93 | 0.05 | 12 |
| completion_mean_s | 750.75 | 739.89 .. 761.61 | 17.10 | 12 |
| completion_p95_s | 1016.26 | 988.52 .. 1044.00 | 43.66 | 12 |
| pickup_wait_mean_s | 0.00 | 0.00 .. 0.00 | 0.00 | 12 |
| avg_pickup_distance_m | 505.47 | 468.39 .. 542.56 | 58.37 | 12 |
| relocations | 0.00 | 0.00 .. 0.00 | 0.00 | 12 |
| total_distance_m | 136913.58 | 128359.91 .. 145467.25 | 13462.42 | 12 |
| deadhead_share | 0.37 | 0.35 .. 0.38 | 0.03 | 12 |
| charge_sessions | 11.75 | 11.14 .. 12.36 | 0.97 | 12 |
| charge_queue_s | 0.00 | 0.00 .. 0.00 | 0.00 | 12 |
| charge_blocked_car_min | 380.88 | 343.48 .. 418.27 | 58.86 | 12 |
| charge_travel_m_session | 0.00 | 0.00 .. 0.00 | 0.00 | 12 |
| pile_session_spread | 0.00 | 0.00 .. 0.00 | 0.00 | 12 |
| candidates_per_decision | 4.32 | 3.82 .. 4.82 | 0.79 | 12 |
| hindsight_distance_served_m | 102880.31 | 97699.19 .. 108061.43 | 8154.44 | 12 |
| regret_vs_hindsight | 0.33 | 0.30 .. 0.36 | 0.05 | 12 |
| pickup_wait_p50_s | 0.00 | 0.00 .. 0.00 | 0.00 | 12 |
| pickup_wait_p95_s | 0.00 | 0.00 .. 0.00 | 0.00 | 12 |
| low_soc_fail_rate | 0.00 | 0.00 .. 0.00 | 0.00 | 12 |
| decision_agreement | 1.00 | 1.00 .. 1.00 | 0.00 | 12 |
| decision_regret_mean | 0.00 | 0.00 .. 0.00 | 0.00 | 12 |
| challenger_fallbacks | 0.00 | 0.00 .. 0.00 | 0.00 | 12 |

## 派单失败原因分布（每次运行的平均次数，§5 第 3 条）

| 原因 | 平均次数/次运行 |
| --- | --- |
| MATCH_LOST | 2.25 |
| NO_VEHICLE | 10.08 |

## 假设声明（§5 要求随结果一起给出）

- 距离 = 直线欧氏距离 × detourFactor。**detourFactor 已从假设转实测**：对旧图（roadGraphVersion=osm-expanded-2026-09-21，91 节点，现存 data/backup/park_road_network.pre-corridor.sql）最大连通分量的 5486 个可通行点对跑最短路/直线距离，均值 1.481、中位 1.374、P90 1.946（`scripts/geo/osm_to_road_graph.py::detour_factor`，统计写在**那版** seed 头部）。取均值 1.481，§1.1 原假设 1.3 相当于中位数。**东界扩围后现行 seed 头部（back/sql/seed/park_road_network.sql）是 1.416，与本表常数不同源**：产能引用须带旧图口径限定，换 1.416 属口径变更（§7.7 须先裁定）
- 均速 avgSpeedKmh = 17.84 —— 本表输入常数（mTier Config 钉死），出处是旧图（osm-expanded-2026-09-21）seed 头部的 speed_weighted_avg_kmh（按边长加权的限速均值）：裁掉提取框外的路之后从 16.42 升到 17.84 —— 框外多是低速 service 路。**现行 seed 头部是 18.73，与本表常数不同源**：产能引用须带旧图口径限定，换 18.73 属产能口径变更（§7.7 禁随手重跑，须先裁定）。仍是单一常数，不分路段等级
- 场景范围 1613 × 500 m = **现役**派单围栏的外接框（§0.1 实测）。这不是 §1.12 的规划范围（近场 L1 2.19 km² + 三条干线走廊 ≈11.0 km²）：原述的"M 档目标范围 1.35 km²"已作废（实测并集只有 0.992 km²，§13.71），而 L1/干线的点位要等走廊 OSM 重提取 + 吸附后才能进库，**届时必须重跑本表**（§1.12 落地顺序第④步）
- 服务时长固定 serviceSeconds（取 §0.2 实测装货 210 s + 卸货 264 s 之和 474 s），不含排队与人工干预
- 能耗 busyDrainMetersPerPercent = **1,800 m/1% SOC**（= 真车新石器 L4 满载 ≈180 km ÷ 100%，本人于 2026-09-23 提供的规格，与 FleetEnergyProperties 默认值一致）。**旧默认 150 m/1%（满电 15 km）低 12 倍，是 §13.72 撤掉那批产能/桩数结论的根因**；180 km 本身是"满载"保守值（标称 200 km ⇒ 2,000 m/1%），没扣温度与载重折损，所以它是**规格折算不是标定**，扰动带见 energy-sensitivity 那张扫描表
- 充电时长 chargeSeconds = **7,200 s / 次**（真车一次约 2 h，本人提供）。字段语义是"补满一个 SOC 工作带（20→90，70 个点）"的时长，把整笔 2 h 摊给这 70 个点 —— 这是 §1.1-b 的保守折算口径，比"按 0→100 比例折算（5,040 s）"悲观 30%。真车充电曲线无实测数据（§0.2），**假设，非标定**；库里 PARK-CHG-01 的 avg_service_seconds 仍是仿真时代的 1,800 s，两套口径并存的收口挂在 §10.2 第 3 问
- 充电线性（默认）：一次补能的时长 = chargeSeconds ×（chargeCompleteSoc 90 − 当前 SOC）/（90 − 20），充到 90% 即恢复派单（三个阈值与 FleetEnergyProperties 同值）。回桩位移**默认不计**（chargeLayout 为空 = 原地瞬间开充，历史基线口径）；给了布局就按路网单程计入空驶与耗电，车落点移到该桩位所在点
- 充电曲线形状是**情景参数不是拟合**（Config.chargeCurve）：拐点与倍率都没有真车数据支撑（§0.2：仓库里没有真车真充电记录），所以只用它做敏感性扫描并给扰动带，不得称"充电模型"。默认 LINEAR 与历史逐字相同
- 补能点位只有 5 个站址是实测坐标（t_station GCJ 换米）。**库里 6 根桩 CP1..CP6 全挂在 PARK-CHG-01 上且六个车位坐标逐字相同**，所以"选近桩"在现役设施下无从谈起 —— spreadSixOverFiveStations 那一臂是 §1.8 的情景假设（把同样 6 根桩摊到 5 个站址），不是现状；桩位在各点间的 2/1/1/1/1 分配同样是假设
- 补能时机用三档策略枚举（Config.chargeTiming），语义逐条对齐生产：NEVER = 只在必充阈值以下回桩；OPPORTUNISTIC = 现状 idleChargeWhenNoDemand=true（本 tick 无落空单就顺势补、只抢空桩不排队）；DEFER_UNDER_PRESSURE = 错峰推迟（近 pressureWindowTicks 个 tick 累计落单数达到 pressureDeferOrders 时连顺势补也推迟，但必充档不推迟 —— 同 shouldDeferReturnToCharge 的安全兜底）。注意：真实链路的高峰信号是 t_energy_forecast.pressure_p95 而不是 peak mode（§7.2 实测 peak cron 为 NULL）
- 不做路口冲突/MAPF：本实验台比较的是选车策略的相对差异，不是通行能力
- 事后基线只是**下界**：对每一笔被接下的单，取全车队（含繁忙车、不看 SOC 与占用）最近车辆的直线接驾距离 + 同样的载货段。它比实际里程必然偏小，所以 regret 偏乐观，不能当"最优解"引用
- 车辆位置在派单瞬间即改为卸货点。候选车本来就只从空闲车里选，所以这不影响选车距离，只会让事后下界更乐观（已并入上一条）
- §5 第 3 条列的"SOC 抛锚次数"在本模型里**恒为 0，且是构造性的**：全链路 SOC 前置检查（沿用生产的 canCompleteTaskWithSoc 语义）不允许接一趟跑不完的单，所以"跑到一半没电"不可观测。可观测的替代信号是 LOW_SOC 落单次数与"补能被桩位挡住"的车·分钟，两者都已导出
- 所有数字都必须带档位标签（S/M/L）；跨档引用即为违规（§1.3）
- 灰度实验的分桶键 = 单 id 字符串，桶函数 = core.GrayBuckets（生产 Router 委托的同一份实现，同一单重放必落同一侧，不引随机数）。压力项是**每台候选各自**的：取离它最近的取货站（它此刻所属站区）的在线计数（pressureWindowTicks 窗口内落单数 / pressureDeferOrders，封顶 1），对应生产『车辆目标/所属站点的预测压力』——把车从高压力站区拉走的候选被惩罚；它是 t_energy_forecast 的在线代理而非预测表本身。UNIFORM 需求（无站点）恒 0 ⇒ FORECAST 与 RULE 逐位相同（构造保证的回退基线）。regret 用在位标尺量，与生产 Router 同口径；挑战者抛错自动回落在位并计数，本单不丢
