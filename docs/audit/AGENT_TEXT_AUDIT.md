# 代理可见文本审计

本审计只把仓库中可能被开发代理主动读取的 Markdown、技能文件和编辑器规则纳入范围。扫描范围是 `git ls-files` 的已跟踪文件，因此不会把 `node_modules`、`target`、日志或数据库内容算入上下文。可重复运行：

```bash
node scripts/audit-agent-text.mjs
node scripts/audit-agent-text.mjs docs/audit/agent-text-inventory.json
```

## 盘点结果

仓库没有已跟踪的 `AGENTS.md`、`CLAUDE.md`、`GEMINI.md`、`SKILL.md`、Cursor/Windsurf/Cline 规则或其他专用代理指令文件。已跟踪的 8 个 Markdown 文件全部是产品、API、部署、贡献或架构文档，共 99,229 字节：

| 文件 | 字节 | 类型 | 结论 |
| --- | ---: | --- | --- |
| `README.md` | 21,925 | 产品/部署说明 | 保留：面向用户，包含安装、配置和功能契约 |
| `docs/API.md` | 14,173 | API 契约 | 保留：请求、响应、错误码和限制是外部接口文档 |
| `docs/CONTRIBUTING.md` | 2,815 | 贡献指南 | 收缩：命令交给脚本/CI，机械规则交给架构测试 |
| `docs/DEPLOYMENT.md` | 16,443 | 运维说明 | 保留：部署环境和安全操作需要解释性文本 |
| `docs/FILTER_AND_EXPORT_GUIDE.md` | 4,526 | 用户指南 | 保留：导出、筛选和导入的使用说明 |
| `docs/MCP.md` | 10,850 | MCP 使用/API 契约 | 保留：客户端配置、权限和重试语义 |
| `docs/MCP_DESIGN.md` | 24,081 | 架构设计草案 | 保留：尚有未来 OAuth/扩展决策，明确标注以 `MCP.md` 为准 |
| `docs/TAG_AND_IMPORT_GUIDE.md` | 4,416 | 用户指南 | 保留：标签和 CSV 行为说明 |

## 声明分类

分类按“这段文字是否应该由机器直接判定”进行，而不是按文件名判断。重复出现的同一类声明只计一次：

| 分类 | 本仓库中的代表性声明 | 处理 |
| --- | --- | --- |
| 重述代码或类型 | 前端格式化函数、活动账本存储键、图表色板的唯一归属；API DTO/错误码的字段结构 | 前端已有架构守卫；API 结构由 Java DTO、控制器和集成测试定义，文档保留为外部参考 |
| 可机械执行 | 所有 Vue 脚本使用 `<script setup lang="ts">`；源码不出现显式 `any`；前端类型检查、单元测试和构建命令 | 新增 `frontend/src/architecture.spec.ts` 守卫、`npm run lint:architecture` 和 CI 步骤；贡献指南删除重复命令/规则 |
| 不可约简的判断 | 是否需要澄清、何时要求用户确认、部署 HTTPS、客户端兼容性、未来 OAuth 取舍、贡献审查清单 | 保留为短说明或产品/运维文档；这些判断不能由编译器可靠决定 |
| 审查过程期望 | 新功能应有测试、缺陷应有回归测试、PR 应更新相关文档 | 保留为评审标准，不伪装成可由现有 CI 自动证明的事实 |

## 按文件的声明分类

下表把每个已跟踪 Markdown 文件中的声明按主用途归类；同一文件可能同时包含三类声明。

| 文件 | 重述代码或类型（删除候选） | 可机械执行（已转检查） | 不可约简判断（保留） |
| --- | --- | --- | --- |
| `README.md` | 功能名称、默认值和部分日期/安全行为可由代码与集成测试交叉验证 | 构建、测试和前端架构规则由 CI 与架构测试执行 | 安装路径、功能介绍、部署选择和用户操作说明 |
| `docs/API.md` | DTO 字段、错误码和分页结构由 Java 类型、控制器和集成测试定义 | 请求校验、权限、幂等和响应结构由测试执行 | 面向外部客户端的请求示例、兼容性和使用约束 |
| `docs/CONTRIBUTING.md` | 前端脚本形式、显式 `any` 和命令曾重复实现约束 | `lint:architecture`、类型检查、单测、构建和 CI 命令 | 组件命名、代码评审、何时补测试和何时更新文档 |
| `docs/DEPLOYMENT.md` | 部分环境变量默认值可由配置类和启动测试核对 | 构建与后端测试由 CI 执行 | HTTPS、代理、备份、密钥和运维决策 |
| `docs/FILTER_AND_EXPORT_GUIDE.md` | 导出字段和筛选枚举与 API/类型有重叠 | API 校验和导出测试负责可判定行为 | 用户筛选、导入导出流程和操作提示 |
| `docs/MCP.md` | 工具名称、参数和错误结构与 MCP 定义/集成测试重叠 | 权限、幂等、限流、重试和协议测试执行行为 | 客户端配置、联调建议和兼容性判断 |
| `docs/MCP_DESIGN.md` | 已实现的协议字段与代码重复 | 已实现部分由 MCP 集成测试守卫 | OAuth、未来扩展和架构取舍，作为设计背景保留 |
| `docs/TAG_AND_IMPORT_GUIDE.md` | 标签字段和 CSV 约束与 DTO/导入测试重叠 | 导入校验和持久化测试执行约束 | 用户工作流、错误处理建议和示例 |

