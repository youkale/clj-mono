(ns mono.agent.tools.todo-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.tools.todo :as todo]
            [mono.agent.tasks :as tasks]))

(deftest todo-execute-test
  (testing "Add a new task"
    (tasks/clear-tasks!)
    (let [result (todo/execute "t1" {:action "create" :subject "test task" :description "desc" :active-form "testing"})]
      (is (not (:is-error result)))
      (is (clojure.string/includes? (:text (first (:content result))) "Task created"))
      (is (= 1 (count (tasks/get-tasks))))))

  (testing "List tasks"
    (let [result (todo/execute "t2" {:action "list"})]
      (is (not (:is-error result)))
      (is (clojure.string/includes? (:text (first (:content result))) "test task"))))

  (testing "Update task status"
    (let [task-id (:id (first (tasks/get-tasks)))
          result (todo/execute "t3" {:action "update" :id task-id :status "completed"})]
      (is (not (:is-error result)))
      (is (= "completed" (:status (first (filter #(= (:id %) task-id) (tasks/get-tasks))))))))

  (testing "Invalid action"
    (let [result (todo/execute "t4" {:action "invalid"})]
      (is (:is-error result))
      (is (clojure.string/includes? (:text (first (:content result))) "Unknown action")))))
