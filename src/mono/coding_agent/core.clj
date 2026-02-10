(ns mono.coding-agent.core
  (:require [mono.agent.core :as agent]
            [mono.coding-agent.cli :as cli]
            [mono.coding-agent.skills :as skills]
            [mono.coding-agent.slash-commands :as sc]
            [mono.tui.core :as tui]
            [mono.tui.components :as comps]
            [clojure.string :as str])
  (:import [org.fusesource.jansi AnsiConsole]))

(defonce settings (atom {}))
(defonce active-spinner (atom nil))

(defn load-settings! []
  (AnsiConsole/systemInstall)
  (reset! settings {:default-model "anthropic/claude-3-5-sonnet-20240620"
                    :default-provider "anthropic"}))

(defn create-session [options]
  {:id (random-uuid)
   :messages []
   :model-id (:model options (:default-model @settings))
   :provider-id (:provider options (:default-provider @settings))
   :skills (skills/load-skills)})

(defn- stop-spinner! []
  (when-let [s @active-spinner]
    (tui/remove-component! s)
    (reset! active-spinner nil)))

(defn- start-spinner! [label]
  (stop-spinner!)
  (let [s (comps/make-spinner label (atom 0))]
    (reset! active-spinner s)
    (tui/add-component! s)))

(defn- handle-agent-event [event]
  (case (:type event)
    :turn_start
    (start-spinner! "Claude is thinking...")

    :text-delta
    (do
      (stop-spinner!)
      (print (:delta event))
      (flush))

    :tool_execution_start
    (start-spinner! (str "Executing tool: " (:tool-name event) "..."))

    :turn_end
    (stop-spinner!)

    :agent_end
    (do
      (stop-spinner!)
      (println "\n--- Task finished ---"))

    nil))

(defn run-interactive-mode [session]
  (tui/start-spinner-loop!)
  (println "Interactive mode started. Type 'exit' or 'quit' to stop.")
  (loop [current-session session]
    (print "\n> ")
    (flush)
    (let [input (read-line)]
      (if (or (str/blank? input) (#{"exit" "quit"} (str/lower-case input)))
        (println "Goodbye!")
        (let [processed-input (sc/process-user-input (:skills current-session) input)
              prompts [{:role :user :content processed-input}]
              config {:on-event handle-agent-event}
              context {:messages (:messages current-session)
                       :skills (:skills current-session)
                       :model {:id (:model-id current-session)
                               :provider (:provider-id current-session)}}
              new-messages (agent/agent-loop prompts context config)]
          (recur (update current-session :messages into new-messages)))))))

(defn -main [& args]
  (load-settings!)
  (let [{:keys [options arguments exit-message ok?]} (cli/parse-args args)]
    (if exit-message
      (do (println exit-message) (System/exit (if ok? 0 1)))
      (let [session (create-session options)]
        (if (seq arguments)
          ;; One-off command mode
          (let [input (str/join " " arguments)
                processed-input (sc/process-user-input (:skills session) input)
                prompts [{:role :user :content processed-input}]
                config {:on-event handle-agent-event}
                context {:messages []
                         :skills (:skills session)
                         :model {:id (:model-id session)
                                 :provider (:provider-id session)}}]
            (agent/agent-loop prompts context config))
          ;; Interactive mode
          (run-interactive-mode session))))))
