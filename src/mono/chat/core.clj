(ns mono.chat.core
  (:require [clojure.string :as str]
            [mono.agent.event-bus :as bus]
            [mono.agent.extensions.file-backup :as backup-ext]
            [mono.chat.permission :as perm-ext]
            [mono.agent.storage :as storage]
            [mono.agent.tasks :as tasks]
            [mono.agent.tools.bash :as bash]
            [mono.agent.tools.follow-up :as follow-up-tool]
            [mono.ai.env-api-keys :as api-keys]
            [mono.ai.router :as router]
            [mono.chat.cli :as cli]
            [mono.chat.interact :as interact]
            [mono.chat.orchestrator :as orchestrator]
            [mono.agent.skills :as skills]
            [mono.chat.slash-commands :as sc]
            [mono.chat.state :as state]
            [mono.chat.ui-utils :as ui-utils]
            [mono.tui.color :as color]
            [mono.tui.core :as tui]
            [mono.tui.logo :as logo]
            [mono.tui.terminal :as term])
  (:import (org.fusesource.jansi AnsiConsole)))

;; --- 初始化与拦截器 ---

(defn- plan-interceptor [event]
  (let [{:keys [tool-name arguments]} event]
    (when (and (= tool-name "plan") @state/plan-approval-fn)
      (@state/plan-approval-fn arguments))))

(defn- question-interceptor [event]
  (let [{:keys [tool-name arguments]} event]
    (when (and (= tool-name "question") @state/question-handler-fn)
      (@state/question-handler-fn arguments))))

(defn- init-interceptors! []
  (when-not @state/plan-interceptor-registered?
    (bus/subscribe! :tool-execution-start plan-interceptor {:priority 0 :id "plan-interceptor"})
    (reset! state/plan-interceptor-registered? true))
  (when-not @state/question-interceptor-registered?
    (bus/subscribe! :tool-execution-start question-interceptor {:priority 0 :id "question-interceptor"})
    (reset! state/question-interceptor-registered? true)))

;; --- 设置与会话管理 ---

