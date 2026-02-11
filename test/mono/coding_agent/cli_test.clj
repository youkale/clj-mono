(ns mono.coding-agent.cli-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.coding-agent.cli :as cli]))

(deftest parse-args-test
  (testing "Help flag"
    (let [result (cli/parse-args ["--help"])]
      (is (:ok? result))
      (is (clojure.string/includes? (:exit-message result) "Usage:"))))

  (testing "Version flag"
    (let [result (cli/parse-args ["-v"])]
      (is (:ok? result))
      (is (clojure.string/includes? (:exit-message result) "clj-mono"))))

  (testing "Valid tier"
    (let [result (cli/parse-args ["--tier" "thinking" "fix bugs"])]
      (is (= "thinking" (get-in result [:options :tier])))
      (is (= ["fix bugs"] (:arguments result)))))

  (testing "Invalid tier"
    (let [result (cli/parse-args ["--tier" "invalid-tier"])]
      (is (some? (:exit-message result)))
      (is (not (:ok? result))))))
