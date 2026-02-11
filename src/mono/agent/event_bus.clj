(ns mono.agent.event-bus
  (:require [clojure.tools.logging :as log]))

;; 可拦截事件类型（支持 Guard 短路）
(def interceptable-events #{:tool-execution-start})

;; listeners: {event-type [{:id :fn :priority}]}
(defonce ^:private listeners (atom {}))

(defn subscribe!
  "订阅事件。
   - event-type: 事件关键字
   - handler-fn: 事件处理函数，接受 event map
   - opts: {:priority number :id string}
     priority 默认 5；< 5 为 Guard 级（拦截优先），>= 5 为通知级
   返回 [event-type listener-id]，可直接传给 unsubscribe!。"
  ([event-type handler-fn]
   (subscribe! event-type handler-fn {}))
  ([event-type handler-fn opts]
   (let [id       (or (:id opts) (str (random-uuid)))
         priority (or (:priority opts) 5)
         entry    {:id id :fn handler-fn :priority priority}]
     (swap! listeners update event-type
            (fn [lst]
              ;; 相同 id 已存在时替换（幂等注册）
              (->> (conj (vec (remove #(= (:id %) id) (or lst []))) entry)
                   (sort-by :priority)
                   vec)))
     [event-type id])))

(defn unsubscribe!
  "取消订阅。接受 subscribe! 返回的 [event-type listener-id] 对，
   或分别传入 event-type 和 listener-id。"
  ([subscription]
   (let [[event-type listener-id] subscription]
     (unsubscribe! event-type listener-id)))
  ([event-type listener-id]
   (swap! listeners update event-type
          (fn [lst] (vec (remove #(= (:id %) listener-id) lst))))))

(defn clear-subscriptions!
  "清空所有订阅。"
  []
  (reset! listeners {}))

(defn publish!
  "发布事件到 event-bus。
   - 普通事件：全量执行所有监听器，返回 nil
   - 可拦截事件（interceptable-events）：
     1. 先执行 priority < 5 的 Guard 监听器（短路：任一返回 {:intercepted? true} 则停止）
     2. 再执行 priority >= 5 的通知监听器（全量执行，event 附加 :intercepted?）
     3. 返回 Guard 结果 {:intercepted? true/false ...}"
  [event]
  (let [event-type   (:type event)
        all-listeners (get @listeners event-type [])]
    (if (contains? interceptable-events event-type)
      ;; 可拦截事件：两阶段执行
      (let [guards    (filter #(< (:priority %) 5) all-listeners)
            notifiers (filter #(>= (:priority %) 5) all-listeners)
            ;; Phase 1: Guard 短路求值
            guard-result (loop [remaining guards]
                           (if (empty? remaining)
                             {:intercepted? false}
                             (let [g   (first remaining)
                                   res (try
                                         ((:fn g) event)
                                         (catch Exception e
                                           (log/error e "Guard error for event" event-type)
                                           nil))]
                               (if (and (map? res) (:intercepted? res))
                                 res
                                 (recur (rest remaining))))))]
        ;; Phase 2: 通知监听器全量执行
        (let [event' (assoc event :intercepted? (:intercepted? guard-result))]
          (doseq [n notifiers]
            (try
              ((:fn n) event')
              (catch Exception e
                (log/error e "Notifier error for event" event-type)))))
        guard-result)
      ;; 普通事件：全量执行
      (do
        (doseq [l all-listeners]
          (try
            ((:fn l) event)
            (catch Exception e
              (log/error e "Listener error for event" event-type))))
        nil))))
