(ns mono.agent.tools.todo
  (:require [clojure.string :as str]
            [mono.agent.tasks :as tasks]))

(defn execute
  [_ {:keys [action id subject description active-form status]} & [_options]]
  (case action
    "create"
    (let [task (tasks/add-task! subject description active-form)]
      {:content [{:type :text :text (str "Task created with ID: " (:id task))}]
       :details task
       :is-error false})

    "update"
    (do
      (tasks/update-task! id status)
      {:content [{:type :text :text (str "Task " id " updated to " status)}]
       :is-error false})

    "list"
    (let [tasks (tasks/get-tasks)]
      (if (empty? tasks)
        {:content [{:type :text :text "No tasks found."}]
         :is-error false}
        (let [output (str/join "\n"
                               (for [t tasks]
                                 (str "[" (:id t) "] " (:status t) ": " (:subject t)
                                      (if (= (:status t) "in_progress") (str " (" (:active-form t) ")") ""))))]
          {:content [{:type :text :text output}]
           :is-error false})))

    {:content [{:type :text :text (str "Unknown action: " action)}]
     :is-error true}))

(def tool-definition
  {:name "todo"
   :label "todo"
   :description "Manage a list of tasks for multi-step operations. Supports 'create', 'update', and 'list'."
   :execute execute
   :input-schema {:type "object"
                  :properties {:action {:type "string" :enum ["create" "update" "list"] :description "Action to perform"}
                               :id {:type "string" :description "Task ID for update"}
                               :subject {:type "string" :description "Brief title for the task (for 'create')"}
                               :description {:type "string" :description "Detailed description (for 'create')"}
                               :active-form {:type "string" :description "Present continuous form for progress display (for 'create')"}
                               :status {:type "string" :enum ["pending" "in_progress" "completed" "deleted"] :description "New status (for 'update')"}}
                  :required ["action"]}})
