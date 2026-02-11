(ns mono.agent.tools.plan-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.tools.plan :as plan]))

(deftest plan-execute-test
  (testing "Create a plan"
    (let [args {:rationale "test rationale"
                :steps ["step 1" "step 2"]}
          result (plan/execute "p1" args)]
      (is (not (:is-error result)))
      ;; plan tool mainly returns its arguments as is for the agent to process/confirm
      (is (clojure.string/includes? (:text (first (:content result))) "test rationale"))
      (is (= 2 (:step-count (:details result)))))))
