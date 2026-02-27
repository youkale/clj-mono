(ns mono.agent.tools.question)

(defn execute
  [_ _args & [_options]]
  {:content [{:type :text
              :text "Question tool must be handled by the chat UI interceptor."}]
   :is-error true})

(def tool-definition
  {:name "question"
   :label "question"
   :description "Ask the user one or more multiple-choice questions and collect selected labels."
   :execute execute
   :input-schema {:type "object"
                  :properties {:questions {:type "array"
                                           :description "Questions to ask the user"
                                           :items {:type "object"
                                                   :properties {:question {:type "string"
                                                                           :description "Complete question text"}
                                                                :header {:type "string"
                                                                         :description "Short header label"}
                                                                :options {:type "array"
                                                                          :description "Selectable options"
                                                                          :items {:type "object"
                                                                                  :properties {:label {:type "string"
                                                                                                       :description "Short option label"}
                                                                                               :description {:type "string"
                                                                                                             :description "What this option means"}}
                                                                                  :required ["label" "description"]}}
                                                                :multiple {:type "boolean"
                                                                           :description "Allow selecting more than one option"}}
                                                   :required ["question" "header" "options"]}}}
                  :required ["questions"]}})
