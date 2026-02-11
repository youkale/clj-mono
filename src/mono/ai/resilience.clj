(ns mono.ai.resilience
  (:require [again.core :as again]
            [clojure.tools.logging :as log]))

(def ^:private retry-strategy
  "最多重试 4 次（共 5 次尝试），指数退避：1s 2s 4s 8s"
  (again/max-retries 4 (again/multiplicative-strategy 1000 2)))

(defn- make-retry-callback
  [provider-name]
  (fn [{::again/keys [attempts status exception]}]
    (case status
      :retry
      (log/warn (str "[" provider-name "] API call failed, retrying...")
                {:attempt attempts
                 :error (ex-message exception)})

      :failure
      (log/error (str "[" provider-name "] API call failed after all retries")
                 {:attempts attempts
                  :error (ex-message exception)})

      nil)))

(defn call-with-resilience
  "Executes the given thunk with retry logic (up to 3 total attempts, 1s wait).
   provider-name should be a string or keyword like 'anthropic', 'openai', etc."
  [provider-name thunk]
  (again/with-retries
    {::again/strategy retry-strategy
     ::again/callback (make-retry-callback (name provider-name))}
    (thunk)))
