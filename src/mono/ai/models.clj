(ns mono.ai.models)

(def models
  {"anthropic"
   {"claude-opus-4-6"
    {:id             "claude-opus-4-6"
     :name           "Claude 4.6 Opus"
     :api            :anthropic-messages
     :provider       "anthropic"
     :reasoning      true
     :input          [:text :image]
     :cost           {:input 15.0 :output 75.0 :cacheRead 3.75 :cacheWrite 18.75}
     :context-window 200000
     :max-tokens     8192}
    "claude-sonnet-4-5-20250929"
    {:id             "claude-sonnet-4-5-20250929"
     :name           "Claude 4.5 Sonnet"
     :api            :anthropic-messages
     :provider       "anthropic"
     :reasoning      true
     :input          [:text :image]
     :cost           {:input 3.0 :output 15.0 :cacheRead 1.25 :cacheWrite 3.75}
     :context-window 200000
     :max-tokens     8192}
    "claude-haiku-4-5-20251001"
    {:id             "claude-haiku-4-5-20251001"
     :name           "Claude 4.5 Haiku"
     :api            :anthropic-messages
     :provider       "anthropic"
     :reasoning      false
     :input          [:text :image]
     :cost           {:input 0.25 :output 1.25 :cacheRead 0.03 :cacheWrite 0.125}
     :context-window 200000
     :max-tokens     8192}
    "claude-3-5-sonnet-20241022"
    {:id             "claude-3-5-sonnet-20241022"
     :name           "Claude 3.5 Sonnet (v2)"
     :api            :anthropic-messages
     :provider       "anthropic"
     :reasoning      true
     :input          [:text :image]
     :cost           {:input 3.0 :output 15.0 :cacheRead 0.3 :cacheWrite 3.75}
     :context-window 200000
     :max-tokens     8192}}
   "openai"
   {"o1"
    {:id             "o1"
     :name           "o1"
     :api            :openai-chat
     :provider       "openai"
     :reasoning      true
     :input          [:text :image]
     :cost           {:input 15.0 :output 60.0}
     :context-window 200000
     :max-tokens     32768}
    "o3-mini"
    {:id             "o3-mini"
     :name           "o3-mini"
     :api            :openai-chat
     :provider       "openai"
     :reasoning      true
     :input          [:text]
     :cost           {:input 1.1 :output 4.4}
     :context-window 200000
     :max-tokens     32768}
    "gpt-4o"
    {:id             "gpt-4o"
     :name           "GPT-4o"
     :api            :openai-chat
     :provider       "openai"
     :reasoning      true
     :input          [:text :image]
     :cost           {:input 2.5 :output 10.0}
     :context-window 128000
     :max-tokens     4096}}
   "google"
   {"gemini-2.0-pro-exp"
    {:id             "gemini-2.0-pro-exp"
     :name           "Gemini 2.0 Pro (Exp)"
     :api            :gemini-chat
     :provider       "google"
     :reasoning      true
     :input          [:text :image]
     :cost           {:input 1.25 :output 5.0}
     :context-window 2000000
     :max-tokens     8192}
    "gemini-2.0-flash"
    {:id             "gemini-2.0-flash"
     :name           "Gemini 2.0 Flash"
     :api            :gemini-chat
     :provider       "google"
     :reasoning      false
     :input          [:text :image]
     :cost           {:input 0.1 :output 0.4}
     :context-window 1000000
     :max-tokens     8192}}})

(defn get-model [provider model-id]
  (get-in models [provider model-id]))

(defn get-providers []
  (keys models))

(defn get-models [provider]
  (vals (get models provider {})))

(defn calculate-cost [model usage]
  (let [cost-cfg (:cost model)
        input (* (/ (:input cost-cfg) 1000000.0) (:input usage 0))
        output (* (/ (:output cost-cfg) 1000000.0) (:output usage 0))
        cache-read (* (/ (:cacheRead cost-cfg) 1000000.0) (:cacheRead usage 0))
        cache-write (* (/ (:cacheWrite cost-cfg) 1000000.0) (:cacheWrite usage 0))]
    {:input       input
     :output      output
     :cache-read  cache-read
     :cache-write cache-write
     :total       (+ input output cache-read cache-write)}))

(defn supports-xhigh? [model]
  (let [id (:id model)
        api (:api model)]
    (or (and id (or (.contains id "gpt-5") (.contains id "o1") (.contains id "o3")))
        (and (= api :anthropic-messages)
             (or (.contains id "opus-4-6") (.contains id "opus-4.6"))))))
