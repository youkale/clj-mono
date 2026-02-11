(ns mono.agent.tools.grep-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.tools.grep :as grep]
            [clojure.java.io :as io]))

(deftest grep-execute-test
  (testing "Grep simple pattern"
    (let [result (grep/execute "gr1" {:pattern "defn load-settings!" :path "src/mono/coding_agent/core.clj"})]
      (is (not (:is-error result)))
      (is (clojure.string/includes? (:text (first (:content result))) "defn load-settings!"))))

  (testing "Grep with wildcard path"
    (let [result (grep/execute "gr2" {:pattern "deftest" :path "test/**/*.clj"})]
      (is (not (:is-error result)))
      (is (clojure.string/includes? (:text (first (:content result))) "deftest"))))

  (testing "Grep no matches"
    (let [result (grep/execute "gr3" {:pattern "non-existent-keyword-xyz-123-which-is-not-in-code" :path "src"})]
      ;; Ripgrep returns exit code 1 when no matches, so it will be is-error true
      (is (:is-error result))
      (is (clojure.string/includes? (:text (first (:content result))) "Command exited with code 1"))))

  (testing "Grep error (invalid regex)"
    (let [result (grep/execute "gr4" {:pattern "[["})]
      (is (:is-error result))
      (is (clojure.string/includes? (:text (first (:content result))) "error: unclosed character class")))))
