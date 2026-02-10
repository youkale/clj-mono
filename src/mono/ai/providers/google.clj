(ns mono.ai.providers.google
  (:require [mono.ai.protocols :refer [AIProvider]]
            [mono.ai.utils.sse :as sse]
            [clj-http.client :as http]
            [cheshire.core :as json]
            [mono.logger :as log]
            [clojure.string :as str]))

(defn- message->google [msg]
  (case (:role msg)
    :user {:role  "user"
           :parts [{:text (if (string? (:content msg))
                            (:content msg)
                            (str/join "" (map :text (:content msg))))}]}
    :assistant {:role  "model"
                :parts [{:text (if (string? (:content msg))
                                 (:content msg)
                                 (str/join "" (map :text (:content msg))))}]}
    :toolResult {:role  "function"
                 :parts [{:functionResponse {:name     (:toolName msg)
                                             :response {:result (str/join "" (map :text (:content msg)))}}}]}
    nil))

(defn- handle-google-event
  [sse-event on-event assistant-state-atom]
  (let [data (:data sse-event)]
    (when (map? data)
      (let [candidate (first (:candidates data))
            content (:content candidate)
            parts (:parts content)]
        (doseq [part parts]
          ;; Handle text delta
          (when-let [text (:text part)]
            (swap! assistant-state-atom update :content (fn [c] (str (or c "") text)))
            (on-event {:type    :text-delta
                       :delta   text
                       :partial (update @assistant-state-atom :content (fn [c] [{:type :text :text c}]))}))

          ;; Handle function calls
          (when-let [fc (:functionCall part)]
            (swap! assistant-state-atom update :tool-calls conj
                   {:id        (str "call_" (random-uuid))
                    :name      (:name fc)
                    :arguments (:args fc)})))

        ;; Check if done
        (when (= (:finishReason candidate) "STOP")
          (on-event {:type :done :message @assistant-state-atom}))))))

(defrecord GoogleProvider [api-key]
  AIProvider
  (stream-simple [this model context options]
    (let [model-id (:id model)
          url (str (or (:baseUrl model) "https://generativelanguage.googleapis.com/v1beta/models/")
                   model-id ":streamGenerateContent?alt=sse")
          on-event (:on-event options (fn [_]))
          system-instruction (when-let [sys (:systemPrompt context)]
                               {:parts [{:text sys}]})
          contents (filterv some? (map message->google (:messages context)))
          tools (when (seq (:tools context))
                  [{:function_declarations
                    (mapv (fn [t] {:name        (:name t)
                                   :description (:description t)
                                   :parameters  (:input_schema t)})
                          (:tools context))}])
          payload (cond-> {:contents contents}
                          system-instruction (assoc :system_instruction system-instruction)
                          tools (assoc :tools tools))
          assistant-state (atom {:role :assistant :content "" :tool-calls []})]

      (log/debug "Starting Google stream for model:" model-id)

      (try
        (http/post url
                   {:query-params {"key" api-key}
                    :headers      {"Content-Type" "application/json"}
                    :body         (json/generate-string payload)
                    :as           :stream
                    :async?       false}
                   (fn [response]
                     (sse/parse-sse-stream (:body response)
                                           #(handle-google-event % on-event assistant-state))))
        (catch Exception e
          (log/error "Google stream failed:" (.getMessage e))
          (on-event {:type :error :error {:message (.getMessage e)}}))))))

(defn make-provider [api-key]
  (->GoogleProvider api-key))
