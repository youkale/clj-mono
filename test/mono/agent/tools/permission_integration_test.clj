(ns mono.agent.tools.permission-integration-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [mono.agent.core :as core]
            [mono.agent.event-bus :as bus]
            [mono.agent.tools.read :as read]
            [mono.agent.tools.write :as write]
            [mono.agent.tools.bash :as bash]
            [mono.agent.tools.ls :as ls]
            [mono.agent.tools.edit :as edit]
            [clojure.java.io :as io]))

(use-fixtures :each (fn [f] (bus/clear-subscriptions!) (f) (bus/clear-subscriptions!)))

(def ^:private builtin-tools
  [read/tool-definition
   write/tool-definition
   bash/tool-definition
   ls/tool-definition
   edit/tool-definition])

(deftest execute-single-tool-permission-test
  (let [temp-file (str (System/getProperty "java.io.tmpdir") "/core-perm-test-" (random-uuid) ".txt")]
    (spit temp-file "content")
    (try
      (testing "Guard 拒绝时，core 阻止工具执行"
        ;; 注册一个拒绝所有工具的 Guard
        (bus/subscribe! :tool-execution-start
                        (fn [_] {:intercepted? true
                                 :result {:content [{:type :text :text "Permission denied"}]
                                          :is-error true}})
                        {:priority 0})
        (let [tc {:id "tc1" :name "read" :arguments {:path temp-file}}
              result (#'core/execute-single-tool tc nil builtin-tools)]
          (is (:is-error result))
          (is (clojure.string/includes? (:text (first (:content result))) "Permission denied"))))

      (testing "无 Guard 拦截时，工具正常执行"
        (bus/clear-subscriptions!)
        (let [tc {:id "tc2" :name "read" :arguments {:path temp-file}}
              result (#'core/execute-single-tool tc nil builtin-tools)]
          (is (not (:is-error result)))
          (is (= "content" (:text (first (:content result)))))))


      (finally
        (.delete (io/file temp-file))))))

(deftest write-permission-test
  (let [temp-file (str (System/getProperty "java.io.tmpdir") "/write-perm-test-" (random-uuid) ".txt")]
    (try
      (testing "Guard 拒绝时，write 工具不执行，文件不创建"
        (bus/subscribe! :tool-execution-start
                        (fn [_] {:intercepted? true
                                 :result {:content [{:type :text :text "Denied"}]
                                          :is-error true}})
                        {:priority 0})
        (let [tc {:id "tc3" :name "write" :arguments {:path temp-file :content "new"}}
              result (#'core/execute-single-tool tc nil builtin-tools)]
          (is (:is-error result))
          (is (not (.exists (io/file temp-file))))))
      (finally
        (.delete (io/file temp-file))))))
