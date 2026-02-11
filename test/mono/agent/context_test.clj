(ns mono.agent.context-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.context :as context]
            [mono.ai.utils.tokens :as tokens]))

(deftest add-message-test
  (testing "Adding messages to history"
    (let [h1   (context/add-message [] :user "hello")
          msg1 (first h1)
          id1  (:id msg1)
          h2   (context/add-message h1 :assistant "hi" id1)
          msg2 (second h2)]
      (is (= 1 (count h1)))
      (is (= 2 (count h2)))
      (is (= :user (:role msg1)))
      (is (= :assistant (:role msg2)))
      (is (= id1 (:parent-id msg2))))))

(deftest tree-navigation-test
  (testing "get-branch and get-leaves"
    (let [h   []
          h   (context/add-message h :user "1")
          id1 (:id (last h))
          h   (context/add-message h :assistant "2" id1)
          id2 (:id (last h))
          h   (context/add-message h :user "3" id2)
          id3 (:id (last h))
          h   (context/add-message h :user "4" id2)
          id4 (:id (last h))]
      (testing "get-branch"
        (let [branch (context/get-branch h id3)]
          (is (= 3 (count branch)))
          (is (= ["1" "2" "3"] (map :content branch)))))
      (testing "get-leaves"
        (let [leaves (context/get-leaves h)]
          (is (= 2 (count leaves)))
          (is (= #{"3" "4"} (set (map :content leaves)))))))))

(deftest should-prune-test
  (testing "should-prune? returns false when any token count is not a number"
    (let [messages [{:id "1" :role :user :content "hello"}]]
      (with-redefs [tokens/message-tokens (fn [_] nil)]
        (is (= false (context/should-prune? messages))))))

  (testing "should-prune? sums correctly when all tokens are numbers"
    (let [messages [{:id "1" :role :user :content "hello"}
                    {:id "2" :role :assistant :content "world"}]]
      (with-redefs [tokens/message-tokens (fn [_] 10)
                    context/CONTEXT-LIMIT  15]
        (is (true? (context/should-prune? messages))))
      (with-redefs [tokens/message-tokens (fn [_] 5)
                    context/CONTEXT-LIMIT  15]
        (is (false? (context/should-prune? messages)))))))

(deftest summarize-history-test
  (testing "role as string does not throw"
    ;; Fix: (name "user") throws ClassCastException in original code
    (let [messages [{:id "1" :role "user" :content "hello"}]
          result   (context/summarize-history messages identity)]
      (is (string? result))
      (is (clojure.string/includes? result "[user]"))))

  (testing "role as keyword works correctly"
    (let [messages [{:id "1" :role :assistant :content "hi"}]
          result   (context/summarize-history messages identity)]
      (is (clojure.string/includes? result "[assistant]"))))

  (testing "empty messages returns placeholder"
    (is (= "No previous history." (context/summarize-history [] identity)))))

(deftest pruning-test
  (let [messages [{:id "1" :role :system    :content "sys"}
                  {:id "2" :role :user      :content "u1" :parent-id "1"}
                  {:id "3" :role :assistant :content "a1" :parent-id "2"}
                  {:id "4" :role :user      :content "u2" :parent-id "3"}]]
    (with-redefs [tokens/message-tokens (fn [_] 10)]
      (testing "should-prune?"
        (with-redefs [context/CONTEXT-LIMIT 25]
          (is (context/should-prune? messages))
          (is (not (context/should-prune? (take 2 messages)))))))

    (testing "compact-messages tree structure and output"
      (let [summarize-fn (fn [_prompt] "Summary of history")]
        (with-redefs [tokens/message-tokens    (fn [_] 10)
                      context/CONTEXT-LIMIT    15
                      context/KEEP-LAST-MESSAGES 1]
          (let [compacted   (context/compact-messages messages summarize-fn)
                summary-msg (second compacted)
                recent-msg  (last compacted)]
            ;; Should keep system, one summary message, and 1 recent message
            (is (= 3 (count compacted)))
            (is (= :system (:role (first compacted))))
            (is (= :user (:role summary-msg)))
            (is (clojure.string/includes? (:content summary-msg) "Summary of history"))
            ;; Verify tree connectivity
            (is (some? (:id summary-msg)))
            (is (= "1" (:parent-id summary-msg)))
            (is (= (:id summary-msg) (:parent-id recent-msg)))
            (is (= "u2" (:content recent-msg)))))))

    (testing "compact-messages with tool usage boundaries"
      (let [summarize-fn (fn [_prompt] "Summary with tools")
            complex-msgs [{:id "1" :role :system    :content "sys"}
                          {:id "2" :role :user      :content "do task" :parent-id "1"}
                          {:id "3" :role :assistant :parent-id "2"
                           :content [{:type "text" :text "thinking..."}
                                     {:type :tool-use :name "bash" :id "call_abc"}]}
                          {:id "4" :role :user :parent-id "3"
                           :content [{:type :tool-result :tool_use_id "call_abc" :content "done"}]}
                          {:id "5" :role :assistant :content "finished task" :parent-id "4"}]]
        (with-redefs [tokens/message-tokens    (fn [_] 10)
                      context/CONTEXT-LIMIT    20
                      context/KEEP-LAST-MESSAGES 2]
          (let [compacted (context/compact-messages complex-msgs summarize-fn)]
            ;; Safe-cut logic must not split tool_use/tool_result pair (msg 3 & 4).
            ;; It steps back from default idx=2, resulting in cutting before msg 2.
            ;; So keeps: msg3, msg4, msg5 => [sys, summary, msg3, msg4, msg5]
            (is (= 5 (count compacted)))
            (let [summary-msg      (second compacted)
                  first-recent-msg (nth compacted 2)]
              (is (clojure.string/includes? (:content summary-msg) "Summary with tools"))
              (is (= (:id summary-msg) (:parent-id first-recent-msg)))))))))

  (testing "compact-messages returns original when no safe cut point exists"
    ;; All non-system messages form a single tool_use/tool_result block;
    ;; no safe place to cut => should return messages unchanged.
    (let [msgs         [{:id "1" :role :system    :content "sys"}
                        {:id "2" :role :assistant :parent-id "1"
                         :content [{:type :tool-use :name "bash" :id "call_x"}]}
                        {:id "3" :role :user :parent-id "2"
                         :content [{:type :tool-result :tool_use_id "call_x" :content "ok"}]}]
          summarize-fn (fn [_] "should not be called")]
      (with-redefs [tokens/message-tokens    (fn [_] 10)
                    context/CONTEXT-LIMIT    5
                    context/KEEP-LAST-MESSAGES 2]
        (let [result (context/compact-messages msgs summarize-fn)]
          (is (= msgs result)))))

  ;; Fix 4: summarizer 返回 nil 时，compaction 应跳过，返回原始 messages
  (testing "Fix 4 - compact-messages skips compaction when summarizer returns nil"
    (let [messages [{:id "1" :role :system    :content "sys"}
                    {:id "2" :role :user      :content "u1" :parent-id "1"}
                    {:id "3" :role :assistant :content "a1" :parent-id "2"}
                    {:id "4" :role :user      :content "u2" :parent-id "3"}]
          nil-summarize-fn (fn [_prompt] nil)]
      (with-redefs [tokens/message-tokens      (fn [_] 10)
                    context/CONTEXT-LIMIT      15
                    context/KEEP-LAST-MESSAGES 1]
        (let [result (context/compact-messages messages nil-summarize-fn)]
          ;; 应返回原始消息，不做压缩
          (is (= messages result))))))))
