(ns mono.coding-agent.orchestrator
  (:require [clojure.string :as str]
            [mono.agent.context :as agent-ctx]
            [mono.agent.core :as agent]
            [mono.agent.event-bus :as bus]
            [mono.agent.storage :as storage]
            [mono.agent.tools.utils :as tool-utils]
            [mono.ai.models :as models]
            [mono.ai.router :as router]
            [mono.coding-agent.state :as state]
            [mono.coding-agent.ui-renderer :as ui-renderer]
            [mono.coding-agent.ui-utils :as ui-utils]
            [mono.tui.color :as color]
            [mono.tui.markdown :as md]
            [mono.tui.terminal :as term]))

;; --- 工具标签格式化 ---

(def format-tool-label tool-utils/format-tool-label)

;; --- API 状态追踪 ---

(defn record-api-request! [{:keys [provider model message-length tool-count]}]
  (swap! state/api-call-state assoc
         :request {:provider       provider
                   :model          model
                   :message-length message-length
                   :tool-count     tool-count}
         :response nil
         :started-at (System/currentTimeMillis)))

(defn record-api-response! [{:keys [provider model usage duration-ms]}]
  (let [started (:started-at @state/api-call-state)
        duration (or duration-ms (when started (- (System/currentTimeMillis) started)))]
    (swap! state/api-call-state assoc
           :response {:provider    provider
                      :model       model
                      :usage       usage
                      :duration-ms duration})))

;; --- 工具状态管理 ---

(defn ensure-tool-state! [tool-id label]
  (swap! state/tool-state assoc tool-id {:label label :buffer "" :lines [] :shown 0}))

(defn- tool-output-limit []
  (if (= @state/view-mode :compact)
    (ui-utils/compact-line-limit)
    Integer/MAX_VALUE))

(defn render-tool-remaining! [tool-id]
  (let [width (ui-utils/output-width)
        t-state (get @state/tool-state tool-id)
        shown (:shown t-state)
        remaining (drop shown (:lines t-state))]
    (when (seq remaining)
      (ui-renderer/render-tool-lines! (ui-utils/wrap-lines remaining width))
      (swap! state/tool-state assoc-in [tool-id :shown] (count (:lines t-state))))))

(defn append-tool-lines! [tool-id lines]
  (let [width (ui-utils/output-width)
        wrapped (ui-utils/wrap-lines lines width)
        max-lines (tool-output-limit)
        shown (get-in @state/tool-state [tool-id :shown] 0)
        to-show (take (- max-lines shown) wrapped)]
    (swap! state/tool-state
           (fn [ts]
             (-> ts
                 (update-in [tool-id :lines] into wrapped)
                 (assoc-in [tool-id :shown] (+ shown (count to-show))))))
    (doseq [line to-show]
      (println (ui-utils/format-tool-line line)))))

(defn accept-tool-lines! [tool-id lines]
  (when (seq lines)
    (append-tool-lines! tool-id lines)))

