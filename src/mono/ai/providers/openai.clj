(ns mono.ai.providers.openai
  (:require [cheshire.core :as json]
            [babashka.http-client :as http]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [mono.ai.protocols :refer [AIProvider]]
            [mono.ai.resilience :as resilience]
            [mono.ai.utils.sse :as sse]))

(defn- message->openai [msg]
  (case (:role msg)
    :user {:role "user" :content (:content msg)}
    :assistant (let [content (:content msg)]
                 (if (string? content)
                   {:role "assistant" :content content}
                   (let [text-parts (filterv #(= (:type %) :text) content)
                         tool-parts (filterv #(= (:type %) :tool-call) content)
                         text-str   (str/join "" (map :text text-parts))
                         base       (cond-> {:role "assistant"}
                                      (not (str/blank? text-str)) (assoc :content text-str))]
                     (if (seq tool-parts)
                       (assoc base :tool_calls
                              (mapv (fn [tc]
                                      {:id       (:id tc)
                                       :type     "function"
                                       :function {:name      (:name tc)
                                                  :arguments (json/generate-string (:arguments tc))}})
                                    tool-parts))
                       (assoc base :content (or text-str ""))))))
    :tool-result {:role         "tool"
                 :tool_call_id (:tool-call-id msg)
                 :content      (str/join "\n" (map :text (:content msg)))}
    nil))

(defn- finalize-message
  "Convert raw assistant state into the unified message format expected by agent core."
  [state]
  (let [text-content (when (not (str/blank? (:content state)))
                       [{:type :text :text (:content state)}])
        tool-content (mapv (fn [tc]
                             {:type      :tool-call
                              :id        (:id tc)
                              :name      (:name tc)
                              :arguments (let [args (:arguments tc)]
                                           (if (string? args)
                                             (try (json/parse-string args true)
                                                  (catch Exception _ {}))
                                             (or args {})))})
                           (:tool-calls state))
        final-content (into (vec (or text-content [])) tool-content)]
    (-> state
        (assoc :content final-content)
        (dissoc :tool-calls :done?))))


(defn- handle-openai-event
  [sse-event on-event assistant-state-atom]
  (let [data (:data sse-event)]
    (if (= data "[DONE]")
      (do
        (swap! assistant-state-atom assoc :done? true)
        (let [state @assistant-state-atom
              started-at (:started-at state)
              duration-ms (when started-at (- (System/currentTimeMillis) started-at))]
          (on-event {:type :api-response
                     :provider "openai"
                     :model (:model state)
                     :usage (:usage state)
                     :duration-ms duration-ms})
          (on-event {:type :done :message (finalize-message state)})))
      (let [json-data (if (map? data)
                        data
                        (try (json/parse-string data true) (catch Exception _ nil)))]
        (when json-data
          (let [choice (first (:choices json-data))
                delta  (:delta choice)
                usage  (:usage json-data)]
            (when usage
              (swap! assistant-state-atom assoc :usage usage))
            (when delta
              ;; Handle text delta
              (when-let [content (:content delta)]
                (swap! assistant-state-atom update :content (fn [c] (str (or c "") content)))
                (on-event {:type    :text-delta
                           :delta   content
                           :partial (update @assistant-state-atom :content (fn [c] [{:type :text :text c}]))}))
              ;; Handle tool calls
              (when-let [tool-calls (:tool_calls delta)]
                (doseq [tc tool-calls]
                  (let [idx (:index tc)]
                    (if-let [id (:id tc)]
                      (let [init-args (or (get-in tc [:function :arguments]) "")]
                        (swap! assistant-state-atom update :tool-calls conj
                               {:id id :name (get-in tc [:function :name]) :arguments init-args}))
                      (swap! assistant-state-atom update-in [:tool-calls idx :arguments]
                             str (get-in tc [:function :arguments])))))))))))))

(defn- build-url [base-url]
  (let [base (or base-url "https://api.openai.com")]
    (if (or (str/ends-with? base "/v1")
            (str/includes? base "/v1/"))
      (str base "/chat/completions")
      (str base "/v1/chat/completions"))))

(defrecord OpenAIProvider [api-key base-url]
  AIProvider
  (stream-simple [_this model context options]
    (let [url (build-url (or (:base-url model) base-url))
          on-event (:on-event options (fn [_]))
          system-prompt (:system-prompt context)
          messages (cond-> []
                     system-prompt (conj {:role "system" :content system-prompt})
                     true (into (filterv some? (map message->openai (:messages context)))))
          tools (mapv (fn [t] {:type     "function"
                               :function {:name        (:name t)
                                          :description (:description t)
                                          :parameters  (:input_schema t)}})
                      (:tools context))
          payload (cond-> {:model          (:id model)
                           :messages       messages
                           :stream         true
                           :stream_options {:include_usage true}}
                    (seq tools) (assoc :tools tools))
          started-at (System/currentTimeMillis)
          assistant-state (atom {:role :assistant
                                 :content ""
                                 :tool-calls []
                                 :done? false
                                 :started-at started-at
                                 :model (:id model)})]

      (on-event {:type :api-request
                 :provider "openai"
                 :model (:id model)
                 :message-length (count messages)
                 :tool-count (count tools)})

      (try
        (resilience/call-with-resilience
          :openai
          (fn []
            (let [response (http/post url
                                      {:headers {"Authorization" (str "Bearer " api-key)
                                                 "Content-Type"  "application/json"}
                                       :body    (json/generate-string payload)
                                       :as      :stream})]
              (if (>= (:status response) 400)
                (let [error-body (slurp (:body response))]
                  (log/error "OpenAI Provider Error:" error-body)
                  (on-event {:type :error :error {:message (str "HTTP " (:status response) ": " error-body)}}))
                (try
                  (sse/parse-sse-stream (:body response)
                                        #(handle-openai-event % on-event assistant-state))
                  ;; Fallback: if no [DONE] was received, finalize and emit :done
                  (when-not (:done? @assistant-state)
                    (let [state @assistant-state
                          duration-ms (when-let [started (:started-at state)]
                                        (- (System/currentTimeMillis) started))]
                      (on-event {:type :api-response
                                 :provider "openai"
                                 :model (:model state)
                                 :usage (:usage state)
                                 :duration-ms duration-ms})
                      (on-event {:type :done :message (finalize-message state)})))
                  (catch Exception e
                    (log/error e "SSE parsing error")
                    (on-event {:type :error :error {:message (ex-message e)}})))))))
        (catch Exception e
          (log/error "OpenAI stream failed:" (ex-message e))
          (on-event {:type :error :error {:message (ex-message e)}}))))))
(defn make-provider
  ([api-key] (make-provider api-key nil))
  ([api-key base-url] (->OpenAIProvider api-key base-url)))