(defn load-settings! []
  (AnsiConsole/systemInstall)
  (term/init-terminal!)
  (backup-ext/init!)
  (init-interceptors!)
  (when-let [keys (storage/load-api-keys)]
    (doseq [[provider config] keys]
      (if (map? config)
        (api-keys/set-env-config! provider config)
        (api-keys/set-api-key! provider config))))
  (let [saved        (storage/load-settings)
        local        (storage/load-local-settings)
        env-model    (System/getenv "MONO_DEFAULT_MODEL")
        env-provider (System/getenv "MONO_DEFAULT_PROVIDER")]
    (reset! state/settings (merge {:default-model    (or env-model "google/gemini-3-flash-preview")
                                   :default-provider (or env-provider "google")
                                   :bash-permission  "ask"}
                                  saved
                                  (when (:permissions local)
                                    {:permissions (update-in (or (:permissions saved) {})
                                                             [:allow]
                                                             #(into (or % []) (get-in local [:permissions :allow])))})
                                  (dissoc local :permissions)))
    (swap! state/settings assoc :tier-config (router/load-tier-config @state/settings))))

(defn save-settings! [new-settings]
  (reset! state/settings new-settings)
  (storage/save-settings! new-settings))

(defn create-session [options]
  {:id            (random-uuid)
   :messages      []
   :active-node-id nil
   :model-id      (:model options (:default-model @state/settings))
   :provider-id   (:provider options (:default-provider @state/settings))
   :skills        (skills/load-skills)
   :tier-override (when-let [t (:tier options)] (keyword t))
   :tier-config   (:tier-config @state/settings)})

;; --- Agent 配置 ---

(defn- get-agent-config
  ([session] (get-agent-config session nil))
  ([session user-message]
   (let [session-model {:id (:model-id session) :provider (:provider-id session)}
         tier-config   (:tier-config session)
         tier          (if tier-config
                         (router/select-tier session user-message)
                         :default)
          model         (if (and tier-config
                                 (not= tier :default)
                                 (get tier-config tier))
                          (get tier-config tier)
                          session-model)
          _             (reset! state/plan-approval-fn
                                (fn [args] (interact/handle-plan-approval! args session)))
          _             (reset! state/question-handler-fn
                                (fn [args] (interact/handle-question-tool! args session)))
          _             (perm-ext/init! (interact/make-permission-checker @state/settings session))]
     {:model        model
      :active-tier  tier
      :tier-config  tier-config
      :get-steering orchestrator/next-steering!
      :get-abort    orchestrator/check-abort!})))

(defn- run-turn-with-ui [session prompts agent-opts]
  (orchestrator/run-turn-with-ui session prompts agent-opts))

;; --- 交互式命令处理 ---

(defmulti ^:private handle-command
  (fn [_session _reader cmd-result] (:action cmd-result)))

(defmethod handle-command :shell [session _reader cmd-result]
  (println (ui-utils/grey (str "$ " (:input cmd-result))))
  (let [res (bash/execute "manual" {:command (:input cmd-result)})]
    (doseq [item (:content res)]
      (println (:text item))))
  {:session session})

(defmethod handle-command :checkout [session _reader cmd-result]
  {:session (assoc session :active-node-id (:target-id cmd-result))})

(defmethod handle-command :clear [session _reader _cmd-result]
  (tasks/clear-tasks!)
  (term/clear-screen)
  (logo/print-welcome-logo!)
  (let [new-session (create-session {:model (:model-id session)
                                     :provider (:provider-id session)})]
    {:session new-session}))

(defmethod handle-command :history [session _reader _cmd-result]
  {:session session})

(defmethod handle-command :model [session _reader cmd-result]
  (let [new-session (assoc session
                           :model-id (:model-id cmd-result)
                           :provider-id (:provider-id cmd-result))]
    (println (str (color/get-ansi :green) "Switched to model: " color/RESET (:model-id new-session)))
    {:session new-session}))

(defmethod handle-command :settings [session _reader cmd-result]
  (if-let [k (:key cmd-result)]
    (let [new-settings (assoc @state/settings k (:value cmd-result))]
      (save-settings! new-settings)
      (println (str (color/get-ansi :green) "Global setting updated: " color/RESET k " = " (:value cmd-result)))
      {:session session})
    (do
      (println (str (color/get-ansi :bold) "\n--- Session Status ---" color/RESET))
      (printf "  %-20s : %s\n" "Current Model" (:model-id session))
      (printf "  %-20s : %s\n" "Current Provider" (:provider-id session))
      (println (str (color/get-ansi :bold) "\n--- Global Defaults (Permanent) ---" color/RESET))
      (doseq [[k v] @state/settings]
        (printf "  %-20s : %s\n" (name k) v))
      (println "\nUsage: /settings <key> <value> to update global defaults.")
      {:session session})))

(defmethod handle-command :tier [session _reader cmd-result]
  (let [new-session (assoc session :tier-override (:tier-override cmd-result))]
    (if-let [tier (:tier-override cmd-result)]
      (println (str (color/get-ansi :green) "Tier locked to: " color/RESET (router/tier-label tier)))
      (println (str (color/get-ansi :green) "Tier set to: " color/RESET "auto")))
    {:session new-session}))

(defmethod handle-command :default [session reader cmd-result]
  (let [processed-input (:input cmd-result)]
    (if processed-input
      (let [agent-opts      (get-agent-config session processed-input)
            _               (reset! state/current-tier (:active-tier agent-opts))
            updated-session (run-turn-with-ui session [{:role :user :content processed-input}] agent-opts)
            follow-ups      (follow-up-tool/pop-all!)]
        {:session (if (seq follow-ups)
                    (interact/process-follow-ups updated-session reader follow-ups agent-opts)
                    updated-session)})
      {:session session})))

;; --- 交互式主循环 ---

(defn run-interactive-mode [session]
  (tui/start-spinner-loop!)
  (let [reader @term/line-reader]
    (try
      (loop [current-session session]
        (when-let [input (interact/read-user-input reader current-session)]
          (if (or (str/blank? input) (#{"exit" "quit"} (str/lower-case input)))
            (println "Goodbye!")
            (let [cmd-result (sc/process-user-input current-session input)
                  result     (handle-command current-session reader cmd-result)]
              (recur (:session result))))))
      (finally
        (tui/stop-spinner-loop!)))))

;; --- 程序入口 ---

(defn -main [& args]
  (load-settings!)
  (let [{:keys [options arguments exit-message ok?]} (cli/parse-args args)]
    (if exit-message
      (do (println exit-message) (System/exit (if ok? 0 1)))
      (let [session (create-session options)]
        (if (seq arguments)
          (let [input           (str/join " " arguments)
                cmd-result      (sc/process-user-input session input)
                processed-input (:input cmd-result)
                agent-opts      (get-agent-config session processed-input)]
            (when processed-input
              (run-turn-with-ui session [{:role :user :content processed-input}] agent-opts)))
          (do
            (logo/print-welcome-logo!)
            (run-interactive-mode session)))))))
