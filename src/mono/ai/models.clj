(ns mono.ai.models
  (:require [mono.ai.env-api-keys :as api-keys]))

(defn get-model [provider model-id]
  (let [p-key (if (keyword? provider) provider (keyword provider))]
    {:id       model-id
     :api      (or (:api-kind (get api-keys/provider->env-var p-key)) :openai-chat)
     :provider provider
     :cost     {:input 0.0 :output 0.0}}))

(defn calculate-cost [model usage]
  (let [cost-cfg (:cost model)
        input (* (/ (:input cost-cfg 0) 1000000.0) (:input usage 0))
        output (* (/ (:output cost-cfg 0) 1000000.0) (:output usage 0))
        cache-read (* (/ (:cache-read cost-cfg 0) 1000000.0) (:cache-read usage 0))
        cache-write (* (/ (:cache-write cost-cfg 0) 1000000.0) (:cache-write usage 0))]
    {:input       input
     :output      output
     :cache-read  cache-read
     :cache-write cache-write
     :total       (+ input output cache-read cache-write)}))
