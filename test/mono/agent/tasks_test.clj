(ns mono.agent.tasks-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [mono.agent.tasks :as tasks]))

(use-fixtures :each (fn [f] (tasks/clear-tasks!) (f)))

(deftest add-task-test
  (testing "Adding a task should increment the task list and return the task"
    (let [task (tasks/add-task! "Subject" "Description" "Active Form")]
      (is (= "0" (:id task)))
      (is (= "Subject" (:subject task)))
      (is (= "pending" (:status task)))
      (is (= 1 (count (tasks/get-tasks)))))))

(deftest update-task-test
  (testing "Updating a task status"
    (let [task (tasks/add-task! "Subject" "Description" "Active Form")
          id (:id task)]
      (tasks/update-task! id "completed")
      (let [updated-task (first (filter #(= (:id %) id) (tasks/get-tasks)))]
        (is (= "completed" (:status updated-task)))
        (is (some? (:updated-at updated-task)))))))

(deftest clear-tasks-test
  (testing "Clearing tasks should reset the task list"
    (tasks/add-task! "T1" "D1" "AF1")
    (tasks/add-task! "T2" "D2" :AF2)
    (is (= 2 (count (tasks/get-tasks))))
    (tasks/clear-tasks!)
    (is (= 0 (count (tasks/get-tasks))))))
