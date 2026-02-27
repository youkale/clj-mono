(ns mono.claw.backend
  "IMBackend defprotocol 和 Malli Schema 定义。")

;; --- Protocol ---

(defprotocol IMBackend
  "IM 后端抽象协议，支持多种 IM 平台。"
  (backend-id [this]
    "返回后端标识符关键字，如 :webhook。")
  (verify-request? [this raw-request]
    "验证入站请求是否合法（如签名校验）。返回 true/false。")
  (parse-incoming [this raw-request]
    "解析入站原始请求，返回规范化的 IMMessage map，或 nil（无法解析时）。

     IMMessage 公共字段：
       {:message-id   string
        :message-type keyword   ;; :text | :image | :file | :video
        :sender-id    string
        :channel-id   string|nil
        :platform     keyword
        :timestamp    long
        :raw          map}

     各类型附加字段：
       :text  → {:text string}
       :image → {:url string|nil, :data string|nil, :media-type string, :caption string|nil}
       :file  → {:url string|nil, :data string|nil, :media-type string, :name string|nil, :caption string|nil}
       :video → {:url string|nil, :data string|nil, :media-type string, :name string|nil, :caption string|nil}")
  (send-message! [this out-msg]
    "发送消息到 IM 平台。
     out-msg 格式：
       {:recipient-id string
        :channel-id   string|nil
        :text         string}
     返回 {:ok bool :error string|nil}"))

;; --- Schema（文档化） ---

(def IMMessageBase
  "所有消息类型共有的字段。"
  {:message-id   string?
   :message-type keyword?
   :sender-id    string?
   :channel-id   (some-fn nil? string?)
   :platform     keyword?
   :timestamp    int?
   :raw          map?})

(def IMTextMessage
  "纯文本消息。"
  (merge IMMessageBase {:text string?}))

(def IMImageMessage
  "图片消息。"
  (merge IMMessageBase {:url        (some-fn nil? string?)
                        :data       (some-fn nil? string?)
                        :media-type string?
                        :caption    (some-fn nil? string?)}))

(def IMFileMessage
  "文件消息。"
  (merge IMMessageBase {:url        (some-fn nil? string?)
                        :data       (some-fn nil? string?)
                        :media-type string?
                        :name       (some-fn nil? string?)
                        :caption    (some-fn nil? string?)}))

(def IMVideoMessage
  "视频消息（与文件结构相同，类型不同）。"
  IMFileMessage)
