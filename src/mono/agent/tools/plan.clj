(ns mono.agent.tools.plan)

(defn execute
  [_ {:keys [steps rationale]} & [_options]]
  {:content [{:type :text :text (str "### Proposed Plan\n\n"
                                     "**Rationale:** " rationale "\n\n"
                                     "**Steps:**\n"
                                     (clojure.string/join "\n" (map-indexed #(str (inc %1) ". " %2) steps)))}]
   :details {:step-count (count steps)}
   :is-error false})

(def tool-definition
  {:name "plan"
   :label "plan"
   :description "Submit a plan for approval before execution. Use this after exploration."
   :execute execute
   :input-schema {:type "object"
                  :properties {:rationale {:type "string" :description "The reasoning behind this approach"}
                               :steps {:type "array" :items {:type "string"} :description "Sequential steps to take"}}
                  :required ["rationale" "steps"]}})
