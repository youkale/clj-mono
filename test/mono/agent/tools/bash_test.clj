(ns mono.agent.tools.bash-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.tools.bash :as bash]
            [clojure.string :as str]))

(deftest bash-execute-test
  (testing "Execute simple command"
    (let [result (bash/execute "b1" {:command "echo hello"})]
      (is (not (:is-error result)))
      (is (clojure.string/includes? (:text (first (:content result))) "hello"))))

  (testing "Execute multiline command"
    (let [result (bash/execute "b2" {:command "echo line1\necho line2"})]
      (is (not (:is-error result)))
      (is (clojure.string/includes? (:text (first (:content result))) "line1"))
      (is (clojure.string/includes? (:text (first (:content result))) "line2"))))

  (testing "Command with error"
    (let [result (bash/execute "b3" {:command "ls /non-existent-directory-12345"})]
      (is (:is-error result))
      (is (clojure.string/includes? (:text (first (:content result))) "No such file or directory"))))

  (testing "Timeout"
    (let [result (bash/execute "b4" {:command "sleep 10" :timeout 1})]
      (is (:is-error result))
      (is (clojure.string/includes? (:text (first (:content result))) "timed out"))))

  (testing "Incremental output (on-event)"
    (let [output (atom "")
          on-event (fn [e]
                     (when (= (:type e) :tool-output)
                       (swap! output str (:delta e))))
          result (bash/execute "b5" {:command "echo start && sleep 0.1 && echo end"} {:on-event on-event})]
      (is (clojure.string/includes? @output "start"))
      (is (clojure.string/includes? @output "end")))))
