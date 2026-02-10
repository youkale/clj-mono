(ns mono.ai.providers.anthropic
  (:require [mono.ai.protocols :refer [AIProvider]]
            [mono.ai.utils.sse :as sse]
            [cheshire.core :as json]
            [clj-http.client :as http]
            [mono.logger :as log]))

(defn- message->anthropic [msg]
  (case (:role msg)
    :user {:role "user" :content (:content msg)}
    :assistant {:role "assistant" :content (:content msg)}
    :toolResult {:role "user"
                 :content (mapv (fn [item]
                                  {:type "tool_result"
                                   :tool_use_id (:toolCallId msg)
                                   :content (:text item)})
                                (:content msg))}
    nil))

(defn- handle-anthropic-event
  "Maps Anthropic SSE events to internal agent events."
  [sse-event on-event assistant-state-atom]
  (let [data (:data sse-event)]
    (case (:type data)
      "message_start"
      (let [msg {:role :assistant
                 :content []
                 :model (get-in data [:message :model])
                 :usage (get-in data [:message :usage])}]
        (reset! assistant-state-atom msg)
        (on-event {:type :start :partial msg}))

      "content_block_start"
      (let [block (:content_block data)
            index (:index data)]
        (swap! assistant-state-atom update :content conj
               (case (:type block)
                 "text" {:type :text :text ""}
                 "tool_use" {:type :toolCall :id (:id block) :name (:name block) :arguments {}}
                 block)))

      "content_block_delta"
      (let [delta (:delta data)
            index (:index data)]
        (case (:type delta)
          "text_delta"
          (let [text (:text delta)]
            (swap! assistant-state-atom update-in [:content index :text] str text)
            (on-event {:type :text-delta :delta text :partial @assistant-state-atom}))

          "input_json_delta"
          (let [partial-json (:partial_json delta)]
            (swap! assistant-state-atom update-in [:content index :partial-json] str partial-json))

          nil))

      "content_block_stop"
      (let [index (:index data)
            block (get-in @assistant-state-atom [:content index])]
        (when (= (:type block) :toolCall)
          (let [args (try (json/parse-string (:partial-json block) true) (catch Exception _ {}))]
            (swap! assistant-state-atom assoc-in [:content index :arguments] args))))

      "message_delta"
      (when-let [usage (:usage data)]
        (swap! assistant-state-atom assoc :usage usage))

      "message_stop"
      (on-event {:type :done :message @assistant-state-atom})

      "error"
      (on-event {:type :error :error (:error data)})

      nil)))

(defrecord AnthropicProvider [api-key]
  AIProvider
  (stream-simple [this model context options]
    (let [url (str (or (:baseUrl model) "https://api.anthropic.com") "/v1/messages")
          on-event (:on-event options (fn [_]))
          system-prompt (:systemPrompt context)
          messages (filterv some? (map message->anthropic (:messages context)))
          tools (:tools context)
          payload (cond-> {:model (:id model)
                           :max_tokens (or (:maxTokens options) (:maxTokens model) 1024)
                           :messages messages
                           :stream true}
                    system-prompt (assoc :system system-prompt)
                    tools (assoc :tools tools))
          assistant-state (atom {:content []})]

      (log/debug "Starting Anthropic stream for model:" (:id model))

      (try
        (http/post url
                   {:headers {"x-api-key" api-key
                              "anthropic-version" "2023-06-01"
                              "content-type" "application/json"}
                    :body (json/generate-string payload)
                    :as :stream
                    :async? false}
                   (fn [response]
                     (sse/parse-sse-stream (:body response)
                                          #(handle-anthropic-event % on-event assistant-state))))
        (catch Exception e
          (log/error "Anthropic stream failed:" (.getMessage e))
          (on-event {:type :error :error {:message (.getMessage e)}}))))))

(defn make-provider [api-key]
  (->AnthropicProvider api-key))
