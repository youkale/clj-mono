(ns mono.ai.types)

;; Message types
;; UserMessage: {:role :user :content [...] :timestamp long}
;; AssistantMessage: {:role :assistant :content [...] :usage {...} :stop-reason keyword ...}
;; ToolResultMessage: {:role :tool-result :tool-call-id string ...}

;; Content types
;; TextContent: {:type :text :text string}
;; ThinkingContent: {:type :thinking :thinking string}
;; ImageContent: {:type :image :data string :mime-type string}
;; ToolCall: {:type :tool-call :id string :name string :arguments {...}}

;; Event types for streaming
;; {:type :start :partial assistant-msg}
;; {:type :text-delta :delta string :partial assistant-msg}
;; {:type :done :message assistant-msg}
;; {:type :error :error assistant-msg}

(defn make-usage [input output & {:keys [cache-read cache-write] :or {cache-read 0 cache-write 0}}]
  {:input input
   :output output
   :cache-read cache-read
   :cache-write cache-write
   :total-tokens (+ input output cache-read cache-write)
   :cost {:input 0.0 :output 0.0 :cache-read 0.0 :cache-write 0.0 :total 0.0}})
