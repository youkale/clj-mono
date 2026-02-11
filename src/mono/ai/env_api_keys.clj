(ns mono.ai.env-api-keys)

(defonce manual-keys (atom {}))

(def provider->env-var
  {:anthropic  {:api-key  "ANTHROPIC_API_KEY"
                :base-url "ANTHROPIC_BASE_URL"
                :api-kind :anthropic-messages}
   :openai     {:api-key  "OPENAI_API_KEY"
                :base-url "OPENAI_BASE_URL"
                :api-kind :openai-chat}
   :google     {:api-key  "GOOGLE_API_KEY"
                :base-url "GOOGLE_BASE_URL"
                :api-kind :gemini-chat}
   :openrouter {:api-key  "OPENROUTER_API_KEY"
                :base-url "OPENROUTER_BASE_URL"
                :api-kind :openai-chat}})

(defn- normalize-id [id]
  (if (keyword? id) id (keyword id)))

(defn set-env-config! [provider config]
  (swap! manual-keys update (normalize-id provider) merge config))

(defn set-api-key! [provider key]
  (set-env-config! provider {:api-key key}))

(defn set-base-url! [provider url]
  (set-env-config! provider {:base-url url}))

(defn get-env-config [provider-id]
  (let [p-name (normalize-id provider-id)
        env-info (get provider->env-var p-name)
        env-config {:api-key  (when-let [k (:api-key env-info)] (System/getenv k))
                    :base-url (when-let [b (:base-url env-info)] (System/getenv b))
                    :api-kind (:api-kind env-info)}
        manual-config (get @manual-keys p-name)]
    (merge env-config manual-config)))

