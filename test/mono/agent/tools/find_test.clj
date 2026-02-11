(ns mono.agent.tools.find-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.tools.find :as find]
            [clojure.java.io :as io]))

(deftest find-execute-test
  (testing "Find matching files"
    (let [result (find/execute "f1" {:pattern "app.clj"})]
      (is (not (:is-error result)))
      (is (clojure.string/includes? (:text (first (:content result))) "src/mono/app.clj"))))

  (testing "Find with wildcard"
    (let [result (find/execute "f2" {:pattern "*_test.clj"})]
      (is (not (:is-error result)))
      (is (pos? (get-in result [:details :count])))
      (is (clojure.string/includes? (:text (first (:content result))) "test/mono/core_test.clj"))))

  (testing "Find no matches"
    (let [result (find/execute "f3" {:pattern "this-file-does-not-exist-123.tmp"})]
      (is (not (:is-error result)))
      (is (clojure.string/includes? (:text (first (:content result))) "No files matching"))))

  (testing "Invalid directory"
    (let [result (find/execute "f4" {:path "/non-existent-dir" :pattern "*"})]
      (is (:is-error result))
      (is (clojure.string/includes? (:text (first (:content result))) "Error: Invalid root directory")))))
