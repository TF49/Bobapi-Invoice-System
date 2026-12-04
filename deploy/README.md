# Bobapi Invoice System 离线部署包使用说明

本目录用于在目标服务器上快速离线部署 Bobapi 发票管理系统。

## 部署清单

将以下文件复制到目标服务器的同一目录中：
- `invoice-backend.tar`（后端 Docker 镜像离线包）
- `invoice-frontend.tar`（前端 Docker 镜像离线包）
- `docker-compose.yml`（或项目根目录的 `docker-compose.deploy.yml`）
- `.env`（可根据 `.env.example` 复制并修改）

> **不在部署包内**：服务器上的 `docker-compose.override.yml`（MySQL 内存优化、时区、关闭端口映射）由服务器单独维护，
> 部署时**不要上传、不要覆盖、不要删除**。`docker compose` 会自动合并同目录下的 override 文件。
> 仓库里的留档副本在 `deploy/server/docker-compose.override.yml`，仅供比对。
> 不要在 `docker-compose.yml` / `docker-compose.deploy.yml` 里给 mysql 加 `command`——override 的 `command` 会整体替换主文件的。

## 部署步骤

### 1. 导入镜像
```bash
docker load -i invoice-backend.tar
docker load -i invoice-frontend.tar
```

### 2. 准备环境变量
```bash
cp .env.example .env
# 可编辑 .env 修改数据库密码、JWT 密钥以及 AI_API_KEY
```

### 3. 启动所有服务
```bash
docker compose up -d
```

> **从旧版本升级**：compose 为 `invoice-network` 固定了子网 `172.16.238.0/24`，并给前端 Nginx 分配固定 IP
> `172.16.238.10`（后端只信任该地址发来的 `X-Forwarded-For`）。已有网络无法原地修改，升级时请先执行
> `docker compose down` 再 `docker compose up -d`（不要加 `-v`，数据卷会保留）。
> 若该子网与服务器已有网段冲突，修改 compose 中的 `subnet`、`gateway`、frontend 的 `ipv4_address`，
> 并把 `.env` 中的 `TRUSTED_PROXIES` 改成新的前端 IP 和网关 IP。

> **本版本（2026-12-04，数量/单价支持 + AI 全字段识别 + 接口补齐）**——含数据库迁移 V40（仅新增两个可空列，建议照常先备份）：
> `docker exec invoice-mysql mysqldump -uroot -p<密码> invoice_system > backup-$(date +%F).sql`
> 1. 开票表单、管理员编辑、Excel 导入/导出及 OpenAPI 全链路新增成对选填字段 **`quantity`（数量，正整数 ≥ 1）** 与 **`unitPrice`（单价，最多 2 位小数 ≥ 0.01）**：均留空时手填金额；填任一项时另一项必填，金额自动计算并严格校验 `amount == unitPrice × quantity`。原有表示发票张数的表单项文案更名为「开票张数」。
> 2. AI 智能识别（提取 + 二次核查）扩展支持 `specification`（规格型号）、`unit`（单位）、`quantity`（数量）、`unitPrice`（单价）、`invoiceCategory`（普票/专票）、`sellerCompany`（普通/科技主体）、`taxRate`（税率，遵循主体+票种可选范围）、`remark`（备注），`invoiceType` 仍遵循 8 类白名单。
> 3. 后端启动时 Flyway 自动执行 V40：`invoice` 表新增可空列 `quantity`、`unit_price`，不改动已有历史数据。
> 4. compose 文件新增透传 `AI_API_URL` 环境变量，并补齐 OpenAPI 批量接口 `/api/open/v1/invoices/batch` 的 512KB 请求体前置校验；替换两个镜像 tar 与 `docker-compose.yml` 后执行 `docker compose up -d` 即可（无需 `docker compose down`），部署后请到「接口文档」页上传最新 OPENAPI.md。

> **上一版本（2026-12-01，科技公司专票税率收窄）**：科技公司专票可选税率由 1%~13% 收窄为仅 **1%、3%**（扣除费率分别为 6%、8%），
> 其余组合不变。开放接口提交科技公司专票时传其他税率将返回 `40003`（「科技公司专票仅支持 1%、3%」），需通知对接方。
> 已有发票记录不变；历史科技公司专票若税率不是 1%/3%，管理员编辑时需先重新选择税率。
> 无数据库迁移、compose 文件无变化，只需替换两个镜像 tar 后 `docker compose up -d`；部署后请到「接口文档」页上传最新 OPENAPI.md。

> **同批次（2026-12-03，盖章选择公司）**——含数据库迁移 V39（仅新增一列，建议照常先备份）：
> 1. 盖章申请必须选择盖章公司，服务费按所选公司计算：成都毗朵文化传播有限公司 max(¥10, 文件金额 × 1%)（与原规则相同），
>    成都宇联山海科技有限公司 max(¥20, 文件金额 × 2%)；两家均在文件金额 ¥1,000 处由起步价切换为按比例。
> 2. 开放接口 `POST /open/v1/documents` 新增**必填**表单字段 `sealCompany`（公司全称），不传或不在范围内返回 `40011`，
>    同一 `Idempotency-Key` 换公司返回 `40903`。**需通知所有盖章对接方**，否则升级后其上传会失败。
> 3. 后端启动时 Flyway 自动执行 V39：给 `seal_document` 新增 `seal_company` 列；历史工单为空（页面显示「未指定」），服务费不变。
> 4. 管理员「盖章管理」新增盖章公司列与按公司筛选；部署后请到「接口文档」页上传最新 OPENAPI.md。
> 5. 修复用户端与管理端复制发票图片时因异步加载/转换期间页面失焦导致的剪贴板写入失败问题。
> 与上面的税率调整一起部署时，以本条为准（含 V39 迁移）。

