# 只装 SQL 与数据包的镜像：seed Job 的载体（FROM mysql:8.4 顺带把 mysql 客户端带进去）。
# 为什么不改用 ConfigMap 挂数据包：park-default.sql 实测 2.6 MB（单份合并后的园区当前态），
# 而 etcd 对单个 ConfigMap 对象的默认上限是 1 MiB —— apply 会直接失败。
# 构建上下文是仓库根（run-perf.sh 传入 $REPO_ROOT），因此这里用仓库相对路径。
FROM mysql:8.4

COPY back/sql/ /sql/
COPY deploy/data-packs/ /packs/
