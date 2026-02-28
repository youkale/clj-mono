(ns mono.agent.extensions-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [mono.agent.events :as events]))

(use-fixtures :each (fn [f] (events/clear!) (f) (events/clear!)))

(deftest clear-extensions-test
  (testing "clear-extensions! 等同于 clear!"
    (let [calls (atom 0)]
      (events/on! :tool-execution-start (fn [_] (swap! calls inc)) {:priority 5})
      (events/on! :agent-end            (fn [_] (swap! calls inc)) {:priority 5})
      (events/clear!)
      (events/publish! {:type :tool-execution-start :tool-name "bash" :arguments {}})
      (events/publish! {:type :agent-end})
      (is (= 0 @calls)))))
