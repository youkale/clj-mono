(ns mono.agent.event-bus-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [mono.agent.event-bus :as bus]))

(use-fixtures :each (fn [f] (bus/clear-subscriptions!) (f) (bus/clear-subscriptions!)))

;; ---------------------------------------------------------------------------
;; subscribe! / unsubscribe!
;; ---------------------------------------------------------------------------

(deftest subscribe-test
  (testing "subscribe! 返回 [event-type listener-id] 对"
    (let [sub (bus/subscribe! :test-event (fn [_]) {})]
      (is (vector? sub))
      (is (= :test-event (first sub)))
      (is (string? (second sub)))))

  (testing "subscribe! 不同事件类型互不干扰"
    (let [a-calls (atom 0)
          b-calls (atom 0)]
      (bus/subscribe! :event-a (fn [_] (swap! a-calls inc)) {})
      (bus/subscribe! :event-b (fn [_] (swap! b-calls inc)) {})
      (bus/publish! {:type :event-a})
      (is (= 1 @a-calls))
      (is (= 0 @b-calls))))

  (testing "unsubscribe! 接受 subscribe! 返回的 subscription 对"
    (let [calls (atom 0)
          sub   (bus/subscribe! :ev (fn [_] (swap! calls inc)) {})]
      (bus/publish! {:type :ev})
      (bus/unsubscribe! sub)
      (bus/publish! {:type :ev})
      (is (= 1 @calls))))

  (testing "unsubscribe! 也接受 [event-type id] 两参数形式"
    (let [calls (atom 0)
          [evt id] (bus/subscribe! :ev2 (fn [_] (swap! calls inc)) {})]
      (bus/publish! {:type :ev2})
      (bus/unsubscribe! evt id)
      (bus/publish! {:type :ev2})
      (is (= 1 @calls))))

  (testing "使用相同 :id opts 幂等注册"
    (let [calls (atom 0)]
      (bus/subscribe! :dup-ev (fn [_] (swap! calls inc)) {:id "fixed-id"})
      (bus/subscribe! :dup-ev (fn [_] (swap! calls inc)) {:id "fixed-id"})
      (bus/publish! {:type :dup-ev})
      (is (= 1 @calls)))))

;; ---------------------------------------------------------------------------
;; publish! — 普通事件（非 interceptable）
;; ---------------------------------------------------------------------------

(deftest publish-normal-event-test
  (testing "普通事件全量执行所有监听器"
    (let [order (atom [])]
      (bus/subscribe! :normal (fn [_] (swap! order conj :a)) {:priority 5})
      (bus/subscribe! :normal (fn [_] (swap! order conj :b)) {:priority 3})
      (bus/subscribe! :normal (fn [_] (swap! order conj :c)) {:priority 8})
      (bus/publish! {:type :normal})
      ;; 按 priority 排序：3 → 5 → 8
      (is (= [:b :a :c] @order))))

  (testing "普通事件 publish! 返回 nil"
    (bus/subscribe! :normal2 (fn [_]) {})
    (is (nil? (bus/publish! {:type :normal2}))))

  (testing "监听器异常不影响后续监听器"
    (let [reached (atom false)]
      (bus/subscribe! :err-ev (fn [_] (throw (Exception. "boom"))) {:priority 1})
      (bus/subscribe! :err-ev (fn [_] (reset! reached true)) {:priority 2})
      (bus/publish! {:type :err-ev})
      (is (true? @reached))))

  (testing "无监听器时 publish! 正常返回 nil"
    (is (nil? (bus/publish! {:type :no-listeners})))))

;; ---------------------------------------------------------------------------
;; publish! — 可拦截事件（:tool-execution-start）
;; ---------------------------------------------------------------------------

(deftest publish-interceptable-no-guard-test
  (testing "无 Guard 时返回 {:intercepted? false}"
    (let [res (bus/publish! {:type :tool-execution-start :tool-name "bash"})]
      (is (false? (:intercepted? res))))))

(deftest publish-interceptable-guard-allow-test
  (testing "Guard（priority<5）不拦截时返回 false"
    (bus/subscribe! :tool-execution-start
                    (fn [_] {:intercepted? false})
                    {:priority 0})
    (let [res (bus/publish! {:type :tool-execution-start :tool-name "read"})]
      (is (false? (:intercepted? res))))))