(defn emit-tool-output! [tool-id chunk]
  (let [t-state (get @state/tool-state tool-id {:buffer "" :lines [] :shown 0})
        text (str (:buffer t-state) chunk)
        parts (str/split text #"\n" -1)
        complete (butlast parts)
        rest-buf (last parts)]
    (swap! state/tool-state assoc-in [tool-id :buffer] rest-buf)
    (when (seq complete)
      (accept-tool-lines! tool-id complete))))

(defn flush-tool-buffer! [tool-id]
  (when-let [t-state (get @state/tool-state tool-id)]
    (when-not (str/blank? (:buffer t-state))
      (accept-tool-lines! tool-id [(:buffer t-state)]))
    (swap! state/tool-state assoc-in [tool-id :buffer] "")))

(defn tool-complete! [tool-id]
  (when-not (= @state/view-mode :compact)
    (render-tool-remaining! tool-id)))

;; --- Agent 控制 ---

(defn next-steering! [_turn]
  (let [msgs @state/steering-queue]
    (reset! state/steering-queue [])
    msgs))

(defn check-abort! []
  @state/abort-signal)

(defn run-agent-turn [session prompts {:keys [model] :as agent-config}]
  (let [branch (if-let [node-id (:active-node-id session)]
                 (agent-ctx/get-branch (:messages session) node-id)
                 (:messages session))
        context {:messages    branch
                 :skills      (:skills session)
                 :model       model
                 :tier-config (:tier-config session)}
        result (agent/agent-loop prompts context (dissoc agent-config :model))
        new-msgs (:messages result)
        last-id (:id (last new-msgs))
        updated (-> session
                    (update :messages into new-msgs)
                    (assoc :active-node-id (or last-id (:active-node-id session))))]
    (storage/save-session! (:id updated) updated)
    updated))

;; --- 事件处理（私有函数） ---

(defn- handle-agent-start [_event]
  (reset! state/steering-queue [])
  (reset! state/abort-signal false)
  (reset! state/tool-state {})
  (reset! state/text-buffer ""))

(defn- handle-turn-start [_event]
  (let [tier-str (when-let [tier @state/current-tier]
                   (str " [" (router/tier-label tier) "]"))]
    (ui-renderer/start-spinner! (str "LLM Calling..." tier-str))))

(defn- handle-api-request [event]
  (record-api-request! event))

(defn- handle-api-response [event]
  (record-api-response! event))

(defn- handle-view-mode [event]
  (reset! state/view-mode (:mode event)))

(defn- handle-api-reset [_event]
  (reset! state/api-call-state {:request nil :response nil :started-at nil}))

(defn- handle-text-delta [event]
  (ui-renderer/stop-spinner!)
  (swap! state/text-buffer str (:delta event)))

(defn- handle-tool-output [event]
  (ui-renderer/stop-spinner!)
  (emit-tool-output! (:tool-id event) (:delta event))
  (flush))

(defn- handle-tool-execution-start [event]
  (when-not (:intercepted? event)
    (ui-renderer/stop-spinner!)
    (let [tool-name (:tool-name event)
          args (:arguments event)
          label (format-tool-label tool-name args)]
      (ensure-tool-state! (:tool-id event) label)
      (ui-renderer/start-spinner! label))))

(defn- handle-tool-execution-end [event]
  (ui-renderer/stop-spinner!)
  (let [res (:result event)
        tool-id (:tool-id event)
        label (get-in @state/tool-state [tool-id :label]
                      (format-tool-label (:tool-name event) (:arguments event)))
        color-key (if (:is-error res) :red :br-green)]
    (flush-tool-buffer! tool-id)
    (tool-complete! tool-id)
    (ui-renderer/render-tool-summary! label color-key))
  (flush))

(defn- handle-error [event]
  (ui-renderer/stop-spinner!)
  (println (str "\n" (color/get-ansi :red) "✘ Error: "
                (get-in event [:error :message] "Unknown error")
                color/RESET))
  (flush))

(defn- handle-agent-aborted [_event]
  (println (str "\n" (color/get-ansi :red) "⚠ Task aborted." color/RESET)))

(defn- handle-turn-end [_event]
  (ui-renderer/stop-spinner!)
  (let [text (str/trim @state/text-buffer)
        width (max 1 (- (term/get-terminal-width) 4))]
    (reset! state/text-buffer "")
    (when-not (str/blank? text)
      (ui-utils/print-separator "Assistant" :cyan)
      (doseq [line (md/render-markdown text width)]
        (println (str "  " (color/get-ansi :cyan) "│ " color/RESET line))))))

(defn- handle-agent-end [model event]
  (ui-renderer/stop-spinner!)
  (let [usage (:total-usage event)
        model-meta (models/get-model (:provider model) (:id model))]
    (ui-utils/print-separator "Done" :grey)
    (when (and usage model-meta)
      (let [fmt-num (fn [n]
                      (cond
                        (>= n 1000000) (str (str/replace (format "%.1f" (/ n 1000000.0)) #"\.0$" "") "M")
                        (>= n 1000) (str (str/replace (format "%.1f" (/ n 1000.0)) #"\.0$" "") "K")
                        :else (str n)))
            tier-str (when-let [tier @state/current-tier]
                       (ui-utils/grey (str " [" (router/tier-label tier) "]")))]
        (printf (str (color/get-ansi :grey) "↑ "
                     (color/get-ansi :white) "%s"
                     (color/get-ansi :grey) " ↓ "
                     (color/get-ansi :white) "%s"
                     (or tier-str "") color/RESET "\n")
                (fmt-num (:input usage))
                (fmt-num (:output usage)))
        (flush)))))

;; --- UI Handler 注册/注销 ---

(defonce ^:private subscription-ids (atom []))

(defn unregister-ui-handlers!
  "从 event-bus 注销所有 UI 事件处理器。"
  []
  (doseq [sub @subscription-ids]
    (bus/unsubscribe! sub))
  (reset! subscription-ids []))

(defn register-ui-handlers!
  "向 event-bus 注册所有 UI 事件处理器，model 通过闭包捕获。
   返回值存入 subscription-ids，供 unregister-ui-handlers! 使用。"
  [model]
  (unregister-ui-handlers!)
  (reset! subscription-ids
          [(bus/subscribe! :agent-start   handle-agent-start    {:priority 5})
           (bus/subscribe! :turn-start    handle-turn-start     {:priority 5})
           (bus/subscribe! :api-request   handle-api-request    {:priority 5})
           (bus/subscribe! :api-response  handle-api-response   {:priority 5})
           (bus/subscribe! :view-mode     handle-view-mode      {:priority 5})
           (bus/subscribe! :api-reset     handle-api-reset      {:priority 5})
           (bus/subscribe! :text-delta    handle-text-delta     {:priority 5})
           (bus/subscribe! :tool-output   handle-tool-output    {:priority 5})
           (bus/subscribe! :tool-execution-start handle-tool-execution-start {:priority 5})
           (bus/subscribe! :tool-execution-end   handle-tool-execution-end   {:priority 5})
           (bus/subscribe! :error         handle-error          {:priority 5})
           (bus/subscribe! :agent-aborted handle-agent-aborted  {:priority 5})
           (bus/subscribe! :turn-end      handle-turn-end       {:priority 5})
           (bus/subscribe! :agent-end     (partial handle-agent-end model) {:priority 5})]))

(defn run-turn-with-ui
  "注册 UI handlers，执行 agent turn，完成后注销 UI handlers。"
  [session prompts agent-opts]
  (register-ui-handlers! (:model agent-opts))
  (try
    (run-agent-turn session prompts agent-opts)
    (finally
      (unregister-ui-handlers!))))
