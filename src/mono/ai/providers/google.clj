(ns mono.ai.providers.google
  (:require [cheshire.core :as json]
            [babashka.http-client :as http]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [mono.ai.protocols :refer [AIProvider]]
            [mono.ai.resilience :as resilience]
            [mono.ai.utils.sse :as sse]))

(defn- message->google [msg]
  (case (:role msg)
    :user {:role  "user"
           :parts [{:text (if (string? (:content msg))
                            (:content msg)
                            (str/join "" (map :text (:content msg))))}]}
    :assistant (let [content (:content msg)]
                 (if (string? content)
                   {:role "model" :parts [{:text content}]}
                   (let [parts (reduce
                                 (fn [acc item]
                                   (case (:type item)
                                     :text     (conj acc {:text (:text item)})
                                     :tool-call (conj acc {:functionCall {:name (:name item)
                                                                        :args (:arguments item)}})
                                     acc))
                                 []
                                 content)]
                     {:role "model" :parts (if (seq parts) parts [{:text ""}])})))
    :tool-result {:role  "function"
                 :parts [{:functionResponse {:name     (:tool-name msg)
                                             :response {:result (str/join "" (map :text (:content msg)))}}}]}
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
                              :arguments (or (:arguments tc) {})})
                           (:tool-calls state))
        final-content (into (vec (or text-content [])) tool-content)]
    (-> state
        (assoc :content final-content)
        (dissoc :tool-calls :done?))))


(defn- handle-google-event
  [sse-event on-event assistant-state-atom]
  (let [data (:data sse-event)]
    (when (map? data)
      (let [usage (:usageMetadata data)
            candidate (first (:candidates data))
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
        (when usage
          (swap! assistant-state-atom assoc :usage
                 {:input (:promptTokenCount usage)
                  :output (:candidatesTokenCount usage)}))
        (when (= (:finishReason candidate) "STOP")
          (swap! assistant-state-atom assoc :done? true)
          (let [state @assistant-state-atom
                started-at (:started-at state)
                duration-ms (when started-at (- (System/currentTimeMillis) started-at))]
            (on-event {:type :api-response
                       :provider "google"
                       :model (:model state)
                       :usage (:usage state)
                       :duration-ms duration-ms})
            (on-event {:type :done :message (finalize-message state)})))))))

(defrecord GoogleProvider [api-key base-url]
  AIProvider
  (stream-simple [this model context options]
    (let [model-id (:id model)
          url (str (or (:base-url model) base-url "https://generativelanguage.googleapis.com/v1beta/models/")
                   model-id ":streamGenerateContent?alt=sse")
          on-event (:on-event options (fn [_]))
          system-instruction (when-let [sys (:system-prompt context)]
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
          started-at (System/currentTimeMillis)
          assistant-state (atom {:role :assistant
                                 :content ""
                                 :tool-calls []
                                 :done? false
                                 :started-at started-at
                                 :model model-id})]
      (on-event {:type :api-request
                 :provider "google"
                 :model model-id
                 :message-length (count contents)
                 :tool-count (count (or (get-in (first tools) [:function_declarations]) []))})
      (log/info "Google Provider Request:" {:url url :model model-id})
      (try
        (resilience/call-with-resilience
         :google
         (fn []
           (let [response (http/post url
                                     {:query-params {"key" api-key}
                                      :headers      {"Content-Type" "application/json"}
                                      :body         (json/generate-string payload)
                                      :as           :stream})]
             (sse/parse-sse-stream (:body response)
                                   #(handle-google-event % on-event assistant-state))
             ;; Ensure :done is emitted even if no STOP finishReason was received
             (when-not (:done? @assistant-state)
               (let [state @assistant-state
                     duration-ms (when-let [started (:started-at state)]
                                   (- (System/currentTimeMillis) started))]
                 (on-event {:type :api-response
                            :provider "google"
                            :model (:model state)
                            :usage (:usage state)
                            :duration-ms duration-ms})
                 (on-event {:type :done :message (finalize-message state)}))))))
        (catch Exception e
          (log/error (str "Google stream failed: " (.getMessage e)))
          (on-event {:type :error :error {:message (.getMessage e)}}))))))

(defn make-provider
  ([api-key] (make-provider api-key nil))
  ([api-key base-url] (->GoogleProvider api-key base-url)))
