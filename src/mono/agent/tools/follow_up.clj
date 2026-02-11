(ns mono.agent.tools.follow-up)

(defonce queue (atom []))

(defn execute
  [_ {:keys [prompt]} & [_options]]
  (swap! queue conj prompt)
  {:content [{:type :text :text (str "Added to follow-up queue: " prompt)}]
   :is-error false})

(defn pop-all! []
  (let [items @queue]
    (reset! queue [])
    items))

(def tool-definition
  {:name "follow_up"
   :label "follow-up"
   :description "Queue a follow-up task/prompt to be executed after the current turn."
   :execute execute
   :input-schema {:type "object"
                  :properties {:prompt {:type "string" :description "The follow-up prompt"}}
                  :required ["prompt"]}})
