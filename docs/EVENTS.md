# Event-Bus 事件系统文档

## 概述

clj-mono 采用统一的同步事件总线 (Event-Bus) 实现解耦通信。事件系统支持：
- **Guard 监听器** (priority < 5)：可拦截事件，短路执行
- **Notifier 监听器** (priority >= 5)：通知监听器，全量执行

## 核心 API

| 函数 | 说明 |
|------|------|
| `events/on!` | 订阅事件，返回 `[event-type listener-id]` |
| `events/off!` | 取消订阅 |
| `events/publish!` | 发布事件 |
| `events/clear!` | 清空所有订阅 |

## 可拦截事件

只有 `:tool-execution-start` 支持拦截（Guard 短路）。
Guard 监听器返回 `{:intercepted? true :result {:content ... :is-error true/false}}` 可阻止工具执行。

## 事件类型总览

| 事件类型 | 可拦截 | 数据字段 | 来源 |
|----------|--------|----------|------|
| `:agent-start` | 否 | 无 | `agent/core.clj:309` |
| `:turn-start` | 否 | `{:turn number}` | `agent/core.clj:243` |
| `:api-request` | 否 | `{:provider :model :message-length :tool-count}` | `chat/orchestrator.clj` |
| `:api-response` | 否 | `{:provider :model :usage :duration-ms}` | `chat/orchestrator.clj` |
| `:view-mode` | 否 | `{:mode keyword}` | `chat/orchestrator.clj` |
| `:api-reset` | 否 | 无 | `chat/orchestrator.clj` |
| `:text-delta` | 否 | `{:delta string}` | AI Provider |
| `:tool-output` | 否 | `{:tool-id string :delta string}` | 工具执行时 |
| `:tool-execution-start` | **是** | `{:tool-id :tool-name :arguments :config}` | `agent/core.clj:115` |
| `:tool-execution-end` | 否 | `{:tool-id :tool-name :result}` | `agent/core.clj:135` |
| `:error` | 否 | `{:error {:message string}}` | 多处 |
| `:agent-aborted` | 否 | 无 | `agent/core.clj:321` |
| `:turn-end` | 否 | `{:message :tool-results :usage}` | `agent/core.clj:277` |
| `:agent-end` | 否 | `{:messages :total-usage}` | `agent/core.clj:325` |
| `:agent-max-turns` | 否 | `{:turn number}` | `agent/core.clj:332` |
| `:done` | 否 | `{:message map}` | AI Provider 流结束 |

## 事件流程

```
agent-start
    │
    ▼
turn-start ─────────────────────────────────┐
    │                                        │
    ▼                                        │
api-request ──► stream AI ◄── api-response  │ (循环)
    │                                        │
    ├── text-delta (多次)                    │
    │                                        │
    ├── tool-execution-start (可拦截)        │
    │       │                                │
    │       ▼                                │
    │   tool-output (多次)                   │
    │       │                                │
    │       ▼                                │
    │   tool-execution-end                   │
    │                                        │
turn-end ◄───────────────────────────────────┘
    │
    ▼ (如需继续工具调用)
agent-end
```

## 使用示例

### 订阅事件

```clojure
(require '[mono.agent.events :as events])

;; 订阅普通事件
(events/on! :turn-start
  (fn [event]
    (println "Turn started:" (:turn event)))
  {:priority 5})

;; Guard 拦截器 (priority < 5)
(events/on! :tool-execution-start
  (fn [event]
    (when (= (:tool-name event) "bash")
      {:intercepted? true
       :result {:content [{:type :text :text "Bash blocked"}]
                :is-error true}}))
  {:priority 1})
```

### 发布事件

```clojure
(events/publish! {:type :my-event :data {:value 42}})
```

### 取消订阅

```clojure
(def sub (events/on! :turn-start handler))
(events/off! sub)
```

## 内置扩展

| 扩展 | 事件 | 行为 |
|------|------|------|
| `file_backup` | `:tool-execution-start` | 文件写入前自动备份 |
| `permission` | `:tool-execution-start` | 高风险操作确认提示 |

## 参考

- 核心实现: `src/mono/agent/events.clj`
- 事件发布: `src/mono/agent/core.clj`
- UI 处理: `src/mono/chat/orchestrator.clj`
