(ns mono.agent.tasks)

(defonce task-list (atom []))

(defn add-task! [subject description active-form]
  (let [id (str (count @task-list))
        task {:id id
              :subject subject
              :description description
              :active-form active-form
              :status "pending"
              :created-at (java.util.Date.)}]
    (swap! task-list conj task)
    task))

(defn update-task! [id status]
  (swap! task-list (fn [tasks]
                     (mapv (fn [task]
                             (if (= (:id task) id)
                               (assoc task :status status :updated-at (java.util.Date.))
                               task))
                           tasks))))

(defn get-tasks []
  @task-list)

(defn clear-tasks! []
  (reset! task-list []))
