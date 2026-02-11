(ns mono.agent.core-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [mono.agent.core :as core]
            [mono.agent.event-bus :as bus]))

(use-fixtures :each (fn [f] (bus/clear-subscriptions!) (f) (bus/clear-subscriptions!)))

;; ---------------------------------------------------------------------------
;; 私有工具函数
;; ---------------------------------------------------------------------------

(deftest render-skills-prompt-test
  (testing "Rendering skills prompt"
    (let [skills {"test" {:description "test skill desc"}}
          prompt (#'core/render-skills-prompt skills)]
      (is (clojure.string/includes? prompt "Available Skills"))
      (is (clojure.string/includes? prompt "test skill desc")))))

(deftest ensure-ids-test
  (testing "Ensuring IDs and parent IDs"
    (let [msgs [{:role :user :content "u1"}
                {:role :assistant :content "a1"}]
          result (#'core/ensure-ids msgs "p1")]
      (is (= 2 (count result)))
      (is (some? (:id (first result))))
      (is (= "p1" (:parent-id (first result))))
      (is (some? (:id (second result))))
      (is (= (:id (first result)) (:parent-id (second result)))))))

;; ---------------------------------------------------------------------------
;; execute-single-tool
;; ---------------------------------------------------------------------------

(deftest execute-single-tool-test
  (testing "执行已知工具"
    (let [custom-tools [{:name "test-tool"
                         :execute (fn [_id args _opts]
                                    {:content [{:type :text :text (str "executed " (:val args))}]
                                     :is-error false})}]
          result (#'core/execute-single-tool
                  {:id "tc1" :name "test-tool" :arguments {:val "foo"}}
                  nil
                  custom-tools)]
      (is (= :tool-result (:role result)))
      (is (= "tc1" (:tool-call-id result)))
      (is (= "executed foo" (:text (first (:content result)))))))

  (testing "工具不存在时返回错误"
    (let [result (#'core/execute-single-tool
                  {:id "tc1" :name "no-such-tool" :arguments {}}
                  nil
                  [])]
      (is (= :tool-result (:role result)))
      (is (:is-error result))
      (is (clojure.string/includes? (:text (first (:content result))) "Tool not found"))))

  (testing "Guard 拦截时工具不执行"
    (let [execute-called (atom false)
          custom-tools [{:name "test-tool"
                         :execute (fn [& _] (reset! execute-called true)
                                    {:content [{:type :text :text "should not run"}]})}]]
      ;; 注册 Guard 拦截
      (bus/subscribe! :tool-execution-start
                      (fn [_] {:intercepted? true
                               :result {:content [{:type :text :text "intercepted"}]
                                        :is-error true}})
                      {:priority 0})
      (let [result (#'core/execute-single-tool
                    {:id "tc1" :name "test-tool" :arguments {}}
                    nil
                    custom-tools)]
        (is (:is-error result))
        (is (false? @execute-called))
        (is (= "intercepted" (:text (first (:content result))))))))

  (testing "无 Guard 订阅时工具正常执行（clear 后）"
    (bus/clear-subscriptions!)
    (let [custom-tools [{:name "test-tool"
                         :execute (fn [_id _args _opts]
                                    {:content [{:type :text :text "ok"}]
                                     :is-error false})}]
          result (#'core/execute-single-tool
                  {:id "tc1" :name "test-tool" :arguments {}}
                  nil
                  custom-tools)]
      (is (not (:is-error result)))
      (is (= "ok" (:text (first (:content result)))))))


  (testing "工具执行时发布 :tool-execution-start 和 :tool-execution-end 事件"
    (bus/clear-subscriptions!)
    (let [events (atom [])]
      (bus/subscribe! :tool-execution-start (fn [e] (swap! events conj (:type e))) {:priority 5})
      (bus/subscribe! :tool-execution-end   (fn [e] (swap! events conj (:type e))) {:priority 5})
      (let [custom-tools [{:name "test-tool"
                           :execute (fn [& _] {:content [] :is-error false})}]]
        (#'core/execute-single-tool {:id "tc1" :name "test-tool" :arguments {}} nil custom-tools)
        (is (= [:tool-execution-start :tool-execution-end] @events))))))

;; ---------------------------------------------------------------------------
;; agent-loop
;; ---------------------------------------------------------------------------

(deftest agent-loop-test
  (testing "basic agent loop (one turn, no tools)"
    (let [user-msgs [{:role :user :content "hello"}]
          context {:model {:provider :test :id :test-model}
                   :skills {}}
          config {}
          assistant-response {:role :assistant
                              :content [{:type :text :text "Hi there"}]
                              :usage {:input_tokens 10 :output_tokens 5}}]
      (with-redefs [core/stream-assistant-response (fn [_ _] assistant-response)]
        (let [result (core/agent-loop user-msgs context config)]
          (is (= 2 (count (:messages result))))
          (is (not (:aborted result)))
          (is (= 10 (get-in result [:usage :input])))
          (is (= 5 (get-in result [:usage :output])))))))

  (testing "agent loop 在 max-turns 时停止"
    (let [user-msgs [{:role :user :content "loop forever"}]
          context {:model {:provider :test :id :test-model}
                   :skills {}}
          config {:max-turns 3}
          tool-call-response {:role :assistant
                              :content [{:type :tool-call :id "tc1" :name "bash" :arguments {:command "echo hi"}}]
                              :usage {:input_tokens 5 :output_tokens 5}}
          tool-result {:content [{:type :text :text "hi"}] :is-error false}]
      (with-redefs [core/stream-assistant-response (fn [_ _] tool-call-response)
                    core/builtin-tools [{:name "bash"
                                        :execute (fn [_id _args _opts] tool-result)}]]
        (let [result (core/agent-loop user-msgs context config)]
          (is (:max-turns-reached result))
          (is (not (:error result))))))

  (testing "process-turn 异常时返回 error map"
    (let [user-msgs [{:role :user :content "trigger error"}]
          context {:model {:provider :test :id :test-model}
                   :skills {}}
          config {}]
      (with-redefs [core/stream-assistant-response (fn [_ _]
                                                     (throw (Exception. "simulated error")))]
        (let [result (core/agent-loop user-msgs context config)]
          (is (some? (:error result)))
          (is (clojure.string/includes? (:error result) "simulated error"))
          (is (not (:max-turns-reached result))))))))

  (testing "agent-start / agent-end 事件被发布"
    (let [events (atom [])]
      (bus/subscribe! :agent-start (fn [e] (swap! events conj (:type e))) {:priority 5})
      (bus/subscribe! :agent-end   (fn [e] (swap! events conj (:type e))) {:priority 5})
      (with-redefs [core/stream-assistant-response
                    (fn [_ _] {:role :assistant
                               :content [{:type :text :text "done"}]
                               :usage {:input_tokens 1 :output_tokens 1}})]
        (core/agent-loop [{:role :user :content "hi"}]
                         {:model {:provider :test :id :m} :skills {}}
                         {}))
      (is (= [:agent-start :agent-end] @events))))

  (testing "turn-start / turn-end 事件被发布"
    (let [events (atom [])]
      (bus/subscribe! :turn-start (fn [_] (swap! events conj :turn-start)) {:priority 5})
      (bus/subscribe! :turn-end   (fn [_] (swap! events conj :turn-end))   {:priority 5})
      (with-redefs [core/stream-assistant-response
                    (fn [_ _] {:role :assistant
                               :content [{:type :text :text "ok"}]
                               :usage {:input_tokens 1 :output_tokens 1}})]
        (core/agent-loop [{:role :user :content "hi"}]
                         {:model {:provider :test :id :m} :skills {}}
                         {}))
      (is (= [:turn-start :turn-end] @events)))))
