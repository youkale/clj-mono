(ns mono.agent.context
  (:require [mono.ai.utils.tokens :as tokens]
            [mono.logger :as log]
            [clojure.string :as str]))

(def CONTEXT-LIMIT 100000) ;; Example limit for pruning
(def KEEP-LAST-MESSAGES 10)

(defn should-prune? [messages]
  (let [total-tokens (reduce + (map tokens/message-tokens messages))]
    (> total-tokens CONTEXT-LIMIT)))

(defn summarize-history
  "Uses the agent's model to summarize the intermediate history."
  [messages summarize-fn]
  (if (seq messages)
    (let [prompt (str "Summarize the following conversation history concisely. "
                      "Focus on what was achieved and the current state of the codebase. "
                      "History:\n"
                      (str/join "\n" (map #(str "[" (:role %) "] " (:content %)) messages)))]
      (summarize-fn prompt))
    "No previous history."))

(defn compact-messages
  [messages summarize-fn]
  (if (should-prune? messages)
    (let [system-msg (first (filter #(= (:role %) :system) messages))
          others (filter #(not= (:role %) :system) messages)
          to-summarize (drop-last KEEP-LAST-MESSAGES others)
          recent (take-last KEEP-LAST-MESSAGES others)
          summary-text (summarize-history to-summarize summarize-fn)
          summary-msg {:role :user
                       :content (str "Below is a summary of the conversation so far:\n\n"
                                     summary-text
                                     "\n\nPlease continue based on this summary.")}]
      (log/info "Pruning context: summarized" (count to-summarize) "messages.")
      (vec (concat (when system-msg [system-msg])
                   [summary-msg]
                   recent)))
    messages))
