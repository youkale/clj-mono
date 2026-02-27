# Clojure 编码规范与上下文指令

## 核心哲学

* **不可变性优先**：除非性能遇到极端瓶颈，否则严禁使用 `atom`、`volatile!` 或有副作用的集合。
* **数据驱动设计**：优先使用 `map` 和 `vector` 描述逻辑，而不是复杂的宏或深度嵌套的函数。
* **REPL 驱动开发**：编写易于在 REPL 中测试的小型纯函数。

---

## 编码风格指南

### 1. 命名规范

* **Lisp Case**：变量和函数名使用 `kebab-case`。
* **谓词命名**：返回布尔值的函数须以 `?` 结尾（如 `valid-user?`）。
* **副作用标记**：有副作用的函数（如修改原子或打印）须以 `!` 结尾（如 `update-state!`）。
* **解构命名**：在 `let` 或函数参数中，使用 `{:keys [id name]}` 进行清晰的 Map 解构。

### 2. 格式化标准

* **缩进**：使用 2 个空格，不使用 Tab。
* **括号排版**：不要让括号单独占用一行，始终紧跟在内容后面。
* **文档字符串**：所有公共函数必须包含 `docstring`。

### 3. 命名空间规范 (Namespace Hygiene)

* **标准别名**：`[clojure.string :as str]`, `[clojure.set :as set]`, `[clojure.java.io :as io]`.
* **显式引用**：严禁使用 `(:use ...)`, 必须使用 `:require` 结合 `:as` 或 `:refer`。
* **排序**：`:require` 内的库需按字母顺序排列。

### 4. 数据建模

* **Malli 优先**：定义复杂数据结构时，优先编写 Malli Schema。
* **Registry**：建议将 Schema 注册在全局 Registry 中以便复用。

### 5. 配置文件与环境

* **无硬编码**：禁止硬编码 API Keys 或数据库连接字符串。
* **Aero**：优先使用 `aero` 处理 `config.edn` 中的环境变量。

### 6. 异步与并发

* **Core.async**：在处理复杂事件流时优先使用 `core.async`。
* **Promise/Future**：简单异步任务使用 `promesa` (如果项目包含) 或原生 `future`。

### 7. 异常与错误处理 (New)

* **结构化错误**：严禁仅抛出 `Exception.`. 必须使用 `ex-info` 配合数据 Map (带有 `:type` 或 `:reason` 键)。
* **Fail Fast**：在边界处（API 入口、数据库写入前）使用 Malli 进行输入校验，校验失败立即抛出异常。
* **Try-Catch 范围**：`try` 块应尽可能精简，仅包裹可能抛出受检异常的代码。
* **错误值 vs 异常**：对于预期的业务逻辑分支（如“用户未找到”），优先返回 `nil` 或 `{:error ...}`；对于真正的系统故障，使用异常。

### 8. 文档
* 输出相关的设计文档到docs/下
---

## 技术偏好

### 常用库推荐

在没有明确指定时，优先建议以下库：

* **HTTP**: `clj-http` 或 `http-kit` 或 `org.babashka/http-client`
* **JSON**: `cheshire` 或 `charred`
* **路由**: `reitit` (自带强大的异常拦截器)
* **数据库**: `next.jdbc` + `honeysql`
* **组件管理**: `integrant` 或 `mount`

### 宏的使用

* **克制**：遵循“宏是最后手段”原则。如果函数能实现，就不要写宏。
* **线程宏**：
* 处理集合/列表时使用 `->>` (thread-last)。
* 处理单个对象或 Map 更新时使用 `->` (thread-first)。

---

## Claude 交互指令

### 方案生成要求

当你（Claude）提供 Clojure 代码时，请遵循以下步骤：

1. **验证函数**：检查是否可以通过 `clojure.spec.alpha` 或 `malli` 进行数据校验。
2. **错误处理**：
   * 提供防御性代码，使用 `try/catch` 捕获预期的异常。
   * 抛出异常时使用 `(obs! (ex-info "Msg" {:type :error/code}))` 格式。
   * 如果涉及资源（如 IO），必须使用 `with-open` 确保释放。
3. **示例调用**：在代码块下方提供一个 `(comment ...)` 块，包含成功路径与**异常路径**的 REPL 测试代码。

### 代码块模版

```clojure
(defn fetch-user
  "根据 ID 获取用户，如果不存在则抛出异常"
  [db user-id]
  (let [user (db/query db user-id)]
    (if user
      user
      (throw (ex-info "User not found" 
                      {:type :database/not-found 
                       :user-id user-id})))))

(comment
  ;; 成功路径
  (fetch-user test-db "u-123")
  ;; 异常路径测试
  (try 
    (fetch-user test-db "invalid")
    (catch Exception e (ex-data e))))

```

---

## 性能与优化陷阱

* **避免反射**：在性能敏感代码中，务必添加类型提示 (Type Hints)，例如 `^String s`。
* **惰性序列**：注意 `map` 的惰性特征，在需要产生副作用时显式使用 `doseq` 或 `dorun`。
* **Transducers**：在大数据量转换时，推荐使用 `transduce` 或 `into` 的 transducer 形式。

---

## 验证与提交

1. 静态检查：运行 `lein check` 或 `clj-kondo --lint src` 确保代码通过编译器检查且无语法错误。
2. 检查`public`函数是否存在单元测试，如果没有进行补充
3. 自动化测试：运行 `lein test` 确保所有单元测试和集成测试通过。
4. 删除未使用的`import`与`require`。
5. 提交代码：只有在上述步骤均成功通过后，方可进行 Git 提交或推送。

---