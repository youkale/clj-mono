(ns mono.ai.providers.openai
  (:require [mono.ai.protocols :refer [AIProvider]]
            [mono.ai.utils.sse :as sse]
            [clj-http.client :as http]
            [cheshire.core :as json]
            [mono.logger :as log]
            [clojure.string :as str]))

(defn- message->openai [msg]
  (case (:role msg)
    :user {:role "user" :content (:content msg)}
    :assistant {:role "assistant"
                :content (if (string? (:content msg))
                           (:content msg)
                           (mapv (fn [c] (if (= (:type c) :text) (:text c) c)) (:content msg)))}
    :toolResult {:role "tool"
                 :tool_call_id (:toolCallId msg)
                 :content (str/join "\n" (map :text (:content msg)))}
    nil))

(defn- handle-openai-event
  [sse-event on-event assistant-state-atom]
  (let [data (:data sse-event)]
    (if (= data "[DONE]")
      (on-event {:type :done :message @assistant-state-atom})
      (let [json-data (try (json/parse-string data true) (catch Exception _ nil))
            choice (first (:choices json-data))
            delta (:delta choice)]
        (when delta
          ;; Handle text delta
          (when-let [content (:content delta)]
            (swap! assistant-state-atom update :content (fn [c] (str (or c "") content)))
            (on-event {:type :text-delta
                       :delta content
                       :partial (update @assistant-state-atom :content (fn [c] [{:type :text :text c}]))}))

          ;; Handle tool calls
          (when-let [tool-calls (:tool_calls delta)]
            (doseq [tc tool-calls]
              (let [idx (:index tc)]
                (if-let [id (:id tc)]
                  ;; New tool call started
                  (swap! assistant-state-atom update :tool-calls conj {:id id :name (get-in tc [:function :name]) :arguments ""})
                  ;; Arguments chunk
                  (swap! assistant-state-atom update-in [:tool-calls idx :arguments] str (get-in tc [:function :arguments])))))))))))

(defrecord OpenAIProvider [api-key]
  AIProvider
  (stream-simple [this model context options]
    (let [url (str (or (:baseUrl model) "https://api.openai.com") "/v1/chat/completions")
          on-event (:on-event options (fn [_]))
          system-prompt (:systemPrompt context)
          messages (cond-> []
                     system-prompt (conj {:role "system" :content system-prompt})
                     true (into (filterv some? (map message->openai (:messages context)))))
          tools (mapv (fn [t] {:type "function" :function {:name (:name t) :description (:description t) :parameters (:input_schema t)}})
                      (:tools context))
          payload (cond-> {:model (:id model)
                           :messages messages
                           :stream true}
                    (seq tools) (assoc :tools tools))
          assistant-state (atom {:role :assistant :content "" :tool-calls []})]

      (log/debug "Starting OpenAI stream for model:" (:id model))

      (try
        (http/post url
                   {:headers {"Authorization" (str "Bearer " api-key)
                              "Content-Type" "application/json"}
                    :body (json/generate-string payload)
                    :as :stream
                    :async? false}
                   (fn [response]
                     (sse/parse-sse-stream (:body response)
                                          #(handle-openai-event % on-event assistant-state))))
        (catch Exception e
          (log/error "OpenAI stream failed:" (.getMessage e))
          (on-event {:type :error :error {:message (.getMessage e)}}))))))

(defn make-provider [api-key]
  (->OpenAIProvider api-key))
