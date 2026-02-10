# CLJ-MONO 进度记录

## 项目目标
使用 Clojure 复刻 `pi-mono` 项目。

## 技术栈
- 语言: Clojure (1.12.4)
- 包管理: Leiningen (lein)
- 依赖: `clj-http` (HTTP 客户端), `cheshire` (JSON 处理), `tools.cli`, `tools.logging`, `jansi`
- 日志: `clojure.tools.logging` + `mono.logger` (带 ANSI 颜色控制台输出)
- 结构:
    - `src/mono/agent`: 代理核心逻辑、内建工具集
    - `src/mono/ai`: AI 模型管理及 Providers (Anthropic, OpenAI, Google)
    - `src/mono/coding_agent`: CLI 交互逻辑、Skills 系统、Slash 命令
    - `src/mono/tui`: 终端用户界面渲染引擎、组件库、样式管理
    - `src/mono/logger.clj`: 统一日志接口
    - `src/mono/app.clj`: 系统入口

## 当前状态
- [x] 项目初始化 & 依赖配置
- [x] 基础日志系统实现
- [x] AI 模块核心架构搭建
- [x] 实现 Anthropic Provider (支持 SSE 流式返回 & Tool Use)
- [x] 实现 OpenAI Provider (支持 Chat API & Tool Calls)
- [x] 实现 Google (Gemini) Provider (支持 v1beta REST API & Function Calling)
- [x] Agent 基础工具集实现 (Bash, Read, Write, Grep, Glob, Edit)
- [x] Agent 核心循环实现 (支持多回合工具调用)
- [x] Coding-Agent CLI 实现 (支持交互式与单次命令)
- [x] TUI 渲染引擎实现 (支持差分刷新与 Spinner 动画)
- [x] Context Pruning 功能实现 (对话自动压缩 & Summarization)
- [x] Skills (Slash Commands) 系统实现 (支持 /skill:name 快捷调用)
- [x] TUI 组件库增强 (Markdown 渲染与自动换行)
- [x] 集成 Jansi 库支持 (优化终端控制与跨平台 ANSI 支持)
- [x] 统一颜色与样式管理 (Centralized ANSI handling)
- [ ] 模块功能迁移 [4/4]
    - [x] ai: 协议、注册表、Env Key、Anthropic、OpenAI、Google、最新模型信息 (2026-02)
    - [x] agent: 内建工具集、Schema、工具执行循环、上下文管理 (Pruning)
    - [x] coding-agent: CLI 解析、交互式 Loop、事件处理、Skills 加载与 Slash 命令处理
    - [x] tui: 渲染核心、终端控制、动画组件、Markdown、样式库

## 已完成模块详情
### 日志系统 (`mono.logger`)
- 提供带颜色的控制台输出，集成 `tools.logging`。

### AI 模块 (`mono.ai.*`)
- **协议** (`ai.protocols`): 定义了 `AIProvider` 接口。
- **注册表** (`ai.api-registry`): 支持按 API 类型动态选择 Provider。
- **模型管理** (`ai.models`): 维护最新的模型版本、价格及能力矩阵 (已更新至 2026-02-10)。
- **Provider 实现**:
    - `anthropic`: 支持 Claude 4.5/4.6, Messages API。
    - `openai`: 支持 o1, o3, GPT-4o, Chat API。
    - `google`: 支持 Gemini 2.0 Pro/Flash, v1beta REST API。

### Agent 模块 (`mono.agent.*`)
- **工具集** (`agent.tools.*`): 实现了 `read`, `write`, `bash`, `glob`, `grep`, `edit` 封装。
- **上下文管理** (`agent.context`): 实现基于 LLM 摘要的对话自动压缩逻辑。
- **代理循环** (`agent.core`): 实现工具调用循环与 System Prompt 动态构建。

### Coding-Agent 模块 (`mono.coding_agent.*`)
- **CLI** (`coding_agent.cli`): 参数解析。
- **核心逻辑** (`coding_agent.core`): 交互式 REPL，集成 TUI 状态。
- **Skills 系统** (`coding_agent.skills` & `coding_agent.slash_commands`):
    - 支持加载 YAML frontmatter 格式的技能定义。
    - 支持 Slash 命令展开。

### TUI 模块 (`mono.tui.*`)
- **渲染核心** (`tui.core`): 差分刷新逻辑。
- **组件库** (`tui.components`): `Spinner`、`Text`、`Markdown`。
- **样式管理** (`tui.color`): 中央化的 ANSI 编码管理。

## 待办事项
1. 实现本地代码分析与向量化搜索 (基于 RAG 的代码增强)。
2. 增加更多本地模型支持 (如 Ollama/Llama.cpp)。
