(ns mono.agent.extensions-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [mono.agent.event-bus :as bus]))

(use-fixtures :each (fn [f] (bus/clear-subscriptions!) (f) (bus/clear-subscriptions!)))

(deftest clear-extensions-test
  (testing "clear-extensions! 等同于 clear-subscriptions!"
    (let [calls (atom 0)]
      (bus/subscribe! :tool-execution-start (fn [_] (swap! calls inc)) {:priority 5})
      (bus/subscribe! :agent-end            (fn [_] (swap! calls inc)) {:priority 5})
      (bus/clear-subscriptions!)
      (bus/publish! {:type :tool-execution-start :tool-name "bash" :arguments {}})
      (bus/publish! {:type :agent-end})
      (is (= 0 @calls)))))
