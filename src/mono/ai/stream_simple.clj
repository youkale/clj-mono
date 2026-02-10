(ns mono.ai.stream-simple
  (:require [mono.ai.api-registry :as registry]
            [mono.ai.protocols :as proto]
            [mono.logger :as log]))

(defn stream-simple
  "High-level entry point to stream messages from any supported model."
  [model context options]
  (let [api-type (:api model)
        api-key (or (:apiKey options)
                    (System/getenv "API_KEY")) ;; Fallback if not provided
        provider (registry/get-provider api-type api-key)]
    (if provider
      (proto/stream-simple provider model context options)
      (do
        (log/error "Could not find provider for model" (:id model))
        [{:type :error :error "No provider available"}]))))
