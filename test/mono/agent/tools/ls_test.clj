(ns mono.agent.tools.ls-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.tools.ls :as ls]
            [clojure.java.io :as io]))

(deftest ls-execute-test
  (testing "List current directory"
    (let [result (ls/execute "l1" {})]
      (is (not (:is-error result)))
      (is (pos? (get-in result [:details :count])))
      (is (clojure.string/includes? (:text (first (:content result))) "src"))
      (is (clojure.string/includes? (:text (first (:content result))) "project.clj"))))

  (testing "List specific directory"
    (let [result (ls/execute "l2" {:path "src/mono"})]
      (is (not (:is-error result)))
      (is (clojure.string/includes? (:text (first (:content result))) "[DIR] ai"))
      (is (clojure.string/includes? (:text (first (:content result))) "app.clj"))))

  (testing "Invalid directory"
    (let [result (ls/execute "l3" {:path "non-existent-12345"})]
      (is (:is-error result))
      (is (clojure.string/includes? (:text (first (:content result))) "Error: Cannot read directory")))))