(deftest publish-interceptable-guard-deny-test
  (testing "Guard 拦截时返回 {:intercepted? true ...}"
    (bus/subscribe! :tool-execution-start
                    (fn [_] {:intercepted? true :reason "denied"})
                    {:priority 0})
    (let [res (bus/publish! {:type :tool-execution-start :tool-name "bash"})]
      (is (true? (:intercepted? res)))
      (is (= "denied" (:reason res))))))

(deftest publish-interceptable-guard-short-circuit-test
  (testing "Guard 短路 — 第一个拦截后第二个不执行"
    (let [second-called (atom false)]
      (bus/subscribe! :tool-execution-start
                      (fn [_] {:intercepted? true})
                      {:priority 0})
      (bus/subscribe! :tool-execution-start
                      (fn [_] (reset! second-called true) {:intercepted? false})
                      {:priority 1})
      (bus/publish! {:type :tool-execution-start :tool-name "bash"})
      (is (false? @second-called)))))

(deftest publish-interceptable-notifier-all-run-test
  (testing "Notifier（priority>=5）全量执行，即使被拦截"
    (let [calls (atom 0)]
      (bus/subscribe! :tool-execution-start
                      (fn [_] {:intercepted? true})
                      {:priority 0})
      (bus/subscribe! :tool-execution-start
                      (fn [_] (swap! calls inc))
                      {:priority 5})
      (bus/subscribe! :tool-execution-start
                      (fn [_] (swap! calls inc))
                      {:priority 6})
      (bus/publish! {:type :tool-execution-start :tool-name "bash"})
      (is (= 2 @calls)))))

(deftest publish-interceptable-notifier-flag-intercepted-test
  (testing "Notifier 收到的 event 包含 :intercepted? true 标记"
    (let [received (atom nil)]
      (bus/subscribe! :tool-execution-start
                      (fn [_] {:intercepted? true})
                      {:priority 0})
      (bus/subscribe! :tool-execution-start
                      (fn [e] (reset! received e))
                      {:priority 5})
      (bus/publish! {:type :tool-execution-start :tool-name "bash"})
      (is (true? (:intercepted? @received))))))

(deftest publish-interceptable-notifier-flag-not-intercepted-test
  (testing "未被拦截时 Notifier 收到 :intercepted? false"
    (let [received (atom nil)]
      (bus/subscribe! :tool-execution-start
                      (fn [e] (reset! received e))
                      {:priority 5})
      (bus/publish! {:type :tool-execution-start :tool-name "read"})
      (is (false? (:intercepted? @received))))))

(deftest publish-interceptable-guard-error-test
  (testing "Guard 异常时不拦截，继续执行"
    (let [notifier-called (atom false)]
      (bus/subscribe! :tool-execution-start
                      (fn [_] (throw (Exception. "guard error")))
                      {:priority 0})
      (bus/subscribe! :tool-execution-start
                      (fn [_] (reset! notifier-called true))
                      {:priority 5})
      (bus/publish! {:type :tool-execution-start :tool-name "bash"})
      (is (true? @notifier-called)))))

;; ---------------------------------------------------------------------------
;; clear-subscriptions!
;; ---------------------------------------------------------------------------

(deftest clear-subscriptions-test
  (testing "clear-subscriptions! 清空所有订阅"
    (let [calls (atom 0)]
      (bus/subscribe! :ev1 (fn [_] (swap! calls inc)) {})
      (bus/subscribe! :ev2 (fn [_] (swap! calls inc)) {})
      (bus/clear-subscriptions!)
      (bus/publish! {:type :ev1})
      (bus/publish! {:type :ev2})
      (is (= 0 @calls)))))

;; ---------------------------------------------------------------------------
;; Priority 排序
;; ---------------------------------------------------------------------------

(deftest priority-order-test
  (testing "listeners 按 priority 升序执行"
    (let [order (atom [])]
      (bus/subscribe! :p-ev (fn [_] (swap! order conj 10)) {:priority 10})
      (bus/subscribe! :p-ev (fn [_] (swap! order conj 1))  {:priority 1})
      (bus/subscribe! :p-ev (fn [_] (swap! order conj 5))  {:priority 5})
      (bus/publish! {:type :p-ev})
      (is (= [1 5 10] @order)))))