> **上一版本（2026-11-25，扣费与充值改为人民币计价）**——**含数据迁移，升级前必须备份数据库**：
> `docker exec invoice-mysql mysqldump -uroot -p<密码> invoice_system > backup-$(date +%F).sql`
> 1. 充值 1:1 到账（不再按 3% 折算额度）；开票扣除金额 = 开票金额 × 扣除费率，扣除费率 = 税率（免税按 0%）+ 加点
>    （普通公司普票 +3%、普通公司专票 +4%、科技公司普票 +4%、科技公司专票 +5%），单张最低扣 0.01 元。
> 2. 后端启动时 Flyway 自动执行 V36：把存量发票余额、累计充值/扣除、余额流水、每张发票已扣金额、发票事件、
>    发票充值申请的到账金额统一按「原额度 × 3%」换算为人民币（四舍五入到分）；历史发票的扣除费率保持开票时的值，
>    取消 / 红冲按开票时实际扣除金额原样退还。盖章钱包本就是 1:1，不受影响。V36 不可自动回滚，出问题请用备份恢复。
> 3. 管理员修改发票时，只有金额 / 出票主体 / 票种 / 税率变化才按新规则重算扣费并多退少补。
> 4. 开放接口的 `balance`、`deductedQuota` 含义由「额度」变为「人民币」，需通知对接方（尤其按「开票金额 ≤ 余额」做预检的）。
> compose 文件无变化，备份后替换两个镜像 tar 再 `docker compose up -d`。
> 5. 盖章服务费改为按文件金额分档：服务费 = max(¥10, 文件金额 × 1%)，不足 ¥1,000 统一 ¥10，¥1,000 及以上按 1%，不设上限。
>    上传盖章文件必须填写文件金额（开放接口 `POST /open/v1/documents` 新增**必填**表单字段 `sealAmount`，不传返回 `40003`，需通知对接方）。
>    后端启动时 Flyway 自动执行 V37：给 `seal_document` 新增 `seal_amount` 列，历史工单为空、服务费保持原来的 ¥10。
> 6. 新增「接口文档」发布：管理员在「接口文档」页上传 OPENAPI.md（填写版本号与更新说明，可同时发布公告）；
>    用户在「我的余额 → OpenAPI 开发者密钥」查看 / 下载 / 查看历史版本；下游程序凭 API Key 调用
>    `GET /api/open/v1/docs/version` 与 `GET /api/open/v1/docs/openapi.md`（支持 ETag / 304）。后端启动时 Flyway 自动执行 V38 新建 `api_doc_version` 表。
>    **部署完成后请到「接口文档」页上传一次最新的 OPENAPI.md**，否则下游看到的是「尚未发布」。

> **同批次（2026-11-25，开票税率调整）**：税率改为按「出票主体 + 发票票种」限制——普通公司普票 免税/6%~13%、专票 6%~13%；科技公司普票 免税/1%~5%、专票 1%~13%；专票必须选择税率、不支持免税。已有发票记录不变（历史免税专票在管理员编辑时需先选择税率）。无数据库迁移、compose 文件无变化，只需替换两个镜像 tar 后 `docker compose up -d`。
> 注意：通过开放接口提交专票的对接方需要开始传 `taxRate`，否则返回 `40003`。

> **更早版本（2026-11-22）**：
> 1. 新增「导出开票记录」：「我的发票」与管理员「发票管理」页可按当前筛选结果勾选字段导出 Excel。仅前端改动，无数据库迁移。
> 2. compose 固定网络网关 `172.16.238.1`，后端同时信任该网关。网关属于网络本身的配置，已有网络无法原地修改，
>    旧服务器上必须替换两个镜像 tar 与 `docker-compose.yml` 后，先 `docker compose down` 再 `docker compose up -d`
>    （不要加 `-v`，数据会保留），MySQL 会随之重启，约中断半分钟。
>    新服务器首次部署会直接新建网络，无需额外操作。`.env` 中不要设置 `TRUSTED_PROXIES`，否则 compose 中的默认值不生效。

> **更早版本（新增发票类型「资料打印服务费」、科技公司税率 6% 调整为 5%）**：无数据库迁移、compose 文件无变化，
> 只需替换两个镜像 tar 后 `docker compose up -d`。

> **更早版本数据库变更（供应商分类型结算）**：后端启动时 Flyway 自动执行 V34、V35，仅给 `supplier_settlement`
> 增加列（结算通道 `seller_company` / `invoice_category`，作废信息 `voided_at` / `voided_by` / `voided_by_name` / `void_reason`），
> 不改动已有数据；历史结算记录全部归属「普通公司·普票」。升级前建议先备份数据库：
> `docker exec invoice-mysql mysqldump -uroot -p<密码> invoice_system > backup-$(date +%F).sql`
> 本版本 compose 文件无变化，只需替换两个镜像 tar 后 `docker compose up -d`。

### 4. 访问系统
- 前端入口：`http://<服务器IP>:8080`
- 后端 API：`http://<服务器IP>:9090/api`
- API 文档：`http://<服务器IP>:9090/api/doc.html`
