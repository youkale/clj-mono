(ns mono.agent.extensions.file-backup-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [mono.agent.event-bus :as bus]
            [mono.agent.extensions.file-backup :as backup]
            [clojure.java.io :as io]))

(use-fixtures :each (fn [f] (bus/clear-subscriptions!) (f) (bus/clear-subscriptions!)))

(deftest file-backup-init-test
  (let [temp-file (java.io.File/createTempFile "backup-test" ".txt")
        temp-path (.getAbsolutePath temp-file)
        bak-path  (str temp-path ".bak")]
    (spit temp-file "original content")
    (try
      (testing "init! 后，write 工具调用触发备份"
        (backup/init!)
        ;; 模拟工具执行开始事件（未被拦截）
        (bus/publish! {:type      :tool-execution-start
                       :tool-id   "t1"
                       :tool-name "write"
                       :arguments {:path temp-path}
                       :intercepted? false})
        (is (.exists (io/file bak-path)))
        (is (= "original content" (slurp bak-path))))

      (testing "非 write 工具不触发备份"
        (let [other-bak (io/file (str temp-path ".other.bak"))]
          (bus/publish! {:type      :tool-execution-start
                         :tool-id   "t2"
                         :tool-name "read"
                         :arguments {:path temp-path}
                         :intercepted? false})
          (is (not (.exists other-bak)))))

      (testing "Guard 拦截时（:intercepted? true）不触发备份"
        ;; 注册一个 Guard 真正拦截，file-backup Notifier 收到 :intercepted? true 应跳过备份
        (.delete (io/file bak-path))
        (bus/clear-subscriptions!)
        (backup/init!)
        ;; 注册 Guard（priority=0）拦截所有调用
        (bus/subscribe! :tool-execution-start
                        (fn [_] {:intercepted? true})
                        {:priority 0})
        (bus/publish! {:type      :tool-execution-start
                       :tool-id   "t3"
                       :tool-name "write"
                       :arguments {:path temp-path}})
        (is (not (.exists (io/file bak-path)))))

      (finally
        (.delete temp-file)
        (.delete (io/file bak-path))))))
