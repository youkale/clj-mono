(ns mono.app
  (:require [mono.logger :as log]
            [mono.ai.models :as models]
            [clojure.string :as str])
  (:gen-class))

(defn simulate-streaming
  "Simulates the word-by-word display common in LLM interfaces"
  [text]
  (print "[ASSISTANT] ")
  (doseq [word (str/split text #" ")]
    (print (str word " "))
    (flush)
    (Thread/sleep 100))
  (println))

(defn -main
  "Main entry point"
  [& args]
  (log/info "Starting clj-mono project...")

  ;; Example of how the new streaming architecture would be used
  (let [model (models/get-model "anthropic" "claude-3-5-sonnet-20240620")
        context {:systemPrompt "You are a helpful assistant."
                 :messages [{:role :user :content "Hello!"}]}
        options {:on-event (fn [event]
                             (case (:type event)
                               :start (print "[ASSISTANT] ")
                               :text-delta (do (print (:delta event)) (flush))
                               :done (println "\n[DONE]")
                               :error (log/error "Stream error:" (:error event))
                               nil))}]
    (log/info "Testing SSE streaming architecture (simulated or real if API key exists)...")
    ;; In a real environment with ANTHROPIC_API_KEY, this would perform a real stream
    ;; ai/stream-simple will call the provider which now uses our sse/parse-sse-stream
    )

  (log/info "Initialization complete!"))
