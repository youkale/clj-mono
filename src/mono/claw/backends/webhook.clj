(ns mono.claw.backends.webhook
  "WebhookBackend 实现：通用 HTTP Webhook 接收和发送。"
  (:require [cheshire.core :as json]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [mono.claw.backend :as backend]
            [org.httpkit.client :as http]))

;; --- 请求体解析 ---

(defn- parse-body
  "从 Ring request 中解析 JSON body，返回 map 或 nil。"
  [raw-request]
  (try
    (let [body (:body raw-request)]
      (cond
        (string? body) (json/parse-string body true)
        (instance? java.io.InputStream body)
        (json/parse-stream (clojure.java.io/reader body) true)
        (map? body) body
        :else nil))
    (catch Exception e
      (log/warn "Failed to parse webhook body:" (.getMessage e))
      nil)))

;; --- 消息类型归一化 ---

(defn- common-fields
  "提取所有消息类型共有的字段。"
  [payload msg-type]
  {:message-id   (or (:message_id payload) (str (random-uuid)))
   :message-type msg-type
   :sender-id    (:sender_id payload)
   :channel-id   (:channel_id payload)
   :platform     :webhook
   :timestamp    (or (:timestamp payload) (System/currentTimeMillis))
   :raw          payload})

(defmulti ^:private normalize-by-type
  "根据 :type 字段分发，将 payload 规范化为对应类型的 IMMessage。"
  (fn [payload] (keyword (or (:type payload) "text"))))

(defmethod normalize-by-type :text [payload]
  (let [text (some-> (:text payload) str/trim)]
    (when-not (str/blank? text)
      (assoc (common-fields payload :text) :text text))))

(defmethod normalize-by-type :image [payload]
  (when (or (:url payload) (:data payload))
    (assoc (common-fields payload :image)
           :url        (:url payload)
           :data       (:data payload)
           :media-type (or (:media_type payload) "image/jpeg")
           :caption    (some-> (:caption payload) str/trim))))

(defmethod normalize-by-type :file [payload]
  (when (or (:url payload) (:data payload))
    (assoc (common-fields payload :file)
           :url        (:url payload)
           :data       (:data payload)
           :media-type (or (:media_type payload) "application/octet-stream")
           :name       (:name payload)
           :caption    (some-> (:caption payload) str/trim))))

(defmethod normalize-by-type :video [payload]
  (when (or (:url payload) (:data payload))
    (assoc (common-fields payload :video)
           :url        (:url payload)
           :data       (:data payload)
           :media-type (or (:media_type payload) "video/mp4")
           :name       (:name payload)
           :caption    (some-> (:caption payload) str/trim))))

;; 未知类型：退化为文本消息（若有 text 字段）
(defmethod normalize-by-type :default [payload]
  (normalize-by-type (assoc payload :type "text")))

(defn- normalize-message
  "将 webhook JSON payload 规范化为 IMMessage，或 nil（无效时）。"
  [payload]
  (when-not (str/blank? (:sender_id payload))
    (normalize-by-type payload)))

;; --- WebhookBackend 实现 ---

(defrecord WebhookBackend [secret callback-url]
  backend/IMBackend

  (backend-id [_] :webhook)

  (verify-request? [_ raw-request]
    (if (str/blank? secret)
      true
      (let [provided (get-in raw-request [:headers "x-claw-secret"])]
        (= provided secret))))

  (parse-incoming [_ raw-request]
    (when-let [payload (parse-body raw-request)]
      (normalize-message payload)))

  (send-message! [_ out-msg]
    (if (str/blank? callback-url)
      (do
        (log/info "No callback-url configured, skipping send. Message:" out-msg)
        {:ok true})
      (try
        (let [{:keys [recipient-id channel-id text]} out-msg
              payload (cond-> {:recipient_id recipient-id
                               :text         text}
                        channel-id (assoc :channel_id channel-id))
              resp @(http/post callback-url
                               {:headers {"Content-Type" "application/json"}
                                :body    (json/generate-string payload)
                                :timeout 10000})]
          (if (< (:status resp 500) 400)
            {:ok true}
            {:ok false :error (str "HTTP " (:status resp))}))
        (catch Exception e
          (log/error e "Failed to send webhook message")
          {:ok false :error (.getMessage e)})))))

(defn make-webhook-backend
  "创建 WebhookBackend 实例。
   - secret:       收到请求时校验的 x-claw-secret 头，空字符串则跳过校验
   - callback-url: 回调 URL，用于将 agent 回复发送回 IM 平台"
  [{:keys [secret callback-url]}]
  (->WebhookBackend (or secret "") (or callback-url "")))

(comment
  ;; 文本消息（默认类型）
  (normalize-message {:sender_id "alice" :text " 你好 " :channel_id "g1" :message_id "m1"})

  ;; 显式 text 类型
  (normalize-message {:sender_id "alice" :type "text" :text "hello"})

  ;; 图片消息（URL）
  (normalize-message {:sender_id "alice" :type "image"
                      :url "https://example.com/img.jpg" :media_type "image/jpeg"
                      :caption "看这张图"})

  ;; 图片消息（base64）
  (normalize-message {:sender_id "alice" :type "image"
                      :data "<base64>" :media_type "image/png"})

  ;; 文件消息
  (normalize-message {:sender_id "alice" :type "file"
                      :url "https://example.com/doc.pdf" :media_type "application/pdf"
                      :name "report.pdf"})

  ;; 视频消息
  (normalize-message {:sender_id "alice" :type "video"
                      :url "https://example.com/clip.mp4" :media_type "video/mp4"
                      :name "clip.mp4"})

  ;; 缺 sender_id → nil
  (normalize-message {:type "text" :text "hello"})

  ;; 图片缺 url/data → nil
  (normalize-message {:sender_id "alice" :type "image" :media_type "image/jpeg"})
  )
