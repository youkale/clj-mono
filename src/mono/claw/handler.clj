(ns mono.claw.handler
  "Ring HTTP handler：/webhook 路由 + /health 健康检查。"
  (:require [cheshire.core :as json]
            [clojure.tools.logging :as log]
            [mono.claw.agent :as ca]
            [mono.claw.backend :as backend]
            [mono.claw.session :as cs]
            [mono.claw.state :as state]))

;; --- 响应构建工具 ---

(defn- json-response
  "构建 JSON Ring response。"
  [status body]
  {:status  status
   :headers {"Content-Type" "application/json; charset=utf-8"}
   :body    (json/generate-string body)})

(defn- ok [body] (json-response 200 body))
(defn- bad-request [msg] (json-response 400 {:error msg}))
(defn- unauthorized [] (json-response 401 {:error "Unauthorized"}))
(defn- server-error [msg] (json-response 500 {:error msg}))

;; --- 健康检查 ---

(defn health-handler
  "GET /health — 返回服务状态。"
  [_request]
  (ok {:status  "ok"
       :service "claw"
       :server  (if @state/server "running" "stopped")}))

;; --- Webhook 处理 ---

(defn webhook-handler
  "POST /webhook — 接收 IM 消息并返回 AI 响应。"
  [im-backend request]
  (try
    ;; 1. 请求鉴权
    (if-not (backend/verify-request? im-backend request)
      (do
        (log/warn "Webhook auth failed from" (get-in request [:headers "remote-addr"]))
        (unauthorized))

      ;; 2. 解析入站消息
      (let [im-msg (backend/parse-incoming im-backend request)]
        (if-not im-msg
          (do
            (log/warn "Failed to parse incoming webhook payload")
            (bad-request "Invalid payload"))

          ;; 3. 加载或创建 session
          (let [session (cs/get-or-create-session! @state/settings im-msg)

                ;; 4. 执行 agent turn
                turn-result (ca/run-im-turn session im-msg)

                ;; 5. 持久化更新后的 session
                _ (when-not (:error? turn-result)
                    (cs/update-and-save-session! session (:new-messages turn-result)))

                reply-text (:text turn-result)]

            ;; 6. 回调发送响应（fire-and-forget，不阻塞 HTTP 响应）
            (when-not (:error? turn-result)
              (future
                (backend/send-message! im-backend
                                       {:recipient-id (:sender-id im-msg)
                                        :channel-id   (:channel-id im-msg)
                                        :text         reply-text})))

            ;; 7. 返回 HTTP 响应
            (ok {:reply   reply-text
                 :session (:id session)
                 :usage   (:usage turn-result)
                 :error?  (:error? turn-result)})))))

    (catch Exception e
      (log/error e "Unhandled exception in webhook handler")
      (server-error "Internal server error"))))

;; --- Ring app ---

(defn make-app
  "创建 Ring handler，绑定 im-backend 实例。"
  [im-backend]
  (fn [request]
    (let [method (:request-method request)
          uri    (:uri request)]
      (cond
        (and (= method :get) (= uri "/health"))
        (health-handler request)

        (and (= method :post) (= uri "/webhook"))
        (webhook-handler im-backend request)

        :else
        (json-response 404 {:error "Not found"})))))

(comment
  ;; 模拟 webhook 请求
  (require '[mono.claw.backends.webhook :as wb])
  (let [backend (wb/make-webhook-backend {})
        app     (make-app backend)
        req     {:request-method :post
                 :uri            "/webhook"
                 :headers        {}
                 :body           "{\"sender_id\":\"alice\",\"text\":\"hello\",\"message_id\":\"m1\"}"}]
    (app req))
  )
