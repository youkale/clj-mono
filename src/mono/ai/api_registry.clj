(ns mono.ai.api-registry
  (:require [clojure.tools.logging :as log]
            [mono.ai.providers.anthropic :as anthropic]
            [mono.ai.providers.google :as google]
            [mono.ai.providers.openai :as openai]))

(defn get-provider [{:keys [api-kind api-key base-url]}]
  (case api-kind
    :anthropic-messages (anthropic/make-provider api-key base-url)
    :openai-chat (openai/make-provider api-key base-url)
    :gemini-chat (google/make-provider api-key base-url)
    (log/error "Unknown API type: " api-kind)))
