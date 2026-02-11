(ns mono.agent.context
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [mono.ai.utils.tokens :as tokens]))

(def CONTEXT-LIMIT 100000) ;; Example limit for pruning
(def KEEP-LAST-MESSAGES 10)

(defn- generate-id []
  (str (random-uuid)))

(defn- format-content [content]
  (if (string? content)
    content
    (str/join "\n"
      (for [block content]
        (case (:type block)
          "text"        (:text block)
          :text         (:text block)
          "tool_use"    (str "Used tool '" (:name block) "' with args.")
          :tool-use     (str "Used tool '" (:name block) "' with args.")
          "tool_result" (str "Tool result: " (or (:text (first (:content block))) "..."))
          :tool-result  (str "Tool result: " (or (:text (first (:content block))) "..."))
          (str block))))))

(defn- role->str [role]
  (if (keyword? role) (name role) (str role)))

(defn add-message [history role content & [parent-id]]
  (let [id (generate-id)]
    (conj history {:id        id
                   :role      role
                   :content   content
                   :parent-id parent-id
                   :timestamp (System/currentTimeMillis)})))

(defn get-branch
  "Get the chain of messages ending at message-id."
  [history message-id]
  (let [msg-map (into {} (map (juxt :id identity) history))]
    (loop [current-id message-id
           branch ()]
      (if-let [msg (get msg-map current-id)]
        (recur (:parent-id msg) (conj branch msg))
        (vec branch)))))

(defn get-leaves
  "Get all leaf messages in the tree."
  [history]
  (let [parent-ids (into #{} (map :parent-id history))]
    (filter #(not (contains? parent-ids (:id %))) history)))

(defn should-prune? [messages]
  ;; Fix: guard each individual token count against nil before summing
  (let [token-counts (map tokens/message-tokens messages)]
    (if (every? number? token-counts)
      (> (reduce + token-counts) CONTEXT-LIMIT)
      false)))

(defn summarize-history
  "Uses the agent's model to summarize the intermediate history."
  [messages summarize-fn]
  (if (seq messages)
    (let [prompt (str "Summarize the following conversation history concisely. "
                      "Focus on what was achieved and the current state of the codebase. "
                      "History:\n"
                      (str/join "\n"
                        (map #(str "[" (role->str (:role %)) "] " (format-content (:content %)))
                             messages)))]
      (summarize-fn prompt))
    "No previous history."))

(defn- is-tool-use? [msg]
  (let [content (:content msg)]
    (and (sequential? content)
         (some #(or (= (:type %) :tool-use) (= (:type %) "tool_use")) content))))

(defn- is-tool-result? [msg]
  (let [content (:content msg)]
    (and (sequential? content)
         (some #(or (= (:type %) :tool-result) (= (:type %) "tool_result")) content))))

(defn- find-safe-cut-point
  "Finds an index in `messages` where it's safe to split for summarization.
   Traverses backwards from the default split index to ensure tool calls are not severed.
   Returns nil if no safe cut point can be found (i.e. cannot summarize anything)."
  [messages default-idx]
  (loop [idx default-idx]
    (if (<= idx 0)
      nil  ;; Fix: return nil instead of 0 to signal "cannot cut"
      (let [msg      (nth messages idx)
            prev-msg (nth messages (dec idx))]
        (if (or (is-tool-result? msg) (is-tool-use? prev-msg))
          ;; Don't cut between tool use and tool result, or inside a sequence of tool outputs
          (recur (dec idx))
          idx)))))

(defn compact-messages
  [messages summarize-fn]
  (if (should-prune? messages)
    (let [system-msg        (first (filter #(= (:role %) :system) messages))
          others            (vec (filter #(not= (:role %) :system) messages))
          target-keep       (min KEEP-LAST-MESSAGES (count others))
          default-split-idx (- (count others) target-keep)
          safe-split-idx    (find-safe-cut-point others default-split-idx)]
      ;; Fix: if no safe cut point exists, return messages unchanged to avoid
      ;; infinite loop (inserting empty summaries) or cutting mid-tool-sequence
      (if (nil? safe-split-idx)
        (do
          (log/warn "Cannot find a safe cut point for context pruning; skipping compaction.")
          messages)
        (let [to-summarize  (subvec others 0 safe-split-idx)
              recent        (subvec others safe-split-idx)
              summary-text  (summarize-history to-summarize summarize-fn)]
          ;; Fix 4: if summarizer returns nil, skip compaction to avoid polluting context
          (if (nil? summary-text)
            (do (log/warn "Summarizer returned nil; skipping compaction.")
                messages)
            (let [summary-id      (generate-id)
                  parent-id       (:parent-id (first to-summarize))
                  summary-msg     {:id        summary-id
                                   :role      :user
                                   :content   (str "Below is a summary of the conversation so far:\n\n"
                                                   summary-text
                                                   "\n\nPlease continue based on this summary.")
                                   :parent-id parent-id
                                   :timestamp (System/currentTimeMillis)}
                  adjusted-recent (if (seq recent)
                                    (assoc (first recent) :parent-id summary-id)
                                    recent)]
              (log/info "Pruning context: summarized " (count to-summarize) " messages.")
              (vec (concat (when system-msg [system-msg])
                           [summary-msg]
                           (if (seq recent)
                             (into [adjusted-recent] (rest recent))
                             []))))))))
    messages))
