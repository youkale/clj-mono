(ns mono.claw.agent
  "封装 mono.agent.core/agent-loop，为 IM turn 提供简洁接口。
   订阅 event-bus 事件记录日志，提取最终文本响应。"
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [mono.agent.core :as agent]
            [mono.agent.event-bus :as bus]
            [mono.ai.env-api-keys :as api-keys]
            [mono.agent.skills :as skills]
            [mono.claw.system-prompt :as sys-prompt]))

;; --- 事件日志订阅 ---

(defn- make-event-log-handlers
  "创建一组 event-bus 日志 handler，仅做日志记录（priority 10 = 通知级）。
   返回 subscription pairs vector，可传给 bus/unsubscribe! 批量注销。"
  []
  (let [prefix "claw-agent"]
    [(bus/subscribe! :agent-start
                     #(log/debug "claw agent-loop started")
                     {:priority 10 :id (str prefix "-start")})
     (bus/subscribe! :agent-done
                     #(log/info "claw agent-loop done, turns:" (get-in % [:state :turn]))
                     {:priority 10 :id (str prefix "-done")})
     (bus/subscribe! :tool-execution-start
                     #(log/debug "claw tool start:" (:tool-name %))
                     {:priority 10 :id (str prefix "-tool-start")})
     (bus/subscribe! :tool-execution-end
                     #(log/debug "claw tool end:" (:tool-name %))
                     {:priority 10 :id (str prefix "-tool-end")})]))

(defn- unregister-handlers! [subscriptions]
  (doseq [sub subscriptions]
    (bus/unsubscribe! sub)))

;; --- 响应文本提取 ---

(defn- extract-text
  "从 agent-loop 返回的 messages 中提取最后一条 assistant 的文本内容。"
  [messages]
  (->> messages
       (filter #(= (:role %) :assistant))
       last
       :content
       (filter #(= (:type %) :text))
       (map :text)
       (str/join "\n")
       str/trim))

;; --- 构建 agent context ---

(defn- build-context
  "根据 im-session 构建 agent-loop context map。
   加载 skills 并注入 system-prompt。"
  [im-session im-msg]
  (let [{:keys [provider-id model-id messages]} im-session
        env-cfg    (api-keys/get-env-config provider-id)
        loaded-skills (skills/load-skills)]
    {:provider-id   (keyword provider-id)
     :model-id      model-id
     :api-key       (:api-key env-cfg)
     :base-url      (:base-url env-cfg)
     :api-kind      (:api-kind env-cfg)
     :messages      (vec messages)
     :skills        loaded-skills
     :system-prompt (sys-prompt/build-system-prompt im-msg im-session)}))

;; --- 多模态 content 构建 ---

(defmulti ^:private im-msg->content-blocks
  "根据 :message-type 将 IMMessage 转换为 AI content block 列表。"
  :message-type)

(defmethod im-msg->content-blocks :text [{:keys [text]}]
  [{:type :text :text (or text "")}])

(defmethod im-msg->content-blocks :image [{:keys [url data media-type caption]}]
  (let [image-block (cond
                      data {:type   :image
                            :source {:type       "base64"
                                     :media_type (or media-type "image/jpeg")
                                     :data       data}}
                      url  {:type   :image
                            :source {:type :url
                                     :url  url}})]
    (cond-> (if image-block [image-block] [])
      (not (str/blank? caption)) (conj {:type :text :text caption}))))

(defmethod im-msg->content-blocks :file [{:keys [url name media-type caption]}]
  ;; 多数 provider 暂不支持直接传文件，退化为文本描述
  [{:type :text
    :text (str "[文件" (when name (str "：" name)) "]"
               (when media-type (str " (" media-type ")"))
               (when url (str "\n" url))
               (when-not (str/blank? caption) (str "\n" caption)))}])

(defmethod im-msg->content-blocks :video [{:keys [url name media-type caption]}]
  [{:type :text
    :text (str "[视频" (when name (str "：" name)) "]"
               (when media-type (str " (" media-type ")"))
               (when url (str "\n" url))
               (when-not (str/blank? caption) (str "\n" caption)))}])

(defmethod im-msg->content-blocks :default [{:keys [text]}]
  ;; 未知类型：取 text 字段，降级处理
  [{:type :text :text (or text "")}])

;; --- 公共接口 ---

(defn run-im-turn
  "执行一次 IM AI turn。
   - im-session: 当前 session（含历史 messages、model-id 等）
   - im-msg:     规范化 IMMessage（支持 :text 和 :attachments）

   返回：
     {:text         string    ;; agent 最终回复文本
      :new-messages vector    ;; 本次新增的所有消息（追加到 session）
      :usage        map       ;; token 用量
      :error?       bool}"
  [im-session im-msg]
  (let [context      (build-context im-session im-msg)
        user-content (im-msg->content-blocks im-msg)
        user-prompt  [{:role :user :content user-content}]
        subs         (make-event-log-handlers)]
    (try
      (let [result (agent/agent-loop user-prompt context {})]
        (if (:error result)
          {:text      "抱歉，我暂时无法处理你的请求，请稍后再试。"
           :new-messages []
           :usage     {}
           :error?    true}
          (let [new-msgs (:messages result)
                text     (extract-text new-msgs)]
            {:text         (if (str/blank? text) "（空响应）" text)
             :new-messages (vec new-msgs)
             :usage        (:usage result {})
             :error?       false})))
      (catch Exception e
        (log/error e "claw agent-loop exception")
        {:text      "服务异常，请联系管理员。"
         :new-messages []
         :usage     {}
         :error?    true})
      (finally
        (unregister-handlers! subs)))))

(comment
  ;; 文本消息
  (im-msg->content-blocks {:message-type :text :text "你好"})
  ;; => [{:type :text :text "你好"}]

  ;; 图片消息（URL）
  (im-msg->content-blocks {:message-type :image
                            :url "https://example.com/img.jpg"
                            :media-type "image/jpeg"
                            :caption "这是什么？"})
  ;; => [{:type :image :source {:type :url :url "..."}} {:type :text :text "这是什么？"}]

  ;; 图片消息（base64，无 caption）
  (im-msg->content-blocks {:message-type :image
                            :data "<base64>" :media-type "image/png"})
  ;; => [{:type :image :source {:type "base64" ...}}]

  ;; 文件消息（退化为文本描述）
  (im-msg->content-blocks {:message-type :file
                            :name "report.pdf" :url "https://x.com/r.pdf"
                            :media-type "application/pdf"})
  ;; => [{:type :text :text "[文件：report.pdf] (application/pdf)\nhttps://..."}]

  ;; 视频消息
  (im-msg->content-blocks {:message-type :video
                            :name "clip.mp4" :url "https://x.com/c.mp4"
                            :media-type "video/mp4"})

  ;; REPL 端到端：构建 context
  (require '[mono.claw.session :as cs]
           '[mono.claw.state :as state])
  (let [im-msg {:message-id "t1" :message-type :text :sender-id "alice"
                :text "你好" :platform :webhook
                :timestamp  (System/currentTimeMillis)}
        sess   (cs/get-or-create-session! @state/settings im-msg)]
    (build-context sess im-msg))
  )
