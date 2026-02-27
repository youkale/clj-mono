(ns mono.claw.session-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [mono.agent.storage :as storage]
            [mono.claw.session :as session]))

;; --- 测试辅助 ---

(defn- create-temp-dir []
  (let [path (str (System/getProperty "java.io.tmpdir") "/claw-test-" (java.util.UUID/randomUUID))]
    (.mkdirs (io/file path))
    path))

(defn- delete-dir [path]
  (let [dir (io/file path)]
    (when (.exists dir)
      (doseq [f (reverse (file-seq dir))]
        (.delete f)))))

(def ^:private test-settings
  {:model-id    "claude-haiku-4-5-20251001"
   :provider-id "anthropic"})

(defn- make-msg
  [sender-id & {:keys [channel-id] :or {channel-id nil}}]
  {:message-id  "m1"
   :sender-id   sender-id
   :channel-id  channel-id
   :text        "hello"
   :platform    :webhook
   :timestamp   (System/currentTimeMillis)})

;; --- 测试 ---

(deftest get-or-create-session-new-test
  (let [test-dir (create-temp-dir)]
    (try
      (with-redefs [storage/config-dir test-dir]
        (testing "新会话应正确初始化"
          (let [im-msg  (make-msg "alice")
                session (session/get-or-create-session! test-settings im-msg)]
            (is (= "alice" (:id session)))
            (is (= :webhook (:platform session)))
            (is (= [] (:messages session)))
            (is (= "claude-haiku-4-5-20251001" (:model-id session)))
            (is (number? (:created-at session))))))
      (finally
        (delete-dir test-dir)))))

(deftest get-or-create-session-reload-test
  (let [test-dir (create-temp-dir)]
    (try
      (with-redefs [storage/config-dir test-dir]
        (testing "已存在 session 应从磁盘加载"
          (let [im-msg  (make-msg "bob")
                sess1  (session/get-or-create-session! test-settings im-msg)
                _saved (session/update-and-save-session!
                        sess1
                        [{:role :user :content [{:type :text :text "hi"}]}])
                sess2  (session/get-or-create-session! test-settings im-msg)]
            (is (= "bob" (:id sess2)))
            (is (= 1 (count (:messages sess2)))))))
      (finally
        (delete-dir test-dir)))))

(deftest get-or-create-session-ttl-test
  (let [test-dir (create-temp-dir)]
    (try
      (with-redefs [storage/config-dir test-dir]
        (testing "超过 TTL 的 session 应被重置"
          ;; 保存一个过期（updated-at 超过 24h）的 session
          (let [old-time (- (System/currentTimeMillis) (* 25 60 60 1000))
                old-sess {:id         "carol"
                          :platform   :webhook
                          :messages   [{:role :user :content "old"}]
                          :model-id   "some-model"
                          :provider-id "anthropic"
                          :created-at old-time
                          :updated-at old-time}]
            (storage/save-session! "claw-carol" old-sess))

          (let [im-msg  (make-msg "carol")
                sess    (session/get-or-create-session! test-settings im-msg)]
            (is (= "carol" (:id sess)))
            ;; messages 应被重置为空
            (is (= [] (:messages sess))))))
      (finally
        (delete-dir test-dir)))))

(deftest get-or-create-session-channel-test
  (let [test-dir (create-temp-dir)]
    (try
      (with-redefs [storage/config-dir test-dir]
        (testing "群组消息 session key 应用 channel-id"
          (let [im-msg  (make-msg "alice" :channel-id "group-xyz")
                session (session/get-or-create-session! test-settings im-msg)]
            (is (= "group-xyz" (:id session)))
            (is (= "group-xyz" (:channel-id session))))))
      (finally
        (delete-dir test-dir)))))

(deftest update-and-save-session-test
  (let [test-dir (create-temp-dir)]
    (try
      (with-redefs [storage/config-dir test-dir]
        (testing "追加消息并持久化"
          (let [im-msg   (make-msg "dave")
                sess     (session/get-or-create-session! test-settings im-msg)
                new-msgs [{:role :user :content [{:type :text :text "hello"}]}
                          {:role :assistant :content [{:type :text :text "world"}]}]
                updated  (session/update-and-save-session! sess new-msgs)]
            (is (= 2 (count (:messages updated))))
            ;; 验证磁盘持久化
            (let [reloaded (storage/load-session "claw-dave")]
              (is (= 2 (count (:messages reloaded))))))))
      (finally
        (delete-dir test-dir)))))