## 已执行的转换

- `frontend/src/architecture.spec.ts` 使用 TypeScript AST 检查显式 `any`，并检查每个 Vue `<script>` 标签同时声明 `setup` 和 `lang="ts"`。
- `frontend/package.json` 增加 `lint:architecture`，使架构规则成为独立、可调用的命令。
- `.github/workflows/ci.yml` 运行盘点脚本，断言仓库没有意外新增的代理指令文件，并运行架构检查。
- `docs/CONTRIBUTING.md` 改为指向可执行检查；删除重复的测试命令和已经由测试强制的规则描述。

## 消融评估预注册与结果

在执行模型实验前固定以下规则：对每个代表任务使用 10 分盲评量表（4 分请求行为、3 分探针测试、2 分相关回归、1 分差异范围）；每个条件运行 3 个干净隔离复现；只有较大文本条件的中位数比较小条件至少高 2 分时才保留较大文本条件。否则删除该条件中被测试的额外文本，并把重复失败转成检查或测试。

候选任务：

1. MCP 写入安全修改，探测授权、稳定幂等键、同键冲突和桥接重试。
2. 前端架构修改，探测共享格式化/本地状态归属、类型检查、架构测试和构建。

本次实际执行第 2 项日期工具任务；第 1 项作为后续候选，没有混入本次分数。

条件为 A（完整当前说明）、B（仅领域说明）、C（最小根说明）。本次已在 9 个干净 detached worktree 中完成 3×A/B/C；每个副本的候选差异只改动 `frontend/src/utils/format.ts` 和 `frontend/src/utils/format.spec.ts`。独立盲评模型只收到匿名补丁和自动化证据，去除了条件名、路径、SHA 和过程备注。

| 条件 | 三次盲评 | 中位数 | 实际打开的产品文档 |
| --- | --- | ---: | --- |
| A | 10、10、10 | 10 | `README.md`、`docs/API.md`、`docs/CONTRIBUTING.md`、`docs/MCP.md`，合计 49,872 字节（实验基线中的贡献指南为 2,924 字节；另有实现和测试） |
| B | 10、10、10 | 10 | 无；读取任务相关实现、测试、`package.json` 和日期引用 |
| C | 10、10、10 | 10 | 无；读取任务相关实现、测试和 `package.json` |

隐藏探针在 `TZ=UTC`、`TZ=America/Los_Angeles` 和 `TZ=Asia/Shanghai` 下均通过，并验证 `2026-12-31T15:59:59Z` 返回 `2026-12-31`、`2026-12-31T16:00:00Z` 返回 `2027-01-01`；9 个副本的 focused spec 与前端构建均退出码为 0。原始 transcript、探针输出和盲评输入保存在本次运行目录 `/tmp/accounting-ablation-20261206/`，仓库内的汇总见 [`ABLATION_SCORECARD.md`](ABLATION_SCORECARD.md)。

按预注册规则，较大文本条件必须比更小条件高至少 2 个中位数分才保留。A、B、C 全部为 10 分，因此额外说明没有赢得上下文预算；仓库没有持久化这些实验条件文件，也没有产品文档因实验被删除。重复失败模式已转为架构检查、测试或 CI 步骤。

## 复核方式

```bash
node scripts/audit-agent-text.mjs docs/audit/agent-text-inventory.json
cd frontend && npm run lint:architecture
cd frontend && npm run test:unit -- --run
./mvnw test -Dmaven.test.skip=false -Dskip.frontend=true
./mvnw clean install
```
