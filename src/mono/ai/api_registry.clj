(ns mono.ai.api-registry
  (:require [mono.ai.providers.anthropic :as anthropic]
            [mono.ai.providers.openai :as openai]
            [mono.ai.providers.google :as google]
            [mono.logger :as log]))

(defn get-provider [model api-key]
  (case (:api model)
    :anthropic-messages (anthropic/make-provider api-key)
    :openai-chat (openai/make-provider api-key)
    :gemini-chat (google/make-provider api-key)
    (log/error "Unknown API type:" (:api model))))
