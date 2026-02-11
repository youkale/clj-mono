(ns mono.agent.tools.glob-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.tools.glob :as glob]
            [clojure.java.io :as io]))

(deftest glob-execute-test
  (testing "Glob matching in current directory"
    (let [result (glob/execute "g1" {:pattern "*.clj"})]
      (is (not (:is-error result)))
      ;; Should find at least one clj file if run in project root
      (is (pos? (get-in result [:details :count])))))

  (testing "Glob with directory"
    (let [result (glob/execute "g2" {:pattern "src/**/*.clj"})]
      (is (not (:is-error result)))
      (is (pos? (get-in result [:details :count])))
      (is (clojure.string/includes? (:text (first (:content result))) "mono/app.clj"))))

  (testing "Glob error (invalid pattern)"
    (let [result (glob/execute "g3" {:pattern "[["})]
      (is (:is-error result))
      (is (clojure.string/includes? (:text (first (:content result))) "Glob error")))))
