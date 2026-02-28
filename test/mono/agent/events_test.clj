(ns mono.agent.events-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [mono.agent.events :as events]))

(use-fixtures :each (fn [f] (events/clear!) (f) (events/clear!)))

;; ---------------------------------------------------------------------------
;; on! / off!
;; ---------------------------------------------------------------------------

(deftest on-test
  (testing "on! 返回 [event-type listener-id] 对"
    (let [sub (events/on! :test-event (fn [_]) {})]
      (is (vector? sub))
      (is (= :test-event (first sub)))
      (is (string? (second sub)))))

  (testing "on! 不同事件类型互不干扰"
    (let [a-calls (atom 0)
          b-calls (atom 0)]
      (events/on! :event-a (fn [_] (swap! a-calls inc)) {})
      (events/on! :event-b (fn [_] (swap! b-calls inc)) {})
      (events/publish! {:type :event-a})
      (is (= 1 @a-calls))
      (is (= 0 @b-calls))))

  (testing "off! 接受 on! 返回的 subscription 对"
    (let [calls (atom 0)
          sub   (events/on! :ev (fn [_] (swap! calls inc)) {})]
      (events/publish! {:type :ev})
      (events/off! sub)
      (events/publish! {:type :ev})
      (is (= 1 @calls))))

  (testing "off! 也接受 [event-type id] 两参数形式"
    (let [calls (atom 0)
          [evt id] (events/on! :ev2 (fn [_] (swap! calls inc)) {})]
      (events/publish! {:type :ev2})
      (events/off! evt id)
      (events/publish! {:type :ev2})
      (is (= 1 @calls))))

  (testing "使用相同 :id opts 幂等注册"
    (let [calls (atom 0)]
      (events/on! :dup-ev (fn [_] (swap! calls inc)) {:id "fixed-id"})
      (events/on! :dup-ev (fn [_] (swap! calls inc)) {:id "fixed-id"})
      (events/publish! {:type :dup-ev})
      (is (= 1 @calls)))))

;; ---------------------------------------------------------------------------
;; publish! — 普通事件（非 interceptable）
;; ---------------------------------------------------------------------------

(deftest publish-normal-event-test
  (testing "普通事件全量执行所有监听器"
    (let [order (atom [])]
      (events/on! :normal (fn [_] (swap! order conj :a)) {:priority 5})
      (events/on! :normal (fn [_] (swap! order conj :b)) {:priority 3})
      (events/on! :normal (fn [_] (swap! order conj :c)) {:priority 8})
      (events/publish! {:type :normal})
      ;; 按 priority 排序：3 → 5 → 8
      (is (= [:b :a :c] @order))))

  (testing "普通事件 publish! 返回 nil"
    (events/on! :normal2 (fn [_]) {})
    (is (nil? (events/publish! {:type :normal2}))))

  (testing "监听器异常不影响后续监听器"
    (let [reached (atom false)]
      (events/on! :err-ev (fn [_] (throw (Exception. "boom"))) {:priority 1})
      (events/on! :err-ev (fn [_] (reset! reached true)) {:priority 2})
      (events/publish! {:type :err-ev})
      (is (true? @reached))))

  (testing "无监听器时 publish! 正常返回 nil"
    (is (nil? (events/publish! {:type :no-listeners})))))

;; ---------------------------------------------------------------------------
;; publish! — 可拦截事件（:tool-execution-start）
;; ---------------------------------------------------------------------------

(deftest publish-interceptable-no-guard-test
  (testing "无 Guard 时返回 {:intercepted? false}"
    (let [res (events/publish! {:type :tool-execution-start :tool-name "bash"})]
      (is (false? (:intercepted? res))))))

(deftest publish-interceptable-guard-allow-test
  (testing "Guard（priority<5）不拦截时返回 false"
    (events/on! :tool-execution-start
                    (fn [_] {:intercepted? false})
                    {:priority 0})
    (let [res (events/publish! {:type :tool-execution-start :tool-name "read"})]
      (is (false? (:intercepted? res))))))

