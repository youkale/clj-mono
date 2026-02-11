(ns mono.ai.models-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.ai.models :as models]))

(deftest get-model-test
  (testing "Get basic model metadata"
    (let [model (models/get-model :anthropic "claude-3-sonnet")]
      (is (= "claude-3-sonnet" (:id model)))
      (is (= :anthropic (:provider model))))))

(deftest calculate-cost-test
  (testing "Cost calculation with zero usage"
    (let [model {:cost {:input 10.0 :output 30.0}}
          usage {:input 0 :output 0}]
      (is (= 0.0 (:total (models/calculate-cost model usage))))))

  (testing "Cost calculation with real usage"
    (let [model {:cost {:input 10.0 :output 30.0}}
          usage {:input 1000000 :output 1000000}]
      (is (= 40.0 (:total (models/calculate-cost model usage)))))))
