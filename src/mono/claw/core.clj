(ns mono.claw.core
  "claw 启动入口：加载配置、创建 HTTP 服务器。"
  (:require [clojure.tools.logging :as log]
            [mono.claw.backends.webhook :as wb]
            [mono.claw.handler :as handler]
            [mono.claw.state :as state]
            [org.httpkit.server :as httpkit]))

;; --- 服务器管理 ---

(defn start-server!
  "启动 claw HTTP 服务器。
   options:
     :port         HTTP 监听端口（默认 8080）
     :secret       Webhook 鉴权 secret（空字符串则跳过校验）
     :callback-url 将 AI 回复 POST 到此 URL

   返回停机函数。"
  [options]
  (when @state/server
    (log/warn "claw server already running, stopping existing server first")
    (@state/server))

  (let [{:keys [port secret callback-url]
         :or   {port 8080 secret "" callback-url ""}} options
        backend (wb/make-webhook-backend {:secret       secret
                                          :callback-url callback-url})
        app     (handler/make-app backend)]

    (reset! state/settings (dissoc options :secret))  ;; 不持久化 secret
    (log/info "Starting claw HTTP server on port" port)

    (let [stop-fn (httpkit/run-server app {:port port :legacy-return-value? false})]
      (reset! state/server stop-fn)
      (log/info "claw server started on port" port)
      stop-fn)))

(defn stop-server!
  "停止 claw HTTP 服务器。"
  []
  (when-let [stop-fn @state/server]
    (log/info "Stopping claw server...")
    (stop-fn :timeout 100)
    (reset! state/server nil)
    (log/info "claw server stopped")))

;; --- CLI 入口 ---

(defn -main
  "从环境变量读取配置并启动 claw 服务器。
   环境变量：
     CLAW_PORT         HTTP 端口（默认 8080）
     CLAW_SECRET       Webhook 鉴权 secret
     CLAW_CALLBACK_URL 回调 URL
     CLAW_MODEL_ID     AI 模型 ID（默认 claude-haiku-4-5-20251001）
     CLAW_PROVIDER_ID  AI Provider（默认 anthropic）"
  [& _args]
  (let [port         (some-> (System/getenv "CLAW_PORT") parse-long)
        secret       (System/getenv "CLAW_SECRET")
        callback-url (System/getenv "CLAW_CALLBACK_URL")
        model-id     (or (System/getenv "CLAW_MODEL_ID") "claude-haiku-4-5-20251001")
        provider-id  (or (System/getenv "CLAW_PROVIDER_ID") "anthropic")]

    (log/info "Starting claw IM agent...")
    (start-server! {:port         (or port 8080)
                    :secret       (or secret "")
                    :callback-url (or callback-url "")
                    :model-id     model-id
                    :provider-id  provider-id})

    ;; 阻塞主线程直到 JVM 退出
    (.addShutdownHook (Runtime/getRuntime)
                      (Thread. ^Runnable stop-server!))
    @(promise)))

(comment
  ;; REPL 使用示例

  ;; 1. 启动服务
  (start-server! {:port 8080})

  ;; 2. 直接测试 IM turn（无需 HTTP）
  (require '[mono.claw.agent :as ca]
           '[mono.claw.session :as cs])
  (let [im-msg {:message-id "t1" :sender-id "alice" :text "你好" :platform :webhook
                :timestamp  (System/currentTimeMillis)}
        sess   (cs/get-or-create-session! @state/settings im-msg)]
    (ca/run-im-turn sess im-msg))

  ;; 3. 停止服务
  (stop-server!)
  )