(deftest publish-interceptable-guard-deny-test
  (testing "Guard 拦截时返回 {:intercepted? true ...}"
    (events/on! :tool-execution-start
                    (fn [_] {:intercepted? true :reason "denied"})
                    {:priority 0})
    (let [res (events/publish! {:type :tool-execution-start :tool-name "bash"})]
      (is (true? (:intercepted? res)))
      (is (= "denied" (:reason res))))))

(deftest publish-interceptable-guard-short-circuit-test
  (testing "Guard 短路 — 第一个拦截后第二个不执行"
    (let [second-called (atom false)]
      (events/on! :tool-execution-start
                      (fn [_] {:intercepted? true})
                      {:priority 0})
      (events/on! :tool-execution-start
                      (fn [_] (reset! second-called true) {:intercepted? false})
                      {:priority 1})
      (events/publish! {:type :tool-execution-start :tool-name "bash"})
      (is (false? @second-called)))))

(deftest publish-interceptable-notifier-all-run-test
  (testing "Notifier（priority>=5）全量执行，即使被拦截"
    (let [calls (atom 0)]
      (events/on! :tool-execution-start
                      (fn [_] {:intercepted? true})
                      {:priority 0})
      (events/on! :tool-execution-start
                      (fn [_] (swap! calls inc))
                      {:priority 5})
      (events/on! :tool-execution-start
                      (fn [_] (swap! calls inc))
                      {:priority 6})
      (events/publish! {:type :tool-execution-start :tool-name "bash"})
      (is (= 2 @calls)))))

(deftest publish-interceptable-notifier-flag-intercepted-test
  (testing "Notifier 收到的 event 包含 :intercepted? true 标记"
    (let [received (atom nil)]
      (events/on! :tool-execution-start
                      (fn [_] {:intercepted? true})
                      {:priority 0})
      (events/on! :tool-execution-start
                      (fn [e] (reset! received e))
                      {:priority 5})
      (events/publish! {:type :tool-execution-start :tool-name "bash"})
      (is (true? (:intercepted? @received))))))

(deftest publish-interceptable-notifier-flag-not-intercepted-test
  (testing "未被拦截时 Notifier 收到 :intercepted? false"
    (let [received (atom nil)]
      (events/on! :tool-execution-start
                      (fn [e] (reset! received e))
                      {:priority 5})
      (events/publish! {:type :tool-execution-start :tool-name "read"})
      (is (false? (:intercepted? @received))))))

(deftest publish-interceptable-guard-error-test
  (testing "Guard 异常时不拦截，继续执行"
    (let [notifier-called (atom false)]
      (events/on! :tool-execution-start
                      (fn [_] (throw (Exception. "guard error")))
                      {:priority 0})
      (events/on! :tool-execution-start
                      (fn [_] (reset! notifier-called true))
                      {:priority 5})
      (events/publish! {:type :tool-execution-start :tool-name "bash"})
      (is (true? @notifier-called)))))

;; ---------------------------------------------------------------------------
;; clear!
;; ---------------------------------------------------------------------------

(deftest clear-test
  (testing "clear! 清空所有订阅"
    (let [calls (atom 0)]
      (events/on! :ev1 (fn [_] (swap! calls inc)) {})
      (events/on! :ev2 (fn [_] (swap! calls inc)) {})
      (events/clear!)
      (events/publish! {:type :ev1})
      (events/publish! {:type :ev2})
      (is (= 0 @calls)))))

;; ---------------------------------------------------------------------------
;; Priority 排序
;; ---------------------------------------------------------------------------

(deftest priority-order-test
  (testing "listeners 按 priority 升序执行"
    (let [order (atom [])]
      (events/on! :p-ev (fn [_] (swap! order conj 10)) {:priority 10})
      (events/on! :p-ev (fn [_] (swap! order conj 1))  {:priority 1})
      (events/on! :p-ev (fn [_] (swap! order conj 5))  {:priority 5})
      (events/publish! {:type :p-ev})
      (is (= [1 5 10] @order)))))
