(ns mono.ai.utils.tokens-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.ai.utils.tokens :as tokens]))

(deftest estimate-tokens-test
  (testing "Estimation logic"
    (is (= 0 (tokens/estimate-tokens nil)))
    (is (= 0 (tokens/estimate-tokens "")))
    (is (= 1 (tokens/estimate-tokens "a")))
    (is (= 1 (tokens/estimate-tokens "abcd")))
    (is (= 2 (tokens/estimate-tokens "abcde")))))

(deftest message-tokens-test
  (testing "Tokens for single message content"
    (is (= 2 (tokens/message-tokens {:role :user :content "abcde"}))))

  (testing "Tokens for vector message content"
    (is (= 2 (tokens/message-tokens {:role :user :content [{:type :text :text "abcd"}
                                                         {:type :text :text "efgh"}]})))))
