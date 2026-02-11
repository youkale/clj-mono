(ns mono.ai.providers.anthropic
  (:require [cheshire.core :as json]
            [babashka.http-client :as http]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [mono.ai.protocols :refer [AIProvider]]
            [mono.ai.resilience :as resilience]
            [mono.ai.utils.sse :as sse]))

(defn- message->anthropic [msg]
  (case (:role msg)
    :user {:role "user" :content (:content msg)}
    :assistant (let [content (:content msg)]
                 {:role "assistant"
                  :content (if (string? content)
                             content
                             (mapv (fn [item]
                                     (case (:type item)
                                       :text     {:type "text" :text (:text item)}
                                       :tool-call {:type  "tool_use"
                                                  :id    (:id item)
                                                  :name  (:name item)
                                                  :input (or (:arguments item) {})}
                                       item))
                                   content))})
    :tool-result {:role    "user"
                 :content (mapv (fn [item]
                                  {:type        "tool_result"
                                   :tool_use_id (:tool-call-id msg)
                                   :content     (:text item)})
                                (:content msg))}
    nil))

(defmulti ^:private handle-anthropic-event
          (fn [sse-event _ _] (some-> (get-in sse-event [:data :type])
                                      keyword)))

(defmethod handle-anthropic-event :message_start
  [sse-event on-event assistant-state-atom]
  (let [data (:data sse-event)
        msg {:role    :assistant
             :content []
             :model   (get-in data [:message :model])
             :usage   (get-in data [:message :usage])}]
    (swap! assistant-state-atom merge msg)
    (on-event {:type :start :partial msg})))

(defmethod handle-anthropic-event :content_block_start
  [sse-event _ assistant-state-atom]
  (let [data (:data sse-event)
        block (:content_block data)]
    (swap! assistant-state-atom update :content conj
           (case (:type block)
             "text" {:type :text :text ""}
             "tool_use" {:type :tool-call :id (:id block) :name (:name block) :arguments {}}
             block))))

(defmethod handle-anthropic-event :content_block_delta
  [sse-event on-event assistant-state-atom]
  (let [data (:data sse-event)
        delta (:delta data)
        index (:index data)]
    (case (:type delta)
      "text_delta"
      (let [text (:text delta)]
        (swap! assistant-state-atom update-in [:content index :text] str text)
        (on-event {:type :text-delta :delta text :partial @assistant-state-atom}))

      "input_json_delta"
      (let [partial-json (:partial_json delta)]
        (swap! assistant-state-atom update-in [:content index :partial-json] str partial-json))

      nil)))

(defmethod handle-anthropic-event :content_block_stop
  [sse-event _ assistant-state-atom]
  (let [data (:data sse-event)
        index (:index data)
        block (get-in @assistant-state-atom [:content index])]
    (when (= (:type block) :tool-call)
      (let [args (try (json/parse-string (:partial-json block) true) (catch Exception _ {}))]
        (swap! assistant-state-atom assoc-in [:content index :arguments] args)))))

(defmethod handle-anthropic-event :message_delta
  [sse-event _ assistant-state-atom]
  (let [data (:data sse-event)]
    (when-let [usage (:usage data)]
      (swap! assistant-state-atom assoc :usage usage))))

(defmethod handle-anthropic-event :message_stop
  [_ on-event assistant-state-atom]
  (let [state @assistant-state-atom
        started-at (:started-at state)
        duration-ms (when started-at (- (System/currentTimeMillis) started-at))]
    (on-event {:type :api-response
               :provider "anthropic"
               :model (:model state)
               :usage (:usage state)
               :duration-ms duration-ms})
    (on-event {:type :done :message state})))

(defmethod handle-anthropic-event :error
  [sse-event on-event _]
  (on-event {:type :error :error (get-in sse-event [:data :error])}))

(defmethod handle-anthropic-event :default [_ _ _] nil)

(defn- build-url [base-url]
  (let [base (or base-url "https://api.anthropic.com")]
    (if (or (str/ends-with? base "/v1/messages")
            (str/includes? base "/v1/messages"))
      base
      (if (or (str/ends-with? base "/v1")
              (str/includes? base "/v1/"))
        (str base "/messages")
        (str base "/v1/messages")))))

(defrecord AnthropicProvider [api-key base-url]
  AIProvider
  (stream-simple [this model context options]
    (let [url (build-url (or (:base-url model) base-url))
          on-event (:on-event options (fn [_]))
          system-prompt (:system-prompt context)
          messages (filterv some? (map message->anthropic (:messages context)))
          tools (:tools context)
          payload (cond-> {:model      (:id model)
                           :max_tokens (or (:max-tokens options) (:max-tokens model) 1024)
                           :messages   messages
                           :stream     true}
                          system-prompt (assoc :system system-prompt)
                          tools (assoc :tools tools))
          started-at (System/currentTimeMillis)
          assistant-state (atom {:content []
                                 :started-at started-at
                                 :model (:id model)})]

      (on-event {:type :api-request
                 :provider "anthropic"
                 :model (:id model)
                 :message-length (count messages)
                 :tool-count (count (or tools []))})

      (log/info "Anthropic Provider Request:" {:url url :model (:id model)})

      (try
        (resilience/call-with-resilience
          :anthropic
          (fn []
            (let [response (http/post url
                                      {:headers {"x-api-key"         api-key
                                                 "anthropic-version" "2023-06-01"
                                                 "content-type"      "application/json"}
                                       :body    (json/generate-string payload)
                                       :as      :stream})]
              (sse/parse-sse-stream (:body response)
                                    #(handle-anthropic-event % on-event assistant-state)))))
        (catch Exception e
          (log/error "Anthropic stream failed: " (ex-message e))
          (on-event {:type :error :error {:message (ex-message e)}}))))))

(defn make-provider
  ([api-key] (make-provider api-key nil))
  ([api-key base-url] (->AnthropicProvider api-key base-url)))
