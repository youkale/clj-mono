(ns mono.ai.resilience-test
  (:require [clojure.test :refer [deftest is testing]]
            [again.core :as again]
            [mono.ai.resilience :as resilience]))

(def ^:private fast-strategy
  "测试用零延迟策略，避免真实 sleep"
  (again/max-retries 4 (again/constant-strategy 0)))

(deftest call-with-resilience-success-test
  (testing "thunk 一次成功时直接返回结果"
    (with-redefs [resilience/retry-strategy fast-strategy]
      (is (= :ok (resilience/call-with-resilience :test (fn [] :ok)))))))

(deftest call-with-resilience-retry-then-success-test
  (testing "前几次失败后成功，最终返回正确结果"
    (with-redefs [resilience/retry-strategy fast-strategy]
      (let [call-count (atom 0)]
        (is (= :recovered
               (resilience/call-with-resilience
                :test
                (fn []
                  (swap! call-count inc)
                  (when (< @call-count 3)
                    (throw (ex-info "暂时失败" {:type :test/error})))
                  :recovered))))
        (is (= 3 @call-count))))))

(deftest call-with-resilience-all-fail-test
  (testing "所有重试均失败时，最终抛出原始异常"
    (with-redefs [resilience/retry-strategy fast-strategy]
      (let [call-count (atom 0)]
        (is (thrown-with-msg?
             clojure.lang.ExceptionInfo
             #"持续失败"
             (resilience/call-with-resilience
              :test
              (fn []
                (swap! call-count inc)
                (throw (ex-info "持续失败" {:type :test/error}))))))
        ;; fast-strategy 最多 4 次重试，共 5 次尝试
        (is (= 5 @call-count))))))

(deftest call-with-resilience-provider-name-test
  (testing "provider-name 支持 keyword 和 string"
    (with-redefs [resilience/retry-strategy fast-strategy]
      (is (= :ok (resilience/call-with-resilience :anthropic (fn [] :ok))))
      (is (= :ok (resilience/call-with-resilience "openai" (fn [] :ok)))))))
