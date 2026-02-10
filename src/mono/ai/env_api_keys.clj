(ns mono.ai.env-api-keys
  (:require [clojure.string :as str]))

(def provider->env-var
  {"anthropic"      "ANTHROPIC_API_KEY"
   "openai"         "OPENAI_API_KEY"
   "google"         "GOOGLE_API_KEY"
   "amazon-bedrock" ["AWS_ACCESS_KEY_ID" "AWS_SECRET_ACCESS_KEY"]})

(defn get-api-key [provider]
  (let [env-var (get provider->env-var provider)]
    (if (vector? env-var)
      ;; For providers that need multiple keys (like Bedrock), we'll need a more complex return
      ;; but for now we follow the existing pattern
      (System/getenv (first env-var))
      (System/getenv env-var))))
